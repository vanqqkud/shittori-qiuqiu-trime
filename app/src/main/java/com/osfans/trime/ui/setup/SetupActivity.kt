// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.ui.setup

import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import com.osfans.trime.util.appContext

/** First open only. Optional dictionary backups live in Profile settings. */
class SetupActivity : FragmentActivity() {
    companion object {
        fun shouldShowUp() = !Activation.configured(appContext)
    }

    private lateinit var activation: Activation

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        activation = Activation(this, savedInstanceState)
    }

    override fun onResume() {
        super.onResume()
        activation.resume()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (::activation.isInitialized && hasFocus) activation.wake()
    }

    override fun onPause() {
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
