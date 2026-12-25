@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package ru.siriusbiotech.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.window.ComposeUIViewController
import platform.Foundation.NSBundle
import platform.Foundation.NSURLComponents
import platform.Foundation.NSUserDefaults
import platform.UIKit.UIModalPresentationFullScreen
import platform.UIKit.UIModalTransitionStyleCoverVertical
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.UIViewController
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

private const val DEFAULT_NAVIGATOR_API_BASE_URL = "https://158.160.205.107"
private const val KEY_STORED_BASE_URL = "sbs_base_url"
private val DEBUG_LOOPBACK_HOSTS = setOf("10.0.2.2", "127.0.0.1", "localhost", "::1")

internal fun isIosNavigatorDebugBuild(): Boolean {
    val flag = NSBundle.mainBundle.objectForInfoDictionaryKey("SBS_ALLOW_DEBUG_HTTP")
    if (flag is Boolean && flag) return true
    if (flag is String && flag.equals("true", ignoreCase = true)) return true
    val env = platform.Foundation.NSProcessInfo.processInfo.environment
    val sim = env["SIMULATOR_DEVICE_NAME"] as? String
    return !sim.isNullOrBlank()
}

internal fun normalizeIosNavigatorApiBaseUrl(raw: String?, isDebugBuild: Boolean): String? {
    val trimmed = raw?.trim()?.trimEnd('/') ?: return null
    if (trimmed.isEmpty()) return null
    val components = NSURLComponents(string = trimmed)
    val scheme = components.scheme?.lowercase().orEmpty()
    val host = components.host?.trim().orEmpty()
    if (host.isBlank()) return null
    if (!components.user.isNullOrBlank() || !components.password.isNullOrBlank()) return null
    if (!components.query.isNullOrBlank() || !components.fragment.isNullOrBlank()) return null
    val allowed = when (scheme) {
        "https" -> true
        "http" -> isDebugBuild && host.lowercase().removePrefix("[").removeSuffix("]") in DEBUG_LOOPBACK_HOSTS
        else -> false
    }
    return if (allowed) trimmed else null
}

internal fun resolveIosNavigatorApiBaseUrl(explicit: String?): String {
    val isDebug = isIosNavigatorDebugBuild()
    normalizeIosNavigatorApiBaseUrl(explicit, isDebug)?.let { return it }
    val saved = NSUserDefaults.standardUserDefaults.stringForKey(KEY_STORED_BASE_URL)
    normalizeIosNavigatorApiBaseUrl(saved, isDebug)?.let { return it }
    val plistUrl = NSBundle.mainBundle.objectForInfoDictionaryKey("SBS_API_BASE_URL") as? String
    normalizeIosNavigatorApiBaseUrl(plistUrl, isDebug)?.let { return it }
    return DEFAULT_NAVIGATOR_API_BASE_URL
}

internal data class IosNavigatorLaunchPayload(
    val request: NativeNavigatorLaunchRequest,
    val resolvedApiBaseUrl: String,
    val sequence: Int,
)

private data class PendingNavigatorLaunch(
    val request: NativeNavigatorLaunchRequest,
    val onReturned: () -> Unit,
)

/**
 * Manages the full-screen native iOS `mv/navigator` Floor-2 modal view controller so launching
 * from Sirius.Biotech MSS feels identical to Android's native `com.gmcnav.navi.MainActivity`:
 * zero bridge flash, full Metal/Skia frame budget while open, in-place updates on repeat
 * launch requests while already visible, and queued relaunch if requested while dismissal
 * animation is still in progress.
 */
private object IosNavigatorHost {
    private var presentedVc: UIViewController? = null
    private var activeOnReturned: (() -> Unit)? = null
    private var dismissalPending = false
    private var presentationPending = false
    private var dismissAfterPresentation = false
    private var pendingLaunch: PendingNavigatorLaunch? = null
    private val launchSeq = mutableIntStateOf(0)
    private val payloadState = mutableStateOf<IosNavigatorLaunchPayload?>(null)

    fun launch(
        request: NativeNavigatorLaunchRequest,
        onReturned: () -> Unit,
    ): Boolean {
        dispatch_async(dispatch_get_main_queue()) {
            if (dismissalPending) {
                // Queue the latest launch request until UIKit finishes dismissing the previous modal.
                pendingLaunch = PendingNavigatorLaunch(request = request, onReturned = onReturned)
                return@dispatch_async
            }
            launchOnMain(request, onReturned)
        }
        return true
    }

    private fun launchOnMain(
        request: NativeNavigatorLaunchRequest,
        onReturned: () -> Unit,
    ) {
        val apiBaseUrl = resolveIosNavigatorApiBaseUrl(request.apiBaseUrl)
        val nextSeq = launchSeq.intValue + 1
        launchSeq.intValue = nextSeq
        payloadState.value = IosNavigatorLaunchPayload(
            request = request,
            resolvedApiBaseUrl = apiBaseUrl,
            sequence = nextSeq,
        )
        activeOnReturned = onReturned
        dismissAfterPresentation = false

        val existing = presentedVc
        if (existing != null && (existing.presentingViewController != null || presentationPending)) {
            // Already visible or mid-presentation: Compose state observation handles the updated payload like onNewIntent.
            return
        }
        presentedVc = null
        presentationPending = false

        val presenter = findTopIosViewController()
        if (presenter == null || presenter.isBeingDismissed()) {
            val cb = activeOnReturned
            activeOnReturned = null
            cb?.invoke()
            return
        }

        val navVc = ComposeUIViewController(
            configure = {
                enforceStrictPlistSanityCheck = false
            },
        ) {
            val current = payloadState.value
            if (current != null) {
                IosFloor2NavigatorScreen(
                    payload = current,
                    onExit = { dismissCurrent() },
                )
            }
        }
        navVc.modalPresentationStyle = UIModalPresentationFullScreen
        navVc.modalTransitionStyle = UIModalTransitionStyleCoverVertical
        navVc.modalPresentationCapturesStatusBarAppearance = true
        navVc.overrideUserInterfaceStyle = UIUserInterfaceStyle.UIUserInterfaceStyleLight
        presentedVc = navVc
        presentationPending = true
        presenter.presentViewController(navVc, animated = true) {
            presentationPending = false
            if (dismissAfterPresentation) {
                dismissAfterPresentation = false
                dismissCurrent()
            }
        }
    }

    private fun dismissCurrent() {
        dispatch_async(dispatch_get_main_queue()) {
            if (dismissalPending) return@dispatch_async
            if (presentationPending) {
                dismissAfterPresentation = true
                return@dispatch_async
            }
            dismissalPending = true
            val vc = presentedVc
            val cb = activeOnReturned
            presentedVc = null
            activeOnReturned = null

            // Restore the underlying MSS tab immediately so the menu is ready as the map dismisses.
            cb?.invoke()

            val finishDismissal = {
                dismissalPending = false
                val queued = pendingLaunch
                pendingLaunch = null
                if (queued != null) {
                    launchOnMain(queued.request, queued.onReturned)
                }
            }

            if (vc != null && vc.presentingViewController != null) {
                vc.dismissViewControllerAnimated(true) {
                    finishDismissal()
                }
            } else {
                finishDismissal()
            }
        }
    }
}

@Composable
actual fun rememberNativeNavigatorLauncher(
    onReturned: () -> Unit,
): (NativeNavigatorLaunchRequest) -> Boolean {
    val latestOnReturned by rememberUpdatedState(onReturned)
    return remember {
        { request ->
            IosNavigatorHost.launch(
                request = request,
                onReturned = { latestOnReturned() },
            )
        }
    }
}
