package com.agentreader.mobile.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/**
 * Android: the status and navigation bars are transparent, so their icons have to match the colour
 * the app paints behind them. "Light bars" means *dark* icons, i.e. the opposite of a dark theme.
 *
 * Applied on every recomposition of the theme wrapper instead of once at startup, because 显示 →
 * 夜间 switches the background at runtime without recreating the activity.
 */
@Composable
actual fun ArSystemBarStyle(dark: Boolean) {
    val view = LocalView.current
    if (view.isInEditMode) return
    val window = view.context.findActivity()?.window ?: return
    SideEffect {
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
