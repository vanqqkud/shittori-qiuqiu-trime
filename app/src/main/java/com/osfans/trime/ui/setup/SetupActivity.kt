// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.ui.setup

import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.osfans.trime.core.IntegratedSetup
import com.osfans.trime.data.sync.RootTree
import com.osfans.trime.util.appContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class SetupActivity : FragmentActivity() {
    companion object {
        fun shouldShowUp() = !Activation.configured(appContext) ||
            !IntegratedSetup.deployed() || !IntegratedSetup.linked()
    }

    private lateinit var activation: Activation
    private var activating = false
    private var resumed = false
    private var picking = false
    private var asked = false
    private var retryWhenBack = false
    private var job: Job? = null
    private var timer: Job? = null
    private var attempts = 0
    private val folder = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        picking = false
        val uri = result.data?.data
        when {
            result.resultCode != RESULT_OK || uri == null -> needFolder("请将自己的 1.0.7 或可信分享版 RimeQQ 放到内部存储最外层。")
            !RootTree.valid(uri) -> needFolder("选错了位置。请进手机存储下的 RimeQQ，避开 Download 和备份目录。")
            else -> prepare(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        activation = Activation(this, savedInstanceState)
        picking = savedInstanceState?.getBoolean("picking") ?: false
        draw("正在检查内部存储下的 RimeQQ…仅选择可信的方案和脚本。")
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        if (picking || job?.isActive == true) return
        when {
            activating -> activation.resume()
            IntegratedSetup.linked() && IntegratedSetup.deployed() -> activate()
            IntegratedSetup.linked() && (!asked || retryWhenBack) -> prepare(null)
            !asked -> choose()
        }
    }

    private fun choose() {
        if (picking) return
        asked = true
        picking = true
        timer?.cancel()
        try {
            folder.launch(RootTree.picker())
        } catch (_: Exception) {
            picking = false
            needFolder("无法打开系统文件选择器，请确认系统「文件」应用已启用。")
        }
    }

    private fun needFolder(reason: String) {
        asked = true
        draw(reason + "\n\n打开 RimeQQ 后，点「使用此文件夹」并允许访问。", "打开 RimeQQ") { choose() }
    }

    private fun prepare(uri: Uri?) {
        asked = true
        retryWhenBack = false
        timer?.cancel()
        draw("正在读取个人版或分享版配置、部署词库并同步学习记录。\n首次部署需要一些时间，请稍候。")
        val work = IntegratedSetup.begin(uri)
        job = lifecycleScope.launch {
            val slow = launch {
                delay(15_000L)
                draw("正在等待词库编译和首次同步完成。\n应用会自动重试，无需手动点部署。")
            }
            val result = try { work.await() } finally { slow.cancel() }
            when (result) {
                IntegratedSetup.Result.Done -> {
                    if (!com.osfans.trime.data.prefs.AppPrefs.defaultInstance().profile.lastBackgroundSyncStatus.getValue()) {
                        android.widget.Toast.makeText(this@SetupActivity,
                            "键盘已就绪，首次词库同步未完成，稍后会自动重试。", android.widget.Toast.LENGTH_LONG).show()
                    }
                    activate()
                }
                is IntegratedSetup.Result.Missing -> {
                    retryWhenBack = true
                    draw(result.help + "\n\n复制完成后回到这里，会自动检查。", "重新检查") {
                        attempts = 0
                        prepare(null)
                    }
                    if (++attempts <= 12) timer = lifecycleScope.launch {
                        delay(5_000L)
                        if (resumed && retryWhenBack) prepare(null)
                    }
                }
                is IntegratedSetup.Result.Failed -> draw(result.help, "重试") {
                    if (IntegratedSetup.linked()) prepare(null) else choose()
                }
            }
        }
    }

    private fun activate() {
        activating = true
        draw("请勾选「球球同文1.0.7」旁的方框或开关，确认启用后返回。")
        if (resumed) activation.resume()
    }

    private fun draw(message: String, button: String? = null, click: (() -> Unit)? = null) {
        val pad = (resources.displayMetrics.density * 24).toInt()
        val page = ScrollView(this).apply {
            setBackgroundColor(Color.rgb(249, 251, 255))
            isFillViewport = true
        }
        val body = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            orientation = LinearLayout.VERTICAL
            setPadding(pad, 3 * pad, pad, 3 * pad)
        }
        fun line(value: String, size: Float, color: Int) {
            body.addView(TextView(this).apply {
                text = value
                textSize = size
                gravity = Gravity.CENTER
                setTextColor(color)
                setPadding(0, 0, 0, pad)
            })
        }
        line("球球同文1.0.7", 24f, Color.rgb(18, 36, 78))
        line("内部存储 / RimeQQ", 17f, Color.rgb(29, 75, 145))
        line(message, 16f, Color.rgb(45, 58, 81))
        if (button == null) body.addView(ProgressBar(this)) else {
            body.addView(Button(this).apply {
                text = button
                setOnClickListener { click?.invoke() }
            })
        }
        page.addView(body)
        setContentView(page)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (activating && hasFocus) activation.wake()
    }
    override fun onPause() {
        resumed = false
        activation.pause()
        super.onPause()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("picking", picking)
        activation.save(outState)
        super.onSaveInstanceState(outState)
    }
    fun updateButtons() = activation.wake()
    fun refreshCurrentFragment() = activation.wake()
}
