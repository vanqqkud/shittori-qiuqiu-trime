// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.core

import com.osfans.trime.TrimeApplication
import com.osfans.trime.daemon.RimeDaemon
import com.osfans.trime.data.base.DataManager
import com.osfans.trime.data.base.RootInstaller
import com.osfans.trime.data.base.PackagedProfile
import com.osfans.trime.data.base.LearnedWords
import com.osfans.trime.data.sync.DataStorageMode
import com.osfans.trime.data.theme.ThemeManager
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.sync.RimeDataSync
import com.osfans.trime.util.appContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

internal object FirstSync {
    // Queue a sync at 15 s even if the notification did not arrive.
    // Native deploy and sync always execute on one serial dispatcher.
    suspend fun run(
        waitForStart: suspend () -> Unit,
        sync: suspend () -> Boolean,
        retry: suspend () -> Unit,
        initialMillis: Long = 15_000L,
        retryMillis: Long = 60_000L,
    ): Boolean {
        withTimeoutOrNull(initialMillis) { waitForStart() }
        if (attempt { sync() }) return true
        return withTimeoutOrNull(retryMillis) {
            attempt {
                retry()
                sync()
            }
        } ?: false
    }

    // librime only creates/open its user dictionary when there is a session.
    // Open it before the first sync, including after a reinstall.
    suspend fun syncSelected(
        activate: suspend () -> Boolean,
        sync: suspend () -> Boolean,
    ): Boolean {
        val opened = activate()
        val completed = sync()
        return opened && completed && activate()
    }

    private suspend fun attempt(block: suspend () -> Boolean) = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }
}

internal object IntegratedSetup {
    private const val scheme = "rime_qiuqiu"
    private const val sessionId = "auto-deploy"
    private val state get() = appContext.getSharedPreferences("integrated", 0)
    private val prefs get() = AppPrefs.defaultInstance().profile
    private val live = CompletableDeferred<Unit>()
    @Volatile private var pending: Deferred<Result>? = null

    sealed class Result {
        object Done : Result()
        data class Failed(val help: String) : Result()
    }

    fun hasIndex() = listOf("$scheme.schema.yaml", "$scheme.prism.bin", "rime_ice.table.bin",
        "melt_eng.table.bin", "radical_pinyin.table.bin").all {
        DataManager.stagingDir.resolve(it).length() > 0L
    }
    @Suppress("DEPRECATION")
    private val revision by lazy {
        val pkg = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
        PackagedProfile.revision(pkg.lastUpdateTime, appContext.applicationInfo.sourceDir)
    }
    private fun staged() = state.getString("staged", null) == revision && RootInstaller.installed(DataManager.userDataDir)
    fun linked() = RimeDataSync.isRuntimeReady()
    fun canStart() = staged()
    fun deployed() = state.getString("ready", null) == revision && staged() && hasIndex()

    suspend fun awaitPending() {
        if (!deployed()) {
            begin()
            live.await()
        }
    }

    @Synchronized
    fun begin(): Deferred<Result> {
        pending?.let { if (!it.isCompleted) return it }
        return TrimeApplication.getInstance().coroutineScope.async(Dispatchers.IO) {
            try {
                if (deployed()) return@async Result.Done
                prefs.dataStorageMode.setValue(DataStorageMode.APP_STORAGE)
                val home = DataManager.userDataDir
                check(linked())
                if (!staged()) {
                    check(state.edit().remove("ready").remove("staged").commit())
                    appContext.assets.open("qiuqiu.zip").use {
                        PackagedProfile.prepare(home, appContext.cacheDir, appContext.packageName, it)
                    }
                    LearnedWords.stageIfMissing(home, appContext.noBackupFilesDir)
                    check(state.edit().putString("staged", revision).commit())
                }
                prefs.lastBackgroundSyncStatus.setValue(false)
                prepareEngine()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                Timber.w(e, "Cannot prepare bundled profile")
                Result.Failed("初始化未完成。请确认手机存储可用、空间充足后重试。")
            }
        }.also { pending = it }
    }

    private suspend fun prepareEngine(): Result {
        // This is the only startup path on a fresh install. The JNI startup joins maintenance
        // off the UI thread. Never race a live native deploy with a sync or a second deploy.
        val session = RimeDaemon.createSession(sessionId)
        try {
            suspend fun select(): Boolean = session.runOnReady {
                hasIndex() && (selectedSchemaId() == scheme ||
                    (selectSchema(scheme) && selectedSchemaId() == scheme))
            }
            val synced = FirstSync.run(
                waitForStart = { session.runOnReady { Unit } },
                sync = {
                    withTimeoutOrNull(60_000L) {
                        FirstSync.syncSelected(
                            activate = { select() },
                            sync = { session.runOnReady { syncUserData() } },
                        )
                    } ?: false
                },
                retry = { session.runOnReady { deploy(skipImport = true) } },
            )
            prefs.lastBackgroundSyncTime.setValue(System.currentTimeMillis())
            prefs.lastBackgroundSyncStatus.setValue(synced)
            val usable = withTimeoutOrNull(15_000L) {
                select() && RimeMaintenanceMutex.withLock { ThemeManager.verifyAutoTheme() }
            } == true
            if (!usable) return Result.Failed("方案或主题尚未加载。请确认手机空间充足，再点重试。")
            if (!linked()) return Result.Failed("应用目录暂时不可用，请稍后重试。")
            if (!synced && DataManager.userDataDir.resolve("sync/qq-kept/rime_ice.userdb.txt").exists()) {
                return Result.Failed("个人词库还未恢复，已保留原数据，请重试。")
            }
            check(state.edit().putString("ready", revision).commit())
            live.complete(Unit)
            com.osfans.trime.worker.BackgroundSyncWork.start(appContext)
            return Result.Done
        } finally {
            RimeDaemon.destroySession(sessionId)
        }
    }
}
