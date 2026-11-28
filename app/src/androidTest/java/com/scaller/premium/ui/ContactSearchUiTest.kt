package com.scaller.premium.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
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
                                            onCall = { calls += contact.number },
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
            assertEquals(0, savedContactEdits)
            assertEquals(0, closed)
            assertEquals("sami", query.value)
        }
    }
}
