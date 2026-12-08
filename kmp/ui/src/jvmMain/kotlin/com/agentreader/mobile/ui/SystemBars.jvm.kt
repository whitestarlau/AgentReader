package com.agentreader.mobile.ui

import androidx.compose.runtime.Composable

/** Desktop windows have no system bars to tint: the window frame belongs to the OS. */
@Composable
actual fun ArSystemBarStyle(dark: Boolean) = Unit
