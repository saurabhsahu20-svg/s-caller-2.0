package com.scaller.premium.ui

import android.provider.CallLog
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scaller.premium.data.RecentCall
import com.scaller.premium.data.groupCallHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CallHistoryGroupUiTest {
    @get:Rule val compose = createComposeRule()

    private val records = listOf(
        RecentCall(900010001L, "Earlier fixture", "+12025550180", CallLog.Calls.INCOMING_TYPE, 1_700_030_000_000L, 11),
        RecentCall(900010002L, "Middle fixture", "+12025550180", CallLog.Calls.OUTGOING_TYPE, 1_700_040_000_000L, 22),
        RecentCall(900010003L, "Latest fixture", "+12025550180", CallLog.Calls.MISSED_TYPE, 1_700_050_000_000L, 0),
    )
    private val group = groupCallHistory(records).single()

    @Test fun groupActionsExposeTheLatestCall_butHistoryAndDeleteKeepTheWholeGroupScope() {
        val events = mutableListOf<String>()
        var historyIds = emptyList<Long>()
        var deletedIds = emptyList<Long>()
        var editedNumber: String? = null
        compose.setContent {
            SCallerTheme("emerald") {
                Surface {
                    Box(Modifier.width(360.dp)) {
                        CallHistoryGroupCard(group, swipeEnabled = true, selectionMode = false, selected = false,
                            onSelect = { events += "select" },
                            onDetails = { historyIds = group.ids; events += "history" },
                            onCall = { events += "call" }, onMessage = { events += "message" },
                            onWhatsApp = { events += "whatsapp" }, onTelegram = { events += "telegram" },
                            onEditNumber = { editedNumber = group.latest.number; events += "edit" },
                            onDeleteGroup = { deletedIds = group.ids; events += "delete-group" })
                    }
                }
            }
        }
        compose.onNodeWithText("Latest fixture").assertIsDisplayed()
        compose.onNodeWithText("Earlier fixture").assertDoesNotExist()
        compose.onNodeWithText("3 calls · 1 incoming · 1 outgoing · 1 missed").assertIsDisplayed()
        compose.onNodeWithText("History").performTouchInput { click() }
        compose.onNodeWithText("More").performTouchInput { click() }
        compose.onNodeWithText("Edit number before call").performTouchInput { click() }
        compose.onNodeWithText("More").performTouchInput { click() }
        compose.onNodeWithText("Delete group").performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(group.ids, historyIds)
            assertEquals(group.ids, deletedIds)
            assertEquals(group.latest.number, editedNumber)
            assertEquals(listOf("history", "edit", "delete-group"), events)
        }
    }

    @Test fun selectingAGroupReplacesEveryCallingAndDeletionAction_withWholeGroupSelection() {
        val selected = mutableStateOf(false)
        var selectedIds = emptyList<Long>()
        val unintended = mutableListOf<String>()
        compose.setContent {
            SCallerTheme("emerald") {
                Surface {
                    Box(Modifier.width(360.dp)) {
                        CallHistoryGroupCard(group, swipeEnabled = true, selectionMode = true, selected = selected.value,
                            onSelect = { selected.value = true; selectedIds = group.ids },
                            onDetails = { unintended += "history" }, onCall = { unintended += "call" },
                            onMessage = { unintended += "message" }, onWhatsApp = { unintended += "whatsapp" },
                            onTelegram = { unintended += "telegram" }, onEditNumber = { unintended += "edit" },
                            onDeleteGroup = { unintended += "delete" })
                    }
                }
            }
        }
        for (label in listOf("History", "More", "Delete group", "Edit number before call")) {
            compose.onNodeWithText(label).assertDoesNotExist()
        }
        for (action in listOf("Call", "Message", "WhatsApp", "Telegram")) {
            compose.onNodeWithContentDescription("$action ${group.latest.name}").assertDoesNotExist()
        }
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
            .performTouchInput { click() }.assertIsOn()
        compose.runOnIdle {
            assertEquals(group.ids, selectedIds)
            assertTrue("Selection must not invoke any ordinary row action", unintended.isEmpty())
        }
    }

    @Test fun detailsRouteIndividualDeletionToThatExactRecord_andGroupDeletionSeparately() {
        val deletedRecords = mutableListOf<RecentCall>()
        val deletedGroups = mutableListOf<List<Long>>()
        val unintended = mutableListOf<String>()
        compose.setContent {
            SCallerTheme("emerald") {
                Surface(Modifier.fillMaxSize()) {
                    CallHistoryDetailsSheet(group.latest, group.records, contact = null, onDismiss = {},
                        onCall = { unintended += "call" }, onMessage = { unintended += "message" },
                        onDeleteRecord = { deletedRecords += it }, onDeleteGroup = { deletedGroups += group.ids })
                }
            }
        }
        val olderRecord = group.records.last()
        compose.onNode(hasScrollToIndexAction()).performScrollToKey("detail:${olderRecord.id}")
        compose.onNodeWithTag("history-record-delete:${olderRecord.id}").performScrollTo()
        compose.waitForIdle()
        compose.onNodeWithTag("history-record-delete:${olderRecord.id}").performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(listOf(olderRecord), deletedRecords)
            assertTrue("Individual deletion cannot invoke the group callback", deletedGroups.isEmpty())
        }
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        compose.onNodeWithTag("history-group-delete").performScrollTo()
        compose.waitForIdle()
        compose.onNodeWithText("Delete group (3 calls)").assertIsDisplayed()
        compose.onNodeWithTag("history-group-delete").performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(listOf(olderRecord), deletedRecords)
            assertEquals(listOf(group.ids), deletedGroups)
            assertTrue(unintended.isEmpty())
        }
    }
}
