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
    fun autoSocialActionsOpenDirectlyWithSimCountryWithoutCountryPopup() {
        val expected = mapOf(
            SocialApp.WHATSAPP to ("com.whatsapp" to "https://wa.me/918085808586"),
            SocialApp.TELEGRAM to ("org.telegram.messenger" to "tg://resolve?phone=918085808586"),
        )
        expected.forEach { (app, target) ->
            val context = CapturingContext()
            assertTrue(SocialActions.openAutoChat(context, app, "8085808586", "IN").isSuccess)
            assertEquals(1, context.launched.size)
            val intent = context.launched.single()
            assertEquals(target.first, intent.`package`)
            assertEquals(target.second, intent.data.toString())
            assertEquals(Intent.ACTION_VIEW, intent.action)
            assertNull(intent.extras)
            assertNull(intent.component)
            assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        }
    }

    @Test
    fun foreignNumberKeepsCountryAndDoesNotAccidentallyAdd91() {
        val context = CapturingContext()
        assertTrue(SocialActions.openAutoChat(context, SocialApp.WHATSAPP,
            "+44 7911 123456", "IN").isSuccess)
        assertEquals("https://wa.me/447911123456", context.launched.single().data.toString())
    }

    @Test
    fun missingClientFallsBackToOfficialVerifiedHttpsLink() {
        val context = object : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
            val launched = mutableListOf<Intent>()
            override fun startActivity(intent: Intent) {
                if (intent.`package` != null) throw android.content.ActivityNotFoundException()
                launched += Intent(intent)
            }
        }
        assertTrue(SocialActions.openAutoChat(context, SocialApp.TELEGRAM,
            "8085808586", "IN").isSuccess)
        val fallback = context.launched.single()
        assertEquals("https://t.me/+918085808586", fallback.data.toString())
        assertNull(fallback.`package`)
    }

    @Test
    fun unsafeOrUnclearCountryCannotLaunchExternalApp() {
        val context = CapturingContext()
        // Explicit malformed number can never launch, irrespective of SIM region.
        val fresh = CapturingContext()
        assertTrue(SocialActions.openAutoChat(fresh, SocialApp.WHATSAPP,
            "8085808586?text=hello", "IN").isFailure)
        assertTrue(fresh.launched.isEmpty())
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
