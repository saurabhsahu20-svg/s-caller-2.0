package com.scaller.premium.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scaller.premium.data.ContactEntry
import com.scaller.premium.data.searchContactEntries
import com.scaller.premium.testutil.capturePreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ContactSearchUiTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun progressiveNameSearch_routesExplicitCallAndEditToTheMatchingNumber() {
        val samira = ContactEntry(900000021L, "Samira Sample", "+15551230021", null)
        val samuel = ContactEntry(900000022L, "Samuel Example", "+15551230022", null)
        val contacts = listOf(samira, samuel)
        val query = mutableStateOf("")
        val calls = mutableListOf<String>()
        val edits = mutableListOf<String>()
        val details = mutableListOf<String>()
        var savedContactEdits = 0
        var closed = 0
        compose.setContent {
            SCallerTheme("emerald") {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.onBackground) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        Column(Modifier.width(360.dp).testTag("contact-search-fixture")) {
                            ContactSearchHeader(query.value, { query.value = it }, { closed++ })
                            Column(Modifier.fillMaxWidth().padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                searchContactEntries(contacts, query.value).forEach { contact ->
                                    key(contact.id, contact.number) {
                                        ContactSearchRow(contact,
                                            onDetails = { details += contact.number },
                                            onCall = { calls += contact.number },
                                            onMessage = {}, swipeEnabled = true,
                                            onEditNumber = { edits += contact.number },
                                            onEditContact = { savedContactEdits++ })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        compose.onNodeWithTag("contact-search-query").performTextInput("sa")
        compose.onNodeWithText(samira.name).assertIsDisplayed()
        compose.onNodeWithText(samuel.name).assertIsDisplayed()
        compose.runOnIdle {
            assertEquals("sa", query.value)
            assertTrue(calls.isEmpty())
            assertTrue(edits.isEmpty())
        }
        compose.onNodeWithTag("contact-search-query").performTextInput("mi")
        compose.onNodeWithText(samira.name).assertIsDisplayed()
        compose.onNodeWithText(samuel.name).assertDoesNotExist()
        compose.runOnIdle {
            assertEquals("sami", query.value)
            assertTrue(calls.isEmpty())
            assertTrue(edits.isEmpty())
        }
        compose.onNodeWithTag("contact-search-query").performImeAction()
        capturePreview(compose.onNodeWithTag("contact-search-fixture"), "feature-contact-search-live.png")
        row(samira).performTouchInput { click(Offset(width * .3f, centerY)) }
        compose.runOnIdle {
            assertEquals(listOf(samira.number), details)
            assertTrue("A name tap must open details without placing a call", calls.isEmpty())
            assertTrue(edits.isEmpty())
        }

        compose.onNodeWithContentDescription("Call ${samira.name}, ${samira.number}").performClick()
        compose.runOnIdle {
            assertEquals(listOf(samira.number), calls)
            assertTrue(edits.isEmpty())
            assertEquals("sami", query.value)
        }
        compose.onNodeWithContentDescription("More for ${samira.name}").performClick()
        compose.onNodeWithText("Edit number before call").performClick()
        compose.runOnIdle {
            assertEquals(listOf(samira.number), edits)
            assertEquals("Editing must not invoke another call", listOf(samira.number), calls)
            assertEquals(listOf(samira.number), details)
            assertEquals(0, savedContactEdits)
            assertEquals(0, closed)
            assertEquals("sami", query.value)
        }
    }

    @Test
    fun nameAndNumberSearch_swipesRouteEachFullNumber_onceWithoutChangingQuery() {
        val primary = ContactEntry(900000031L, "Samira Sample", "+15551230031", null)
        val alternate = primary.copy(number = "+15551230999")
        val other = ContactEntry(900000032L, "Samuel Example", "+15551230032", null)
        val query = mutableStateOf("")
        val calls = mutableListOf<String>()
        val messages = mutableListOf<String>()
        val details = mutableListOf<String>()
        showSearch(listOf(primary, alternate, other), query,
            onDetails = { details += it.number }, onCall = { calls += it.number }, onMessage = { messages += it.number })

        compose.onNodeWithTag("contact-search-query").performTextInput("sami")
        row(primary).assertIsDisplayed()
        row(alternate).assertIsDisplayed()
        row(other).assertDoesNotExist()
        compose.runOnIdle {
            assertTrue("Typing must not place a call", calls.isEmpty())
            assertTrue("Typing must not open a message", messages.isEmpty())
        }
        // A name result is the actual production swipe surface, including while search owns focus.
        row(primary).performTouchInput {
            down(Offset(width * .15f, centerY))
            moveTo(Offset(width * .75f, centerY), delayMillis = 300)
        }
        compose.runOnIdle { assertTrue("A held swipe must wait for release", calls.isEmpty()) }
        capturePreview(compose.onNodeWithTag("contact-search-fixture"), "feature-contact-search-swipe-name.png")
        row(primary).performTouchInput { up() }
        swipeLeft(alternate)
        compose.runOnIdle {
            assertEquals(listOf(primary.number), calls)
            assertEquals("Same saved contact, different number must retain its own target", listOf(alternate.number), messages)
            assertEquals("sami", query.value)
        }

        compose.onNodeWithTag("contact-search-query").performTextReplacement("30032")
        row(primary).assertDoesNotExist()
        row(alternate).assertDoesNotExist()
        row(other).assertIsDisplayed()
        compose.runOnIdle {
            assertEquals("Refiltering must not invoke a call", listOf(primary.number), calls)
            assertEquals(listOf(alternate.number), messages)
        }
        swipeRight(other)
        row(other).performTouchInput {
            down(Offset(width * .75f, centerY))
            moveTo(Offset(width * .15f, centerY), delayMillis = 300)
        }
        capturePreview(compose.onNodeWithTag("contact-search-fixture"), "feature-contact-search-swipe-number.png")
        row(other).performTouchInput { up() }
        compose.runOnIdle {
            assertEquals("Call the full saved number, never the partial numeric query", listOf(primary.number, other.number), calls)
            assertEquals(listOf(alternate.number, other.number), messages)
            assertEquals("30032", query.value)
            assertTrue("Swiping must not also open contact details", details.isEmpty())
        }
        row(other).performTouchInput { click(Offset(width * .3f, centerY)) }
        compose.runOnIdle {
            assertEquals(listOf(other.number), details)
            assertEquals(listOf(primary.number, other.number), calls)
            assertEquals(listOf(alternate.number, other.number), messages)
        }
    }

    @Test
    fun disabledSearchSwipes_keepTapPhoneAndMenuActionsDistinct() {
        val contact = ContactEntry(900000041L, "No shortcut sample", "+15551230041", null)
        val query = mutableStateOf("")
        val actions = mutableListOf<String>()
        showSearch(listOf(contact), query, swipeEnabled = false,
            onDetails = { actions += "details:${it.id}:${it.number}" },
            onCall = { actions += "call:${it.number}" },
            onMessage = { actions += "message:${it.number}" },
            onEditNumber = { actions += "edit-number:${it.number}" },
            onEditContact = { actions += "edit-contact:${it.id}" },
            onHistory = { actions += "history:${it.number}" })
        compose.onNodeWithTag("contact-search-query").performTextInput("shortcut")
        compose.onNodeWithTag("contact-search-query").performImeAction()
        swipeRight(contact)
        swipeLeft(contact)
        compose.runOnIdle { assertTrue("Disabled swipes must not fall through into a tap call", actions.isEmpty()) }

        row(contact).performTouchInput { click(Offset(width * .3f, centerY)) }
        compose.onNodeWithContentDescription("Call ${contact.name}, ${contact.number}").performTouchInput { click() }
        compose.runOnIdle { assertEquals(listOf("details:${contact.id}:${contact.number}", "call:${contact.number}"), actions) }
        for (label in listOf("Edit number before call", "Call history", "Edit saved contact")) {
            compose.onNodeWithContentDescription("More for ${contact.name}").performTouchInput { click() }
            compose.onNodeWithText(label).performClick()
        }
        compose.runOnIdle {
            assertEquals(listOf("details:${contact.id}:${contact.number}", "call:${contact.number}",
                "edit-number:${contact.number}", "history:${contact.number}", "edit-contact:${contact.id}"), actions)
            assertEquals("shortcut", query.value)
        }
    }

    @Test
    fun replacingSearchResultDuringDrag_cancelsOldActionAndNewRowRemainsUsable() {
        val first = ContactEntry(900000051L, "First result", "+15551230051", null)
        // The same contact's alternate number also needs a fresh gesture scope.
        val replacement = first.copy(number = "+15551230052")
        val selected = mutableStateOf(first)
        val details = mutableListOf<String>()
        val calls = mutableListOf<String>()
        val messages = mutableListOf<String>()
        compose.setContent {
            SCallerTheme("emerald") {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val contact = selected.value
                    Box(Modifier.width(360.dp)) {
                        // Intentionally reuse this composition slot without an outer key, as a
                        // result replacement must cancel an already armed gesture at the row boundary.
                        ContactSearchRow(contact, onDetails = { details += contact.number }, onCall = { calls += contact.number },
                            onMessage = { messages += contact.number }, swipeEnabled = true,
                            onEditNumber = {}, onEditContact = {})
                    }
                }
            }
        }
        row(first).performTouchInput {
            down(Offset(width * .15f, centerY))
            moveTo(Offset(width * .75f, centerY), delayMillis = 300)
        }
        compose.runOnIdle {
            assertTrue(calls.isEmpty())
            selected.value = replacement
        }
        row(first).assertDoesNotExist()
        row(replacement).assertIsDisplayed().performTouchInput { up() }
        compose.runOnIdle {
            assertTrue("Releasing a replaced result must not call either number", calls.isEmpty())
            assertTrue(messages.isEmpty())
            assertTrue("A replaced swipe must not become a tap on the new result", details.isEmpty())
        }
        swipeRight(replacement)
        swipeLeft(replacement)
        compose.runOnIdle {
            assertEquals(listOf(replacement.number), calls)
            assertEquals(listOf(replacement.number), messages)
        }
    }

    private fun showSearch(
        contacts: List<ContactEntry>,
        query: MutableState<String>,
        onDetails: (ContactEntry) -> Unit,
        swipeEnabled: Boolean = true,
        onCall: (ContactEntry) -> Unit,
        onMessage: (ContactEntry) -> Unit,
        onEditNumber: (ContactEntry) -> Unit = {},
        onEditContact: (ContactEntry) -> Unit = {},
        onHistory: ((ContactEntry) -> Unit)? = null,
    ) {
        compose.setContent {
            SCallerTheme("emerald") {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.onBackground) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        Column(Modifier.width(360.dp).testTag("contact-search-fixture")) {
                            ContactSearchHeader(query.value, { query.value = it }, {})
                            LazyColumn(Modifier.fillMaxWidth().weight(1f).imePadding().padding(horizontal = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(searchContactEntries(contacts, query.value), key = { "${it.id}:${it.number}" }) { contact ->
                                    ContactSearchRow(contact, onDetails = { onDetails(contact) }, onCall = { onCall(contact) },
                                        onMessage = { onMessage(contact) }, swipeEnabled = swipeEnabled,
                                        onEditNumber = { onEditNumber(contact) }, onEditContact = { onEditContact(contact) },
                                        onHistory = onHistory?.let { action -> { action(contact) } })
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun row(contact: ContactEntry) =
        compose.onNodeWithTag("contact-search:${contact.id}:${contact.number}")

    private fun swipeRight(contact: ContactEntry) = row(contact).performTouchInput {
        swipe(Offset(width * .15f, centerY), Offset(width * .75f, centerY), durationMillis = 400)
    }

    private fun swipeLeft(contact: ContactEntry) = row(contact).performTouchInput {
        swipe(Offset(width * .75f, centerY), Offset(width * .15f, centerY), durationMillis = 400)
    }

}
