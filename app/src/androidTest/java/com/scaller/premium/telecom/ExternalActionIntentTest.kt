package com.scaller.premium.telecom

import android.content.ContentUris
import android.content.ContextWrapper
import android.content.Intent
import android.provider.ContactsContract
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.scaller.premium.data.ContactActions
import com.scaller.premium.data.ContactEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Captures production entry-point intents; no external app, provider write or send occurs. */
@RunWith(AndroidJUnit4::class)
class ExternalActionIntentTest {
    private class CapturingContext : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
        val launched = mutableListOf<Intent>()
        override fun startActivity(intent: Intent) { launched += Intent(intent) }
    }

    @Test
    fun socialEntryPointsOpenTheSelectedServiceAndSingleRecipient_withoutMessageContent() {
        val addresses = mapOf(
            SocialApp.WHATSAPP to "https://wa.me/15551230001",
            SocialApp.TELEGRAM to "https://t.me/+15551230001",
        )
        addresses.forEach { (app, address) ->
            val context = CapturingContext()
            assertTrue(SocialActions.openChat(context, app, "+1 (555) 123-0001").isSuccess)
            assertEquals(1, context.launched.size)
            val intent = context.launched.single()
            assertEquals(Intent.ACTION_VIEW, intent.action)
            assertEquals(address, intent.data.toString())
            assertEquals("https", intent.data!!.scheme)
            assertNull(intent.data!!.query)
            assertNull(intent.data!!.fragment)
            assertNull(intent.extras)
            assertNull(intent.component)
            assertNull(intent.type)
            assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        }
    }

    @Test
    fun localNumberRequiresCountryCode_andDoesNotLaunchAGuessedSocialRecipient() {
        val context = CapturingContext()
        assertTrue(SocialActions.needsCountryCode("5551230001"))
        assertFalse(SocialActions.needsCountryCode("+15551230001"))
        SocialApp.entries.forEach { app ->
            assertTrue(SocialActions.openChat(context, app, "5551230001").isFailure)
        }
        assertTrue(context.launched.isEmpty())
    }

    @Test
    fun saveNumberOpensAnExplicitContactEditor_withoutOverwritingANameOrLaunchingACall() {
        val context = CapturingContext()
        assertTrue(ContactActions.saveNumber(context, "+१ (५५५) १२३-०००१").isSuccess)
        val intent = context.launched.single()
        assertEquals(Intent.ACTION_INSERT_OR_EDIT, intent.action)
        assertEquals(ContactsContract.Contacts.CONTENT_ITEM_TYPE, intent.type)
        assertEquals("+15551230001", intent.getStringExtra(ContactsContract.Intents.Insert.PHONE))
        assertNull(intent.getStringExtra(ContactsContract.Intents.Insert.NAME))
        assertNull(intent.data)
        assertNull(intent.component)
        assertEquals(setOf(ContactsContract.Intents.Insert.PHONE, "finishActivityOnSaveCompleted"), intent.extras!!.keySet())
        assertTrue(ContactActions.saveNumber(context, "123,456").isFailure)
        assertTrue(ContactActions.saveNumber(context, "tel:+15551230001").isFailure)
        assertEquals(1, context.launched.size)
    }

    @Test
    fun contactEditorTargetsTheSelectedLookupOrId_withoutWritingContactData() {
        val contact = ContactEntry(900000001L, "Synthetic contact", "+15551230001", null, "synthetic_lookup_key")
        val fixtures = listOf(
            contact to ContactsContract.Contacts.getLookupUri(contact.id, requireNotNull(contact.lookupKey)),
            contact.copy(lookupKey = null) to ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contact.id),
        )
        fixtures.forEach { (entry, expectedUri) ->
            val context = CapturingContext()
            assertTrue(ContactActions.editContact(context, entry).isSuccess)
            assertEquals(1, context.launched.size)
            val intent = context.launched.single()
            assertEquals(Intent.ACTION_EDIT, intent.action)
            assertEquals(expectedUri, intent.data)
            assertEquals(ContactsContract.Contacts.CONTENT_ITEM_TYPE, intent.type)
            assertEquals(setOf("finishActivityOnSaveCompleted"), intent.extras!!.keySet())
            assertTrue(intent.getBooleanExtra("finishActivityOnSaveCompleted", false))
            assertNull(intent.component)
            assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        }
    }
}
