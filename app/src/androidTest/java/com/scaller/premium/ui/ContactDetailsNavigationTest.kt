package com.scaller.premium.ui

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.os.ParcelFileDescriptor
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.scaller.premium.MainActivity
import com.scaller.premium.data.ContactEntry
import com.scaller.premium.data.ContactStore
import com.scaller.premium.telecom.CallController
import com.scaller.premium.testutil.PreferenceSnapshot
import com.scaller.premium.testutil.captureDisplayPreview
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Actual Activity navigation and guarded deletion, scoped to new local emulator contacts. */
@RunWith(AndroidJUnit4::class)
class ContactDetailsNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val tabRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    @Test
    fun searchedContactTap_opensAllNumbers_cancelPreserves_andConfirmedDeleteRefreshesOnlyThatContact() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.uiAutomation.executeShellCommand(command),
        ).bufferedReader().use { it.readText().trim() }

        assertEquals("com.scaller.premium.preview", context.packageName)
        assertEquals("Refusing provider writes outside an emulator", "1", shell("getprop ro.kernel.qemu"))
        assertEquals("The disposable owner user is required", "0", shell("am get-current-user"))
        for (permission in listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)) {
            assertEquals("The instrumentation host must grant $permission", PackageManager.PERMISSION_GRANTED,
                ContextCompat.checkSelfPermission(context, permission))
        }
        assertTrue("Test must begin without a call", CallController.state.value.calls.isEmpty())

        val observerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val observedCall = AtomicBoolean(false)
        compose.runOnIdle {
            observerScope.launch {
                CallController.state.collect { if (it.calls.isNotEmpty()) observedCall.set(true) }
            }
        }
        try {
            PreferenceSnapshot(context).use {
                LocalContactFixture(context).use { fixture ->
                    val suffix = System.nanoTime().toString()
                    val target = fixture.insert("QATarget$suffix", listOf("+12025550189", "+12025550190"))
                    val other = fixture.insert("QAOther$suffix", listOf("+12025550191"))
                    val before = fixture.rows()
                    assertEquals(setOf(target.rawId, other.rawId), before.keys)

                    compose.activityRule.scenario.recreate()
                    compose.onNode(tabRole and hasText("Contacts")).performClick()
                    compose.onNodeWithText("Search name or number").performClick()
                    compose.onNodeWithTag("contact-search-query").performTextInput(target.entries.first().name)
                    val selected = target.entries.first()
                    val rowTag = "contact-search:${selected.id}:${selected.number}"
                    waitForTag(rowTag)
                    compose.onNodeWithTag(rowTag).assertIsDisplayed().performTouchInput {
                        click(Offset(width * .3f, centerY))
                    }
                    waitForTag("contact-details-sheet")
                    compose.onNodeWithText("2 saved numbers").assertIsDisplayed()
                    for (entry in target.entries) {
                        compose.onNodeWithTag("contact-details-number:${entry.number}")
                            .performScrollTo().assertIsDisplayed()
                    }
                    compose.onNodeWithTag("contact-details-edit").performScrollTo().assertIsDisplayed()
                    compose.onNodeWithTag("contact-details-delete").performScrollTo().assertIsDisplayed()
                    captureDisplayPreview("feature-contact-details-navigation.png")

                    compose.onNodeWithTag("contact-details-delete").performClick()
                    waitForTag("contact-delete-confirmation")
                    compose.onNodeWithText("Delete contact?").assertIsDisplayed()
                    assertEquals("Preparing confirmation must not change either contact", before, fixture.rows())
                    captureDisplayPreview("feature-contact-delete-navigation.png")
                    compose.onNodeWithTag("contact-delete-cancel").performClick()
                    waitForTagToDisappear("contact-delete-confirmation")
                    assertEquals("Cancel must preserve the target's two numbers and unrelated contact", before, fixture.rows())

                    waitForTag("contact-details-sheet")
                    compose.onNodeWithTag("contact-details-delete").performScrollTo().performClick()
                    waitForTag("contact-delete-confirmation")
                    assertEquals(before, fixture.rows())
                    compose.onNodeWithTag("contact-delete-confirm").performClick()
                    // The app commits deletion asynchronously. Poll one provider query;
                    // a multi-query metadata snapshot can straddle that commit.
                    compose.waitUntil(10_000) { !fixture.containsRawContact(target.rawId) }
                    waitForTagToDisappear("contact-delete-confirmation")
                    waitForTagToDisappear("contact-details-sheet")
                    assertEquals("Only the selected contact may be deleted", before.filterKeys { it != target.rawId }, fixture.rows())
                    for (entry in target.entries) {
                        waitForTagToDisappear("contact-search:${entry.id}:${entry.number}")
                    }
                    compose.waitUntil(10_000) {
                        compose.onAllNodesWithText("No matching contacts or calls").fetchSemanticsNodes().size == 1
                    }
                    compose.onNodeWithText("No matching contacts or calls").assertIsDisplayed()
                    assertFalse("Opening details or deleting must never place a call", observedCall.get())
                    assertTrue(CallController.state.value.calls.isEmpty())
                }
            }
        } finally {
            observerScope.cancel()
        }
    }

    private fun waitForTag(tag: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().size == 1 }
        compose.waitForIdle()
    }

    private fun waitForTagToDisappear(tag: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty() }
        compose.waitForIdle()
    }

    private data class SeededContact(val rawId: Long, val entries: List<ContactEntry>)
    private data class SavedRow(val contactId: Long, val name: String, val numbers: List<String>)

    private class LocalContactFixture(private val context: Context) : Closeable {
        private val resolver = context.contentResolver
        private val rawIds = mutableListOf<Long>()

        fun insert(name: String, numbers: List<String>): SeededContact {
            val operations = arrayListOf(
                ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                    .withValue(ContactsContract.RawContacts.AGGREGATION_MODE, ContactsContract.RawContacts.AGGREGATION_MODE_DISABLED)
                    .build(),
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, name)
                    .build(),
            )
            numbers.forEach { number ->
                operations += ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, number)
                    .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE)
                    .build()
            }
            val results = resolver.applyBatch(ContactsContract.AUTHORITY, operations)
            val rawId = ContentUris.parseId(checkNotNull(results.first().uri))
            rawIds += rawId // Record ownership before any assertion/query can fail.
            val row = checkNotNull(rows()[rawId]) { "Inserted local contact must be queryable" }
            val entries = runBlocking { ContactStore.contacts(context) }.filter { it.id == row.contactId }
            assertEquals(numbers.toSet(), entries.map { it.number }.toSet())
            assertTrue("The real provider must supply lookup identity", entries.all { !it.lookupKey.isNullOrBlank() })
            assertTrue("The real provider must supply update timestamps", entries.all { it.lastUpdatedTimestamp > 0 })
            return SeededContact(rawId, entries)
        }

        fun containsRawContact(rawId: Long): Boolean {
            check(rawId in rawIds) { "Only an owned fixture ID may be queried" }
            return checkNotNull(resolver.query(
                ContactsContract.RawContacts.CONTENT_URI,
                arrayOf(ContactsContract.RawContacts._ID),
                "${ContactsContract.RawContacts._ID} = ? AND ${ContactsContract.RawContacts.DELETED} = 0",
                arrayOf(rawId.toString()), null,
            )).use { it.moveToFirst() }
        }

        fun rows(): Map<Long, SavedRow> = buildMap {
            for (rawId in rawIds) {
                val contactId = checkNotNull(resolver.query(
                    ContactsContract.RawContacts.CONTENT_URI,
                    arrayOf(ContactsContract.RawContacts.CONTACT_ID),
                    "${ContactsContract.RawContacts._ID} = ? AND ${ContactsContract.RawContacts.DELETED} = 0",
                    arrayOf(rawId.toString()), null,
                )).use { if (it.moveToFirst()) it.getLong(0) else null } ?: continue
                val name = checkNotNull(resolver.query(
                    ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contactId),
                    arrayOf(ContactsContract.Contacts.DISPLAY_NAME), null, null, null,
                )).use { check(it.moveToFirst()); it.getString(0) }
                val numbers = checkNotNull(resolver.query(
                    ContactsContract.Data.CONTENT_URI,
                    arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                    "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
                    arrayOf(rawId.toString(), ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE), null,
                )).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }.sorted() }
                put(rawId, SavedRow(contactId, name, numbers))
            }
        }

        override fun close() {
            var failure: Exception? = null
            for (rawId in rawIds) {
                try {
                    resolver.delete(ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, rawId), null, null)
                } catch (error: Exception) {
                    if (failure == null) failure = error else failure.addSuppressed(error)
                }
            }
            failure?.let { throw it }
            assertTrue("All owned synthetic contacts must be removed", rows().isEmpty())
        }
    }
}
