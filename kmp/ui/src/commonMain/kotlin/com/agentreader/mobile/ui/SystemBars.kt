package com.agentreader.mobile.ui

import androidx.compose.runtime.Composable

/**
 * Paints the system bar icons for whatever the app puts behind them.
 *
 * The phone shell draws edge to edge: [AgentReaderApp]'s background covers the whole window and the
 * content is inset by hand, so the status bar sits on the reading theme's own colour instead of on a
 * bar the window paints. That colour flips with 白纸 / 护眼 / 夜间, and the platform default — light
 * icons — is only readable on 夜间.
 *
 * [dark] describes the *background*, not the icons: a dark theme wants light (white) icons.
 */
@Composable
expect fun ArSystemBarStyle(dark: Boolean)
