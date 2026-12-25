@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package ru.siriusbiotech.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import platform.UIKit.UIActivityViewController
import platform.UIKit.popoverPresentationController
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

@Composable
actual fun rememberShareAction(): (title: String, text: String) -> Boolean = remember {
    { title, text ->
        runCatching {
            val payload = when {
                title.isNotBlank() && text.isNotBlank() && !text.startsWith(title) -> "$title\n$text"
                text.isNotBlank() -> text
                else -> title
            }
            if (payload.isBlank()) return@runCatching false
            val presenter = findTopIosViewController() ?: return@runCatching false
            val controller = UIActivityViewController(
                activityItems = listOf(payload),
                applicationActivities = null,
            )
            controller.popoverPresentationController?.apply {
                sourceView = presenter.view
                sourceRect = presenter.view.bounds
            }
            dispatch_async(dispatch_get_main_queue()) {
                presenter.presentViewController(controller, animated = true, completion = null)
            }
            true
        }.getOrDefault(false)
    }
}
