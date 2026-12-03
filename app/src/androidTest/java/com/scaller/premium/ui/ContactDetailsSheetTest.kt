package com.scaller.premium.ui

import android.content.res.Configuration
import android.util.DisplayMetrics
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.scaller.premium.data.ContactEntry
import com.scaller.premium.testutil.captureDisplayPreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Synthetic data and counted callbacks: these UI cases never modify a saved contact. */
@RunWith(AndroidJUnit4::class)
class ContactDetailsSheetTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val selected = ContactEntry(900000061L, "Samira Sample", "+15551230061", null)
    private val otherNumber = selected.copy(number = "+15551230062")

    @Test
    fun selectedNumberStaysFirst_andExplicitActionsTargetOnlyThatContact() {
        val calls = mutableListOf<String>()
        val messages = mutableListOf<String>()
        val management = mutableListOf<String>()
        val unrelated = selected.copy(id = 900000062L, name = "Unrelated Sample", number = "+15551230063")
        compose.setContent {
            SCallerTheme("emerald") {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    ContactDetailsSheet(selected, listOf(otherNumber, unrelated, selected, selected.copy(number = "  ")),
                        onCall = { calls += it }, onMessage = { messages += it },
                        onEdit = { management += "edit" }, onDelete = { management += "request-delete" },
                        onDismiss = { management += "close" })
                }
            }
        }
        compose.onNodeWithText("2 saved numbers").assertIsDisplayed()
        compose.onNodeWithText(unrelated.number).assertDoesNotExist()
        val first = compose.onNodeWithTag("contact-details-number:${selected.number}").fetchSemanticsNode().boundsInRoot
        val second = compose.onNodeWithTag("contact-details-number:${otherNumber.number}").fetchSemanticsNode().boundsInRoot
        assertTrue("The selected number is shown first", first.top < second.top)
        captureDisplayPreview("feature-contact-details.png")
        compose.runOnIdle { assertTrue(calls.isEmpty()); assertTrue(messages.isEmpty()); assertTrue(management.isEmpty()) }

        compose.onNodeWithTag("contact-details-call:${selected.number}").performScrollTo().performClick()
        compose.onNodeWithTag("contact-details-message:${otherNumber.number}").performScrollTo().performClick()
        compose.onNodeWithTag("contact-details-edit").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(listOf(selected.number), calls)
            assertEquals(listOf(otherNumber.number), messages)
            assertEquals(listOf("edit"), management)
        }
        compose.onNodeWithTag("contact-details-delete").performScrollTo().performClick()
        compose.onNodeWithTag("contact-details-close").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(listOf("edit", "request-delete", "close"), management)
            assertEquals("Management actions do not place another call", listOf(selected.number), calls)
            assertEquals(listOf(otherNumber.number), messages)
        }
    }

    @Test
    fun removingOneNumberDoesNotTriggerWholeContactDeletionCallback() {
        val first = selected.copy(phoneDataId = 81001, rawContactId = 82001)
        val second = otherNumber.copy(phoneDataId = 81002, rawContactId = 82001)
        val removed = mutableListOf<Long>()
        var entireContactDeletes = 0
        compose.setContent {
            SCallerTheme("emerald") {
                ContactDetailsSheet(first, listOf(first, second), onCall = {}, onMessage = {},
                    onEdit = {}, onDelete = { entireContactDeletes++ },
                    onRemoveNumber = { removed += it.phoneDataId }, onDismiss = {})
            }
        }
        compose.onNodeWithText("2 saved numbers").assertIsDisplayed()
        compose.onNodeWithTag("contact-details-remove-number:81002")
            .performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(listOf(81002L), removed)
            assertEquals("Removing only one number must not invoke Delete entire contact", 0,
                entireContactDeletes)
        }
        compose.onNodeWithText("Delete entire contact (all 2 numbers)")
            .performScrollTo().assertIsDisplayed()
    }

    @Suppress("DEPRECATION") // Test-only configuration, restored before the fixture finishes.
    @Test
    fun largeTextAndManyNumbersStayScrollable_andBusyOrErrorStatesKeepActionsSafe() {
        val busy = mutableStateOf(true)
        val error = mutableStateOf<String?>(null)
        val callbacks = mutableListOf<String>()
        val contact = selected.copy(name = "A long saved contact name that remains readable with larger text")
        val numbers = (1..12).map { contact.copy(number = "+1555123${(60 + it).toString().padStart(4, '0')}") }
        val resources = compose.activity.resources
        val originalConfiguration = Configuration(resources.configuration)
        val originalMetrics = DisplayMetrics().apply { setTo(resources.displayMetrics) }
        val showSheet = mutableStateOf(true)
        try {
            // A ModalBottomSheet owns an Android dialog window. Configure that window's
            // host resources instead of overriding only the parent composition's density.
            compose.runOnUiThread {
                resources.updateConfiguration(Configuration(originalConfiguration).apply { fontScale = 1.6f }, originalMetrics)
            }
            compose.setContent {
                SCallerTheme("emerald") {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        if (showSheet.value) ContactDetailsSheet(contact, numbers,
                            onCall = { callbacks += "call:$it" }, onMessage = { callbacks += "message:$it" },
                            onEdit = { callbacks += "edit" }, onDelete = { callbacks += "request-delete" },
                            onDismiss = { callbacks += "close" }, busy = busy.value, errorMessage = error.value)
                    }
                }
            }
            val renderedScale = compose.onNodeWithTag("contact-details-number:${selected.number}")
                .fetchSemanticsNode().layoutInfo.density.fontScale
            assertEquals("The actual dialog content must render at the requested font scale", 1.6f, renderedScale, .001f)
            compose.onNodeWithTag("contact-details-close").assertIsDisplayed().assertIsNotEnabled()
            compose.onNodeWithTag("contact-details-call:${selected.number}").performScrollTo().assertIsNotEnabled()
            compose.onNodeWithTag("contact-details-message:${selected.number}").performScrollTo().assertIsNotEnabled()
            val messageLayouts = mutableListOf<TextLayoutResult>()
            val messageLabel = compose.onNodeWithTag("contact-details-message-label:${selected.number}", useUnmergedTree = true)
            messageLabel.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action -> assertTrue(action(messageLayouts)) }
            assertEquals("Read the actual displayed Message label", 1, messageLayouts.size)
            val messageLayout = messageLayouts.single()
            val labelNode = messageLabel.fetchSemanticsNode()
            val callBounds = compose.onNodeWithTag("contact-details-call:${selected.number}").fetchSemanticsNode().boundsInRoot
            val messageBounds = compose.onNodeWithTag("contact-details-message:${selected.number}").fetchSemanticsNode().boundsInRoot
            val layoutDiagnostics = "didOverflowWidth=${messageLayout.didOverflowWidth}, " +
                "didOverflowHeight=${messageLayout.didOverflowHeight}, size=${messageLayout.size}, " +
                "paragraph=${messageLayout.multiParagraph.width}x${messageLayout.multiParagraph.height}, " +
                "didExceedMaxLines=${messageLayout.multiParagraph.didExceedMaxLines}, " +
                "constraints=${messageLayout.layoutInput.constraints}, lineCount=${messageLayout.lineCount}, " +
                "lineRight=${messageLayout.getLineRight(0)}, lineBottom=${messageLayout.getLineBottom(0)}, " +
                "labelFontScale=${labelNode.layoutInfo.density.fontScale}, " +
                "layoutFontScale=${messageLayout.layoutInput.density.fontScale}, " +
                "labelBounds=${labelNode.boundsInRoot}, callBounds=$callBounds, messageBounds=$messageBounds"
            // Preserve the enlarged action layout even if a measurement assertion fails.
            captureDisplayPreview("feature-contact-details-large-text.png")
            assertEquals("The actual Message label must use the enlarged font; $layoutDiagnostics",
                1.6f, labelNode.layoutInfo.density.fontScale, .001f)
            assertEquals("The enlarged Message label stays on one line; $layoutDiagnostics", 1, messageLayout.lineCount)
            assertTrue("The enlarged Message label fits without clipping; $layoutDiagnostics", !messageLayout.hasVisualOverflow)
            compose.onNodeWithTag("contact-details-edit").performScrollTo().assertIsDisplayed().assertIsNotEnabled()
            compose.onNodeWithTag("contact-details-delete").performScrollTo().assertIsDisplayed().assertIsNotEnabled()
            compose.runOnIdle {
                assertTrue(callbacks.isEmpty())
                busy.value = false
                error.value = "Contacts access was removed. Allow access and try again."
            }
            compose.onNodeWithTag("contact-details-error").performScrollTo().assertIsDisplayed()
            compose.onNodeWithTag("contact-details-delete").performScrollTo().assertIsEnabled()
            captureDisplayPreview("feature-contact-details-large-text.png")
            compose.onNodeWithTag("contact-details-edit").performScrollTo().assertIsEnabled().performClick()
            compose.onNodeWithTag("contact-details-close").assertIsDisplayed().assertIsEnabled()
            compose.runOnIdle { assertEquals(listOf("edit"), callbacks) }
        } finally {
            try {
                compose.runOnUiThread { showSheet.value = false }
                compose.waitForIdle()
            } finally {
                compose.runOnUiThread { resources.updateConfiguration(originalConfiguration, originalMetrics) }
            }
        }
    }

    @Test
    fun deletionPreviewNeedsExplicitConfirmation_andBusyPreventsRepeatedActions() {
        val busy = mutableStateOf(false)
        var confirmations = 0
        var cancellations = 0
        compose.setContent {
            SCallerTheme("emerald") {
                ContactDeleteConfirmationDialog(selected.name, listOf(selected.number, otherNumber.number),
                    rawContactCount = 2, hasSyncedAccount = true, busy = busy.value,
                    onConfirm = { confirmations++; busy.value = true }, onCancel = { cancellations++ })
            }
        }
        compose.onNodeWithText("Delete contact?").assertIsDisplayed()
        compose.onNodeWithText(selected.number).assertIsDisplayed()
        compose.onNodeWithText(otherNumber.number).assertIsDisplayed()
        compose.onNodeWithText("All 2 linked contact entries are included.").assertIsDisplayed()
        compose.onNodeWithText("This deletion may also sync to your accounts and other devices.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Your call history will stay.").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, confirmations); assertEquals(0, cancellations) }
        captureDisplayPreview("feature-contact-delete-confirmation.png")
        compose.onNodeWithTag("contact-delete-cancel").performClick()
        compose.runOnIdle { assertEquals(0, confirmations); assertEquals(1, cancellations) }
        compose.onNodeWithTag("contact-delete-confirm").performClick()
        compose.onNodeWithTag("contact-delete-confirm").assertIsNotEnabled()
        compose.onNodeWithTag("contact-delete-cancel").assertIsNotEnabled()
        compose.onNodeWithText("Deleting contact…").performScrollTo().assertIsDisplayed()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.onNodeWithTag("contact-delete-confirmation").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, confirmations); assertEquals(1, cancellations) }
    }
}
