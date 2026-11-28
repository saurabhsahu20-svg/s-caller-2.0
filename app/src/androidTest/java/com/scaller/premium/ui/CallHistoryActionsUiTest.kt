package com.scaller.premium.ui

import android.provider.CallLog
import android.telecom.TelecomManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scaller.premium.data.RecentCall
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CallHistoryActionsUiTest {
    @get:Rule val compose = createComposeRule()

    private val syntheticCall = RecentCall(900000002L, "Synthetic actions", "+15551230002",
        CallLog.Calls.OUTGOING_TYPE, 1_700_000_000_000L, 12)

    @Test fun editAndDeleteDispatchOnlyTheirOwnAction_andDisappearDuringSelection() {
        val events = mutableListOf<String>()
        val selecting = mutableStateOf(false)
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(360.dp)) {
                    CallHistoryCard(syntheticCall, swipeEnabled = true, selectionMode = selecting.value, selected = false,
                        onSelect = { events += "select" }, onDetails = { events += "details" },
                        onCall = { events += "call" }, onMessage = { events += "message" },
                        onWhatsApp = { events += "whatsapp" }, onTelegram = { events += "telegram" },
                        onEditNumber = { events += "edit" }, onDelete = { events += "delete" })
                }
            }
        }
        compose.onNodeWithTag("history-more:record:${syntheticCall.id}").performTouchInput { click() }
        compose.onNodeWithText("Edit number before call").performTouchInput { click() }
        compose.runOnIdle { assertEquals(listOf("edit"), events) }
        compose.onNodeWithTag("history-more:record:${syntheticCall.id}").performTouchInput { click() }
        compose.onNodeWithText("Delete this call").performTouchInput { click() }
        compose.runOnIdle { assertEquals(listOf("edit", "delete"), events); selecting.value = true }
        compose.onNodeWithTag("history-more:record:${syntheticCall.id}").assertDoesNotExist()
        compose.onNodeWithText("Edit number before call").assertDoesNotExist()
        compose.onNodeWithText("Delete this call").assertDoesNotExist()
    }

    @Test fun privateRecordCannotFillAnUnknownNumber_butMayRequestDeletion() {
        val events = mutableListOf<String>()
        val hidden = syntheticCall.copy(number = "", name = "Private caller", numberPresentation = TelecomManager.PRESENTATION_RESTRICTED)
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(360.dp)) {
                    CallHistoryCard(hidden, swipeEnabled = true, selectionMode = false, selected = false,
                        onSelect = {}, onDetails = { events += "details" }, onCall = { events += "call" }, onMessage = { events += "message" },
                        onWhatsApp = {}, onTelegram = {}, onEditNumber = { events += "edit" }, onDelete = { events += "delete" })
                }
            }
        }
        compose.onNodeWithContentDescription("Call Private caller").assertIsNotEnabled()
        compose.onNodeWithTag("history-row:record:${hidden.id}").performTouchInput { click(Offset(width * .25f, centerY)) }
        compose.onNodeWithTag("history-more:record:${syntheticCall.id}").performTouchInput { click() }
        compose.onNodeWithText("Edit number before call").assertIsNotEnabled()
        compose.onNodeWithText("Delete this call").assertIsEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals(listOf("details", "delete"), events) }
    }

    @Test fun selectionDeletionDoesNotRequireAVisibleNumber_andEmptySelectionCannotDelete() {
        val count = mutableStateOf(1)
        var deletes = 0
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(360.dp)) {
                    CallHistorySelectionBar(count.value, 0, false, onSelectShown = {}, onCopy = {}, onShare = {}, onCancel = {},
                        onDelete = { deletes++ })
                }
            }
        }
        compose.onNodeWithText("Copy").assertIsNotEnabled()
        compose.onNodeWithText("Share").assertIsNotEnabled()
        compose.onNodeWithText("Delete selected calls").assertIsEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, deletes); count.value = 0 }
        compose.onNodeWithText("Delete selected calls").assertIsNotEnabled()
    }
}
