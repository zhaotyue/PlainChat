package com.example

import android.os.Build
import android.view.View
import android.view.WindowInsets

/**
 * Pure-framework Edge-to-Edge WindowInsets adapter modeled on android-slim-template.
 * Zero AndroidX dependency; supports API 24–37+ including display cutouts and IME resize.
 */
object WindowInsetsHelper {

    fun applyEdgeToEdgeInsets(rootView: View) {
        rootView.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val mask = WindowInsets.Type.systemBars() or
                    WindowInsets.Type.displayCutout() or
                    WindowInsets.Type.ime()
                val bars = insets.getInsets(mask)
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            } else {
                @Suppress("DEPRECATION")
                view.setPadding(
                    insets.systemWindowInsetLeft,
                    insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight,
                    insets.systemWindowInsetBottom
                )
            }
            insets
        }
        rootView.requestApplyInsets()
    }
}
