// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.core.ui.util

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager

/** Opt in from the iPhone host. Other clients keep their current focus behavior. */
@Suppress("CompositionLocalAllowlist")
val LocalDismissKeyboardOnBackgroundTap = staticCompositionLocalOf { false }

@Composable
fun Modifier.dismissKeyboardOnBackgroundTap(): Modifier {
    if (!LocalDismissKeyboardOnBackgroundTap.current) return this
    // Resolve focus where the modifier is attached. Expanded search has its own dialog window.
    return composed {
        val focus = LocalFocusManager.current
        pointerInput(focus) {
            awaitEachGesture {
                // Let text fields, buttons, selection handles and scrollable content take the gesture first.
                val down = awaitFirstDown()
                val up = waitForUpOrCancellation() ?: return@awaitEachGesture
                if (
                    up.id == down.id &&
                        up.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis &&
                        (up.position - down.position).getDistance() <= viewConfiguration.touchSlop
                ) {
                    focus.clearFocus()
                }
            }
        }
    }
}
