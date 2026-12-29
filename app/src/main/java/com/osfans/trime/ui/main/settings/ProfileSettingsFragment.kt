/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.main.settings

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.CheckBox
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.preference.Preference
import androidx.preference.SwitchPreferenceCompat
import com.osfans.trime.R
import com.osfans.trime.data.base.DataManager
import com.osfans.trime.data.base.WordBackup
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.prefs.PreferenceDelegate
import com.osfans.trime.data.sync.RimeDataSync
import com.osfans.trime.ui.common.PaddingPreferenceFragment
import com.osfans.trime.ui.common.withLoadingDialog
import com.osfans.trime.ui.main.MainViewModel
import com.osfans.trime.util.ResourceUtils
import com.osfans.trime.util.addCategory
import com.osfans.trime.util.addPreference
import com.osfans.trime.util.buildDocumentsProviderIntent
import com.osfans.trime.util.customFormatTimeInDefault
import com.osfans.trime.util.toast
import java.io.File
import kotlinx.coroutines.CancellationException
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
                    setSummary(R.string.use_app_specific_storage)
                    isSelectable = false
                })
                addPreference(Preference(ctx).apply {
                    isIconSpaceReserved = false
                    setTitle(R.string.user_data_dir)
                    summary = DataManager.userDataDir.absolutePath
                    isSelectable = false
                })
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
                addPreference(
                    title = "卸载与词库保留",
                    summary = "桌面卸载可能直接删除词库。想保留时请先从这里备份。",
                ) { beforeUninstall() }
                addPreference(
                    title = "合并个人词库备份",
                    summary = "从本机选择球球同文的 .qqwords 备份，与现有词库合并。",
                ) { selectBackup(false) }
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

    private val saveBackup = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && uri != null) transfer(uri, true)
    }

    private val loadBackup = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && uri != null) {
            AlertDialog.Builder(requireContext()).setTitle("合并个人词库？")
                .setMessage("只选择自己保存的备份。合并会影响候选词排序，不会替换输入方案或主题。")
                .setPositiveButton("合并") { _, _ -> transfer(uri, false) }
                .setNegativeButton("取消", null).show()
        }
    }

    private fun appInfo() {
        val ctx = requireContext()
        runCatching {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)))
        }.onFailure { notice("请在系统设置中打开球球同文的应用信息。") }
    }

    private fun notice(message: String) {
        if (!isAdded || parentFragmentManager.isStateSaved) return
        AlertDialog.Builder(requireContext()).setMessage(message)
            .setPositiveButton("知道了", null).show()
    }

    private fun beforeUninstall() {
        val ctx = requireContext()
        val keep = CheckBox(ctx).apply {
            text = "另存个人词库和词频"
            isChecked = true
        }
        val dialog = AlertDialog.Builder(ctx).setTitle("卸载与词库保留")
            .setMessage("从桌面直接卸载可能清空学习记录。请把备份保存到本机「下载」，不要放在应用目录。备份含个人用词，未加密，请勿分享。")
            .setView(keep)
            .setPositiveButton("选择保存位置") { _, _ ->
                if (keep.isChecked) checkLearning() else appInfo()
            }
            .setNegativeButton("取消", null).show()
        keep.setOnCheckedChangeListener { _, checked ->
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).text =
                if (checked) "选择保存位置" else "不备份，去应用信息"
        }
    }

    // Sync before asking for a path, so an empty vault never creates a bogus backup.
    private fun checkLearning() {
        val ctx = requireContext()
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                var n = 0
                withLoadingDialog(ctx) {
                    check(viewModel.rime.runOnReady { syncUserData() })
                    n = withContext(Dispatchers.IO) {
                        val copy = File.createTempFile("words-", ".txt", ctx.cacheDir)
                        try { WordBackup.prepare(ctx.noBackupFilesDir, copy) } finally { copy.delete() }
                    }
                }
                if (!isAdded || parentFragmentManager.isStateSaved) return@launch
                if (n > 0) selectBackup(true)
                else notice("当前没有可备份的学习记录，未生成文件。")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notice("未能同步个人词库。请先不要卸载，稍后再试。")
            }
        }
    }

    private fun selectBackup(save: Boolean) {
        val action = if (save) Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_OPEN_DOCUMENT
        val request = Intent(action).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            putExtra(Intent.EXTRA_LOCAL_ONLY, true)
            type = if (save) "application/octet-stream" else "*/*"
            if (save) putExtra(Intent.EXTRA_TITLE, "Qiuqiu-Words-" + System.currentTimeMillis() + ".qqwords")
        }
        try {
            if (save) saveBackup.launch(request) else loadBackup.launch(request)
        } catch (_: Exception) {
            notice("请先启用系统的「文件」应用，再选择本机文件。")
        }
    }

    private fun transfer(uri: Uri, save: Boolean) {
        val ctx = requireContext()
        val resolver = ctx.contentResolver
        val path = uri.path.orEmpty()
        if (uri.scheme != "content" || uri.authority == ctx.packageName + ".provider" ||
            uri.authority == ctx.packageName + ".fileprovider" || path.contains("Android/data/")) {
            notice("请选择应用目录以外的位置，例如本机「下载」。")
            return
        }
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                var count = 0
                withLoadingDialog(ctx) {
                    withContext(Dispatchers.IO) {
                        val temp = File.createTempFile("words-", ".txt", ctx.cacheDir)
                        try {
                            if (save) {
                                count = WordBackup.prepare(ctx.noBackupFilesDir, temp)
                                checkNotNull(resolver.openOutputStream(uri, "wt")).use { WordBackup.write(temp, it) }
                                checkNotNull(resolver.openInputStream(uri)).use { WordBackup.verify(temp, it) }
                            } else {
                                count = checkNotNull(resolver.openInputStream(uri)).use { WordBackup.read(it, temp) }
                                check(viewModel.rime.runOnReady { mergeLearningBackup(temp) })
                            }
                        } finally {
                            temp.delete()
                        }
                    }
                }
                if (!isAdded || parentFragmentManager.isStateSaved) return@launch
                if (save) {
                    AlertDialog.Builder(ctx).setTitle("备份已保存并校验")
                        .setMessage("已保存 ${count} 条学习记录。重装后，在「配置」里点「合并个人词库备份」，选择刚才的文件。")
                        .setPositiveButton("去应用信息卸载") { _, _ -> appInfo() }
                        .setNegativeButton("只备份", null).show()
                } else {
                    notice("已合并备份中的 ${count} 条学习记录。")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notice(if (save) "未能确认备份成功，请先不要卸载。请在本机下载目录中重新保存。"
                       else "未能确认合并成功。请保留原文件，确认选择的是完整的 .qqwords 备份后再试。")
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        prefs.periodicBackgroundSync.unregisterOnChangeListener(onBackgroundSyncEnable)
        prefs.periodicBackgroundSyncInterval.unregisterOnChangeListener(onSyncIntervalChange)
    }
}
