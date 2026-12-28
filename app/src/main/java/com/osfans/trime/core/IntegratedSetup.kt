// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.core

import com.osfans.trime.TrimeApplication
import com.osfans.trime.daemon.RimeDaemon
import com.osfans.trime.data.base.DataManager
import com.osfans.trime.data.base.RootInstaller
import com.osfans.trime.data.sync.RootTree
import com.osfans.trime.data.sync.DataStorageMode
import com.osfans.trime.data.theme.ThemeManager
import android.net.Uri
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
        data class Missing(val help: String) : Result()
        data class Failed(val help: String) : Result()
    }

    fun hasIndex() = listOf("$scheme.schema.yaml", "$scheme.prism.bin", "rime_ice.table.bin",
        "melt_eng.table.bin", "radical_pinyin.table.bin").all {
        DataManager.stagingDir.resolve(it).length() > 0L
    }
    fun canStart() = RootInstaller.installed(DataManager.userDataDir)
    fun linked() = RimeDataSync.usesExternalSync() && RootTree.valid(RimeDataSync.treeUri()) &&
        RimeDataSync.hasExternalAccess()
    fun deployed() = state.getBoolean("deployed", false) && canStart() && hasIndex()

    suspend fun awaitPending() {
        if (!deployed()) live.await()
    }

    @Synchronized
    fun begin(picked: Uri? = null): Deferred<Result> {
        pending?.let { if (!it.isCompleted) return it }
        return TrimeApplication.getInstance().coroutineScope.async(Dispatchers.IO) {
            try {
                if (picked != null) {
                    require(RootTree.valid(picked))
                    RimeDataSync.persistTreeUri(appContext, picked)
                }
                prefs.dataStorageMode.setValue(DataStorageMode.EXTERNAL_SYNC)
                check(linked())
                val uri = checkNotNull(RimeDataSync.treeUri())
                if (!deployed() || picked != null) {
                    val sources = RootTree.read(appContext.contentResolver, uri)
                    RootInstaller.install(DataManager.userDataDir, appContext.packageName, sources)
                    prefs.lastBackgroundSyncStatus.setValue(false)
                    state.edit().putBoolean("deployed", false).commit()
                    prepareEngine()
                } else {
                    Result.Done
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: RootInstaller.InterruptedCopy) {
                Result.Missing(e.message ?: "请等文件复制完成后再试。")
            } catch (e: SecurityException) {
                Result.Failed("没有取得 RimeQQ 的读写权限，请重新授权。")
            } catch (e: Exception) {
                Timber.w(e, "Cannot prepare RimeQQ")
                Result.Failed("读取或部署失败。请检查文件夹、可用空间和访问权限后重试。")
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
            if (!linked()) return Result.Failed("文件夹授权已失效，请重新授权 RimeQQ。")
            check(state.edit().putBoolean("deployed", true).commit())
            live.complete(Unit)
            com.osfans.trime.worker.BackgroundSyncWork.start(appContext)
            return Result.Done
        } finally {
            RimeDaemon.destroySession(sessionId)
        }
    }
}
