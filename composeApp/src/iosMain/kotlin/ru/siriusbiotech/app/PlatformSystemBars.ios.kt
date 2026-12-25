package ru.siriusbiotech.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import platform.Foundation.NSNotificationCenter
import platform.UIKit.UIApplication
import platform.UIKit.UIStatusBarStyle
import platform.UIKit.UIStatusBarStyleDarkContent
import platform.UIKit.UIStatusBarStyleLightContent
import platform.UIKit.setStatusBarStyle
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/**
 * Tracks the desired iOS status-bar icon style so both UIKit container view controllers
 * (`preferredStatusBarStyle`) and SwiftUI hosts can observe live changes.
 */
object IosSystemBarStyle {
    const val NOTIFICATION_NAME = "SiriusBiotechStatusBarStyleDidChange"

    var useLightIcons: Boolean = false
        private set

    fun preferredStatusBarStyle(): UIStatusBarStyle =
        if (useLightIcons) UIStatusBarStyleLightContent else UIStatusBarStyleDarkContent

    internal fun apply(lightIcons: Boolean) {
        if (useLightIcons == lightIcons) return
        useLightIcons = lightIcons
        dispatch_async(dispatch_get_main_queue()) {
            val style = preferredStatusBarStyle()
            runCatching {
                @Suppress("DEPRECATION")
                UIApplication.sharedApplication.setStatusBarStyle(style, animated = true)
            }
            runCatching {
                findTopIosViewController()?.setNeedsStatusBarAppearanceUpdate()
            }
            NSNotificationCenter.defaultCenter.postNotificationName(
                aName = NOTIFICATION_NAME,
                `object` = null,
            )
        }
    }
}

@Composable
actual fun PlatformSystemBars(useLightIcons: Boolean) {
    SideEffect {
        IosSystemBarStyle.apply(useLightIcons)
    }
}
