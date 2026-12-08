package com.agentreader.mobile.ui

import androidx.compose.runtime.Composable

/**
 * iOS has no system bars of its own: the status bar belongs to the hosting `UIViewController`, and
 * its style is driven by the preferredStatusBarStyle the SwiftUI shell (or Info.plist) chooses.
 * Nothing to paint from inside Compose.
 */
@Composable
actual fun ArSystemBarStyle(dark: Boolean) = Unit
