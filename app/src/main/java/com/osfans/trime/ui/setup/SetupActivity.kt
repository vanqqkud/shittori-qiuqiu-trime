// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.ui.setup

import android.content.Intent
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.osfans.trime.core.IntegratedSetup
import com.osfans.trime.data.prefs.AppPrefs
import com.osfans.trime.data.sync.DataStorageMode
import com.osfans.trime.data.sync.RimeDataSync
import com.osfans.trime.util.InputMethodUtils
import com.osfans.trime.util.appContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Transparent first-run router. Android retains all three consent decisions. */
class SetupActivity : FragmentActivity() {
    companion object {
        private val flags get() = appContext.getSharedPreferences("integrated", 0)
        fun shouldShowUp() = !flags.getBoolean("configured", false)
    }

    private var phase = "start"
    private var pickerLostFocus = false
    private val enable = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        phase = "enabled"
        advance()
    }
    private val directory = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        phase = "saving"
        lifecycleScope.launch {
            if (uri != null) {
                val linked = withContext(Dispatchers.IO) {
                    runCatching {
                        RimeDataSync.persistTreeUri(applicationContext, uri)
                        check(RimeDataSync.hasExternalAccess())
                        AppPrefs.defaultInstance().profile.dataStorageMode.setValue(DataStorageMode.EXTERNAL_SYNC)
                    }.isSuccess
                }
                if (linked) IntegratedSetup.start()
                else Toast.makeText(applicationContext, "原文件夹未改动。当前使用应用存储，可在配置中关联空的 RimeQQ 文件夹。", Toast.LENGTH_LONG).show()
            }
            flags.edit().putBoolean("folderHandled", true).apply()
            phase = "start"
            advance()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        phase = savedInstanceState?.getString("step") ?: "start"
        if (phase == "saving") phase = "start"
        if (phase == "picker") pickerLostFocus = true
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("step", phase)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        window.decorView.post { advance() }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus && phase == "picker") pickerLostFocus = true
        if (hasFocus) window.decorView.post { advance() }
    }

    private fun advance() {
        if (isFinishing || isDestroyed || !hasWindowFocus()) return
        if (phase == "folder" || phase == "enabling" || phase == "saving" || phase == "closing") return
        if (phase == "picker") {
            if (pickerLostFocus || InputMethodUtils.checkIsTrimeSelected()) {
                phase = "closing"
                window.decorView.postDelayed({ closeSetup() }, 400)
            }
            return
        }
        if (phase == "start" && !flags.getBoolean("folderHandled", false) && !RimeDataSync.hasExternalAccess()) {
            launchDataPathPicker()
            return
        }
        if (!InputMethodUtils.checkIsTrimeEnabled()) {
            if (phase == "enabled") {
                finish()
                return
            }
            phase = "enabling"
            runCatching { enable.launch(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
                .onFailure { finish() }
            return
        }
        if (InputMethodUtils.checkIsTrimeSelected()) {
            closeSetup()
            return
        }
        phase = "picker"
        runCatching { InputMethodUtils.showImePicker() }.onFailure { finish() }
        // A few OEM pickers do not send a focus event.
        window.decorView.postDelayed({ if (phase == "picker" && !pickerLostFocus && !isDestroyed) closeSetup() }, 10_000L)
    }

    private fun closeSetup() {
        if (isFinishing || isDestroyed) return
        if (InputMethodUtils.checkIsTrimeSelected()) flags.edit().putBoolean("configured", true).apply()
        finish()
    }

    fun launchDataPathPicker() {
        phase = "folder"
        val root = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:")
        Toast.makeText(this, "新建或选择 RimeQQ 保留学习词库，返回可跳过", Toast.LENGTH_LONG).show()
        runCatching { directory.launch(root) }.onFailure {
            flags.edit().putBoolean("folderHandled", true).apply()
            phase = "start"
            advance()
        }
    }

    fun updateButtons() = advance()
    fun refreshCurrentFragment() = advance()
}
