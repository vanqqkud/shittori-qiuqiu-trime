// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.core

import com.osfans.trime.TrimeApplication
import com.osfans.trime.daemon.RimeDaemon
import com.osfans.trime.data.base.DataManager
import com.osfans.trime.data.base.IntegratedProfile
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.sync.RimeDataSync
import com.osfans.trime.util.appContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

    private suspend fun attempt(block: suspend () -> Boolean) = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }
}

internal object IntegratedSetup {
    private const val sessionId = "integrated-setup"
    private val gate = Mutex()
    private val state get() = appContext.getSharedPreferences("integrated", 0)
    private val scheme = IntegratedProfile.scheme

    fun hasIndex() = listOf("$scheme.schema.yaml", "$scheme.prism.bin", "rime_ice.table.bin",
        "melt_eng.table.bin", "radical_pinyin.table.bin").all {
        DataManager.stagingDir.resolve(it).length() > 0L
    }

    fun start() {
        TrimeApplication.getInstance().coroutineScope.launch(Dispatchers.IO) {
            gate.withLock {
                val destination = RimeDataSync.treeUri()?.toString()?.takeIf {
                    RimeDataSync.usesExternalSync() && RimeDataSync.hasExternalAccess()
                } ?: "local"
                if (state.getString("synced", null) == destination && hasIndex()) return@withLock
                val session = RimeDaemon.createSession(sessionId)
                val prefs = AppPrefs.defaultInstance().profile
                try {
                    val success = FirstSync.run(
                        waitForStart = { session.runOnReady { Unit } },
                        sync = {
                            withTimeoutOrNull(60_000L) {
                                session.runOnReady {
                                    val synced = syncUserData()
                                    synced && hasIndex() && (selectedSchemaId() == scheme ||
                                        (selectSchema(scheme) && selectedSchemaId() == scheme))
                                }
                            } ?: false
                        },
                        retry = { session.runOnReady { deploy(skipImport = true) } },
                    )
                    prefs.lastBackgroundSyncTime.setValue(System.currentTimeMillis())
                    prefs.lastBackgroundSyncStatus.setValue(success)
                    if (success) state.edit().putString("synced", destination).apply()
                    else Timber.w("Initial sync incomplete; a later start may retry")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Could not finish integrated setup")
                } finally {
                    RimeDaemon.destroySession(sessionId)
                }
            }
        }
    }
}
