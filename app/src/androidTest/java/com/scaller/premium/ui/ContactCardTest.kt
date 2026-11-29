package com.scaller.premium.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.scaller.premium.data.ContactEntry
import com.scaller.premium.testutil.capturePreview
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ContactCardTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun childButtonsRouteOnlyTheirOwnActions_withoutBubblingIntoCall() {
        val counts = listOf("details", "call", "message", "photo", "favorite", "whatsapp", "telegram")
            .associateWith { AtomicInteger() }
        val contact = ContactEntry(900000001L, "Synthetic contact", "+15551230001", null)
        compose.setContent {
            SCallerTheme(appearance = "emerald") {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Box(Modifier.width(360.dp).background(MaterialTheme.colorScheme.background).testTag("contact-fixture")) {
                        ContactCard(
                            contact = contact, favorite = false, numberCount = 1, swipeEnabled = true,
                            onDetails = { counts.getValue("details").incrementAndGet() },
                            onCall = { counts.getValue("call").incrementAndGet() },
                            onMessage = { counts.getValue("message").incrementAndGet() },
                            onEditPhoto = { counts.getValue("photo").incrementAndGet() },
                            onFavorite = { counts.getValue("favorite").incrementAndGet() },
                            onWhatsApp = { counts.getValue("whatsapp").incrementAndGet() },
                            onTelegram = { counts.getValue("telegram").incrementAndGet() },
                        )
                    }
                }
            }
        }
        capturePreview(compose.onNodeWithTag("contact-fixture"), "feature-contact-card.png")
        val buttons = linkedMapOf(
            "photo" to "Edit photo for ${contact.name} in Contacts",
            "favorite" to "Add ${contact.name} to Favorites",
            "whatsapp" to "WhatsApp ${contact.name}",
            "telegram" to "Telegram ${contact.name}",
            "message" to "Message ${contact.name}",
            "call" to "Call ${contact.name}",
        )
        val expected = counts.keys.associateWith { 0 }.toMutableMap()
        buttons.forEach { (action, description) ->
            compose.onNodeWithContentDescription(description).performTouchInput { click() }
            expected[action] = expected.getValue(action) + 1
            compose.runOnIdle {
                counts.forEach { (name, count) -> assertEquals("After $action: only its own callback may run ($name)", expected.getValue(name), count.get()) }
            }
        }
        // Tap the name's actual bounds, outside the photo/favorite/shortcut child buttons.
        compose.onNodeWithText(contact.name, useUnmergedTree = true).performTouchInput { click() }
        expected["details"] = 1
        compose.runOnIdle {
            counts.forEach { (name, count) ->
                assertEquals("The contact name opens details once without invoking a call ($name)", expected.getValue(name), count.get())
            }
        }
    }
}
