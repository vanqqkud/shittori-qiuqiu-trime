/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.main.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import com.osfans.trime.core.RimeMaintenanceMutex
import com.osfans.trime.data.base.RootInstaller
import com.osfans.trime.data.sync.RootTree
import com.osfans.trime.data.theme.ThemeManager
import kotlinx.coroutines.CancellationException
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.preference.Preference
import androidx.preference.SwitchPreferenceCompat
import com.osfans.trime.R
import com.osfans.trime.data.base.DataManager
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.prefs.PreferenceDelegate
import com.osfans.trime.data.sync.RimeDataSync
import com.osfans.trime.ui.common.PaddingPreferenceFragment
import com.osfans.trime.ui.common.withLoadingDialog
import com.osfans.trime.ui.main.MainViewModel
import com.osfans.trime.util.DeployNotification
import com.osfans.trime.util.ResourceUtils
import com.osfans.trime.util.addCategory
import com.osfans.trime.util.addPreference
import com.osfans.trime.util.buildDocumentsProviderIntent
import com.osfans.trime.util.customFormatTimeInDefault
import com.osfans.trime.util.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ProfileSettingsFragment : PaddingPreferenceFragment() {
    private val viewModel: MainViewModel by activityViewModels()
    private val prefs = AppPrefs.Companion.defaultInstance().profile
    private val backgroundSyncEnable = prefs.periodicBackgroundSync
    private val lastSyncTime by prefs.lastBackgroundSyncTime
    private val lastSyncStatus by prefs.lastBackgroundSyncStatus

    private val onBackgroundSyncEnable = PreferenceDelegate.OnChangeListener<Boolean> { _, v ->
        editSyncIntervalPreference.isEnabled = v
    }

    private val onSyncIntervalChange =
        PreferenceDelegate.OnChangeListener<Int> { _, _ ->
            if (backgroundSyncEnable.getValue()) {
                viewModel.restartBackgroundSyncWork.value = true
            }
        }

    private lateinit var editSyncIntervalPreference: EditTextIntPreference
    private lateinit var deploymentNotices: Preference

    override fun onResume() {
        super.onResume()
        if (::deploymentNotices.isInitialized) {
            deploymentNotices.summary =
                if (DeployNotification.enabled(requireContext())) {
                    "已开启，点此管理系统通知"
                } else {
                    "未开启，点此管理系统通知。关闭通知不影响部署。"
                }
        }
    }

    private fun openDeploymentNotifications() {
        val ctx = requireContext()
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notifications = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
            if (runCatching { startActivity(notifications) }.isSuccess) return
        }
        runCatching { startActivity(details) }.onFailure {
            Toast.makeText(ctx, "请在系统设置中打开球球同文的应用通知。", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs.periodicBackgroundSync.registerOnChangeListener(onBackgroundSyncEnable)
        prefs.periodicBackgroundSyncInterval.registerOnChangeListener(onSyncIntervalChange)
    }

    override fun onCreatePreferences(
        savedInstanceState: Bundle?,
        rootKey: String?,
    ) {
        val ctx = requireContext()
        preferenceScreen = preferenceManager.createPreferenceScreen(ctx).apply {
            addCategory(R.string.storage) {
                isIconSpaceReserved = false
                addPreference(Preference(ctx).apply {
                    isIconSpaceReserved = false
                    setTitle(R.string.data_storage_mode)
                    setSummary(R.string.sync_from_external)
                    isSelectable = false
                })
                addPreference(Preference(ctx).apply {
                    isIconSpaceReserved = false
                    setTitle(R.string.user_data_dir)
                    summary = "/RimeQQ"
                    isSelectable = false
                })
                addPreference(
                    title = "重新导入 RimeQQ 并部署",
                    summary = "更换 RimeQQ、修改主题或方案后使用。保留本机学习库，合并 sync 中的词库备份。",
                ) {
                    AlertDialog.Builder(ctx)
                        .setTitle("重新导入内部存储中的 RimeQQ？")
                        .setMessage("将载入方案、主题、短语和 Lua 脚本。请只使用自己信任的文件夹。本机已有学习库不会被覆盖。")
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton("导入") { _, _ ->
                            lifecycleScope.launch {
                                withLoadingDialog(ctx) {
                                    val message = try {
                                        withContext(Dispatchers.IO) {
                                            RimeMaintenanceMutex.withLock {
                                                check(RimeDataSync.hasExternalAccess(ctx))
                                                val uri = checkNotNull(RimeDataSync.treeUri())
                                                val files = RootTree.read(ctx.contentResolver, uri)
                                                RootInstaller.install(DataManager.userDataDir, ctx.packageName, files, false)
                                            }
                                        }
                                        val ok = viewModel.rime.runOnReady {
                                            deploy(skipImport = true)
                                            syncUserData()
                                        }
                                        prefs.lastBackgroundSyncTime.setValue(System.currentTimeMillis())
                                        prefs.lastBackgroundSyncStatus.setValue(ok)
                                        RimeMaintenanceMutex.withLock {
                                            check(ThemeManager.verifyAutoTheme())
                                            ThemeManager.selectTheme("Rime_QiuQiu.trime")
                                        }
                                        if (ok) "已重新部署并同步个人词库。" else "已部署，词库同步未完成，请点立即同步。"
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: RootInstaller.InterruptedCopy) {
                                        e.message ?: "请检查 RimeQQ。"
                                    } catch (_: Exception) {
                                        "导入或部署未完成，请检查 RimeQQ 的内容和授权后重试。"
                                    }
                                    Toast.makeText(ctx, message, Toast.LENGTH_LONG).show()
                                }
                            }
                        }.show()
                }
            }
            addCategory(R.string.synchronization) {
                isIconSpaceReserved = false
                addPreference(R.string.sync_user_data_immediately) {
                    lifecycleScope.launch {
                        withLoadingDialog(ctx) {
                            runCatching {
                                viewModel.rime.runOnReady { syncUserData() }
                            }.onSuccess { success ->
                                prefs.lastBackgroundSyncTime.setValue(System.currentTimeMillis())
                                prefs.lastBackgroundSyncStatus.setValue(success)
                                ctx.toast(
                                    when {
                                        !success -> R.string.sync_user_data_failure
                                        RimeDataSync.usesExternalSync(ctx) ->
                                            R.string.sync_user_data_success_external
                                        else -> R.string.sync_user_data_success
                                    },
                                )
                            }.onFailure {
                                ctx.toast(R.string.sync_user_data_failure)
                            }
                        }
                    }
                }
                addPreference(
                    SwitchPreferenceCompat(ctx).apply {
                        key = AppPrefs.Profile.PERIODIC_BACKGROUND_SYNC
                        isIconSpaceReserved = false
                        setTitle(R.string.periodic_background_sync)
                        setDefaultValue(true)
                        summaryProvider = Preference.SummaryProvider<SwitchPreferenceCompat> {
                            if (backgroundSyncEnable.getValue()) {
                                val lastTime: String
                                val lastStatus: String
                                if (lastSyncTime != 0L) {
                                    lastTime = customFormatTimeInDefault("yyyy-MM-dd HH:mm", lastSyncTime)
                                    lastStatus = getString(if (lastSyncStatus) R.string.success else R.string.failure)
                                } else {
                                    lastTime = "N/A"
                                    lastStatus = "N/A"
                                }
                                getString(
                                    R.string.periodic_background_sync_status,
                                    lastTime,
                                    lastStatus,
                                )
                            } else {
                                ""
                            }
                        }
                    },
                )
                addPreference(
                    EditTextIntPreference(ctx).apply {
                        editSyncIntervalPreference = this
                        key = AppPrefs.Profile.PERIODIC_BACKGROUND_SYNC_INTERVAL
                        isIconSpaceReserved = false
                        setTitle(R.string.periodic_background_sync_interval)
                        min = 15
                        setDefaultValue(30)
                        summaryProvider = EditTextIntPreference.SimpleSummaryProvider
                        isEnabled = backgroundSyncEnable.getValue()
                    },
                )
            }
            addCategory(R.string.maintenance) {
                isIconSpaceReserved = false
                deploymentNotices = Preference(ctx).apply {
                    isIconSpaceReserved = false
                    title = "部署通知"
                    setOnPreferenceClickListener {
                        openDeploymentNotifications()
                        true
                    }
                }
                addPreference(deploymentNotices)
                addPreference(
                    title = getString(R.string.browse_app_data_dir),
                    summary = DataManager.userDataDir.absolutePath,
                ) {
                    runCatching {
                        ctx.startActivity(buildDocumentsProviderIntent())
                    }.onFailure {
                        ctx.toast(R.string.browse_app_data_dir_failed)
                    }
                }
                addPreference(R.string.reset, R.string.reset_hint) {
                    val items = ctx.assets.list("shared") ?: return@addPreference
                    val checked = BooleanArray(items.size) { false }
                    AlertDialog
                        .Builder(ctx)
                        .setTitle(R.string.reset)
                        .setMultiChoiceItems(items, checked) { _, id, isChecked ->
                            checked[id] = isChecked
                        }.setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(android.R.string.ok) { _, _ ->
                            lifecycleScope.launch {
                                var res = true
                                withLoadingDialog(ctx) {
                                    withContext(Dispatchers.IO) {
                                        res =
                                            items
                                                .filterIndexed { index, _ -> checked[index] }
                                                .fold(true) { acc, asset ->
                                                    val destPath =
                                                        DataManager.sharedDataDir.resolve(asset).absolutePath
                                                    ResourceUtils
                                                        .copyFile("shared/$asset", destPath)
                                                        .fold({ acc and true }, { acc and false })
                                                }
                                    }
                                }
                                ctx.toast((if (res) R.string.reset_success else R.string.reset_failure))
                            }
                        }.show()
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        prefs.periodicBackgroundSync.unregisterOnChangeListener(onBackgroundSyncEnable)
        prefs.periodicBackgroundSyncInterval.unregisterOnChangeListener(onSyncIntervalChange)
    }
}
