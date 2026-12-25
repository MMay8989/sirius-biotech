package ru.siriusbiotech.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import platform.Foundation.NSRecursiveLock

/**
 * Lightweight LIFO back-navigation dispatcher for iOS interactive edge-swipe / host bridges.
 * Individual screens also provide the authentic MSS top-bar Back button (`←`).
 */
object IosBackDispatcher {
    private val lock = NSRecursiveLock()
    private val handlers = mutableListOf<() -> Unit>()

    fun canGoBack(): Boolean {
        lock.lock()
        return try {
            handlers.isNotEmpty()
        } finally {
            lock.unlock()
        }
    }

    fun dispatchBack(): Boolean {
        val top: (() -> Unit)? = run {
            lock.lock()
            try {
                handlers.lastOrNull()
            } finally {
                lock.unlock()
            }
        }
        if (top == null) return false
        top()
        return true
    }

    internal fun register(handler: () -> Unit): () -> Unit {
        lock.lock()
        try {
            handlers.add(handler)
        } finally {
            lock.unlock()
        }
        return {
            lock.lock()
            try {
                handlers.remove(handler)
            } finally {
                lock.unlock()
            }
        }
    }
}

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    val currentOnBack by rememberUpdatedState(onBack)
    DisposableEffect(enabled) {
        if (!enabled) {
            onDispose { }
        } else {
            val unregister = IosBackDispatcher.register { currentOnBack() }
            onDispose { unregister() }
        }
    }
}
