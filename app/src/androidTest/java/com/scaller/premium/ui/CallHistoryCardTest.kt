package com.scaller.premium.ui

import android.provider.CallLog
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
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
class CallHistoryCardTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun detailsDoesNotCall_andSelectionReplacesCallingShortcuts() {
        val selectionMode = mutableStateOf(false)
        val selected = mutableStateOf(false)
        val events = mutableListOf<String>()
        val call = RecentCall(900000001L, "Synthetic history", "+15551230001", CallLog.Calls.INCOMING_TYPE, 1_700_000_000_000L, 42)
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(360.dp)) {
                    CallHistoryCard(call, swipeEnabled = true, selectionMode = selectionMode.value, selected = selected.value,
                        onSelect = { selected.value = !selected.value; events += "select" },
                        onDetails = { events += "details" }, onCall = { events += "call" },
                        onMessage = { events += "message" }, onWhatsApp = { events += "whatsapp" },
                        onTelegram = { events += "telegram" })
                }
            }
        }
        compose.onNodeWithContentDescription("Call ${call.name}").assertExists()
        for (action in listOf("Message", "WhatsApp", "Telegram")) {
            compose.onNodeWithContentDescription("$action ${call.name}").assertDoesNotExist()
            compose.onNodeWithText(action).assertDoesNotExist()
        }
        compose.onNodeWithTag("history-row:record:${call.id}").performTouchInput { click(Offset(width * .25f, centerY)) }
        compose.runOnIdle { assertEquals(listOf("details"), events) }
        compose.onNodeWithContentDescription("Call ${call.name}").performTouchInput { click() }
        compose.runOnIdle { assertEquals(listOf("details", "call"), events); selectionMode.value = true }
        compose.onNodeWithText("Details").assertDoesNotExist()
        for (action in listOf("Call", "Message", "WhatsApp", "Telegram")) {
            compose.onNodeWithContentDescription("$action ${call.name}").assertDoesNotExist()
        }
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
            .performTouchInput { click() }.assertIsOn()
        compose.runOnIdle { assertEquals("Selection must not dispatch any calling or messaging action", listOf("details", "call", "select"), events) }
    }
}
