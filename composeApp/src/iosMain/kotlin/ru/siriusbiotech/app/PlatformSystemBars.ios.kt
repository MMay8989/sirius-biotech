package ru.siriusbiotech.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import platform.Foundation.NSNotificationCenter
import platform.UIKit.UIApplication
import platform.UIKit.UIStatusBarStyle
import platform.UIKit.UIStatusBarStyleDarkContent
import platform.UIKit.UIStatusBarStyleLightContent
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/**
 * Tracks the desired iOS status-bar icon style so both UIKit container view controllers
 * (`preferredStatusBarStyle`) and SwiftUI hosts (`ContentView`) can observe live changes
 * under `UIViewControllerBasedStatusBarAppearance = true`.
 */
object IosSystemBarStyle {
    const val NOTIFICATION_NAME = "SiriusBiotechStatusBarStyleDidChange"

    var useLightIcons: Boolean = false
        private set

    private var hasApplied: Boolean = false

    fun preferredStatusBarStyle(): UIStatusBarStyle =
        if (useLightIcons) UIStatusBarStyleLightContent else UIStatusBarStyleDarkContent

    internal fun apply(lightIcons: Boolean) {
        if (hasApplied && useLightIcons == lightIcons) return
        hasApplied = true
        useLightIcons = lightIcons
        dispatch_async(dispatch_get_main_queue()) {
            runCatching {
                val app = UIApplication.sharedApplication
                app.connectedScenes
                    .mapNotNull { it as? UIWindowScene }
                    .flatMap { scene -> scene.windows.mapNotNull { it as? UIWindow } }
                    .forEach { window ->
                        window.rootViewController?.setNeedsStatusBarAppearanceUpdate()
                    }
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
