// SPDX-FileCopyrightText: 2015 - 2025 Rime community
// SPDX-License-Identifier: GPL-3.0-or-later
// Modified 2026-12-28. Local application identity only.
package com.osfans.trime.ui.main

import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import com.osfans.trime.BuildConfig
import com.osfans.trime.R

class AboutFragment : Fragment() {
    private val viewModel: MainViewModel by activityViewModels()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val ctx = requireContext()
        fun dp(value: Int) = (resources.displayMetrics.density * value + 0.5f).toInt()
        val column = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(40), dp(24), dp(56))
        }
        column.addView(ImageView(ctx).apply {
            setImageResource(R.mipmap.ic_app_icon)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, dp(100), dp(100))
        column.addView(TextView(ctx).apply {
            text = "球球同文"
            textSize = 25f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, dp(4))
        })
        column.addView(TextView(ctx).apply {
            text = BuildConfig.VERSION_NAME + "  ·  自动布署版 v2"
            textSize = 16f
            gravity = Gravity.CENTER
        })
        return ScrollView(ctx).apply {
            isFillViewport = true
            addView(column)
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.disableTopOptionsMenu()
    }
}
