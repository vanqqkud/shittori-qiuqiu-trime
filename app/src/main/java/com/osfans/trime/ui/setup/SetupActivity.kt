// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.ui.setup

import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.osfans.trime.core.IntegratedSetup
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
    private var job: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        activation = Activation(this, savedInstanceState)
        draw("正在准备输入法…")
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        if (job?.isActive == true) return
        when {
            activating -> activation.resume()
            IntegratedSetup.deployed() -> activate()
            else -> prepare()
        }
    }

    private fun prepare() {
        draw("正在读取配置……")
        val work = IntegratedSetup.begin()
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
                is IntegratedSetup.Result.Failed -> draw(result.help, "重试") { prepare() }
            }
        }
    }

    private fun activate() {
        activating = true
        draw("请勾选「球球同文v1.1.2」旁的方框或开关，确认启用后返回。")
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
        line("球球同文v1.1.2", 24f, Color.rgb(18, 36, 78))
        line("Android/data/com.osfans.trime.qiuqiu.v112/files/RimeQQ", 17f, Color.rgb(29, 75, 145))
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
        activation.save(outState)
        super.onSaveInstanceState(outState)
    }
    fun updateButtons() = activation.wake()
    fun refreshCurrentFragment() = activation.wake()
}
