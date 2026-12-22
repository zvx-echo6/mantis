// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.core.ui.component

import androidx.compose.material3.SnackbarDuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import org.meshtastic.core.ui.util.SnackbarManager
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class MeshtasticSnackbarTapTest {
    @Test
    fun tappingMessageDismissesItWithoutUndoingAndShowsNextMessage() = runComposeUiTest {
        val manager = SnackbarManager()
        var actions = 0
        setContent {
            CompositionLocalProvider(LocalDismissSnackbarOnTap provides true) {
                MeshtasticSnackbarProvider(manager) {}
            }
        }
        // Indefinite prevents a timeout from satisfying the tap assertions.
        manager.showSnackbar("Muted", "Undo", duration = SnackbarDuration.Indefinite) { actions++ }
        manager.showSnackbar("Saved", duration = SnackbarDuration.Indefinite)
        onNodeWithText("Muted").performTouchInput { click() }
        onNodeWithText("Muted").assertDoesNotExist()
        onNodeWithText("Saved").performTouchInput { click() }
        onNodeWithText("Saved").assertDoesNotExist()
        runOnIdle { assertEquals(0, actions) }
    }

    @Test
    fun tappingUndoRunsTheActionOnceAndClosesTheMessage() = runComposeUiTest {
        val manager = SnackbarManager()
        var actions = 0
        setContent {
            CompositionLocalProvider(LocalDismissSnackbarOnTap provides true) {
                MeshtasticSnackbarProvider(manager) {}
            }
        }
        manager.showSnackbar("Muted", "Undo", duration = SnackbarDuration.Indefinite) { actions++ }
        onNodeWithText("Undo").performTouchInput { click() }
        onNodeWithText("Muted").assertDoesNotExist()
        runOnIdle { assertEquals(1, actions) }
    }

    @Test
    fun platformsWithoutTapDismissalKeepTheMessageVisible() = runComposeUiTest {
        val manager = SnackbarManager()
        setContent { MeshtasticSnackbarProvider(manager) {} }
        manager.showSnackbar("Saved", duration = SnackbarDuration.Indefinite)
        onNodeWithText("Saved").performTouchInput { click() }
        onNodeWithText("Saved").assertExists()
    }
}
