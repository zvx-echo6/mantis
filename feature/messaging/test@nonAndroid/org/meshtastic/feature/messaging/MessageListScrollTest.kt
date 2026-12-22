// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.feature.messaging

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class MessageListScrollTest {
    @Test
    fun aFullPageFollowsNewMessagesNearTheBottom() = checkPageRefresh(start = 2, expectedKey = 51L)

    @Test
    fun aFullPageKeepsTheReadingPositionInHistory() = checkPageRefresh(start = 12, expectedKey = 38L)

    private fun checkPageRefresh(start: Int, expectedKey: Long) = runComposeUiTest {
        val state = LazyListState(firstVisibleItemIndex = start)
        val newest = mutableStateOf(50L)
        setContent {
            // Simulate a full page refresh. Stable keys preserve the visible row as index zero changes.
            val latest = newest.value
            AutoScrollToBottomPaged(state, itemCount = 50, newestUuid = latest, hasUnreadMessages = false)
            LazyColumn(modifier = Modifier.size(120.dp), state = state, reverseLayout = true) {
                items(count = 50, key = { latest - it }) { Box(Modifier.size(40.dp)) }
            }
        }
        // Wait until the initial load has settled, then leave the viewport where the reader was.
        runOnIdle { state.requestScrollToItem(start) }
        runOnIdle { assertEquals(50L - start, state.layoutInfo.visibleItemsInfo.first().key) }
        runOnIdle { newest.value = 51L }
        runOnIdle { assertEquals(expectedKey, state.layoutInfo.visibleItemsInfo.first().key) }
    }
}
