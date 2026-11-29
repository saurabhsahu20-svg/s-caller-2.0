package com.scaller.premium.data

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import androidx.core.content.ContextCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.Closeable
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Real Contacts operations, scoped to this test's own local raw-contact IDs on an emulator. */
@RunWith(AndroidJUnit4::class)
class ContactDeletionProviderTest {
    @Test
    fun preparationDoesNotWrite_andConfirmedContactDeletesAllItsNumbersOnly() = runBlocking {
        val context = disposableContext()
        SyntheticContacts(context).use { fixture ->
            val target = fixture.insert("Target", listOf("+15551230141", "+15551230142"))
            val other = fixture.insert("Unrelated", listOf("+15551230143"))
            val before = fixture.rows()
            val entry = fixture.entry(target)
            val request = ContactDeletion.prepare(context, entry).getOrThrow()
            assertEquals(entry.id, request.contactId)
            assertEquals(entry.name, request.name)
            assertEquals(listOf("+15551230141", "+15551230142"), request.numbers)
            assertEquals(1, request.rawContactCount)
            assertFalse(request.hasSyncedAccount)
            assertEquals("Preparation must not delete or edit any contact", before, fixture.rows())

            assertEquals(ContactDeleteStatus.DELETED, ContactDeletion.deleteConfirmed(context, request).status)
            assertEquals("Only the chosen saved contact is removed", before.filterKeys { it == other }, fixture.rows())
            assertEquals("A consumed snapshot cannot delete a second contact", ContactDeleteStatus.CHANGED,
                ContactDeletion.deleteConfirmed(context, request).status)
            assertEquals(before.filterKeys { it == other }, fixture.rows())
        }
    }

    @Test
    fun numberAddedAfterConfirmationMakesSnapshotStale_andPreservesBothContacts() = runBlocking {
        val context = disposableContext()
        SyntheticContacts(context).use { fixture ->
            val target = fixture.insert("Edited", listOf("+15551230144"))
            fixture.insert("Unrelated", listOf("+15551230145"))
            val request = ContactDeletion.prepare(context, fixture.entry(target)).getOrThrow()
            fixture.addNumber(target, "+15551230146")
            val afterEdit = fixture.rows()

            assertEquals(ContactDeleteStatus.CHANGED, ContactDeletion.deleteConfirmed(context, request).status)
            assertEquals("A newly added number must not silently expand the confirmed deletion", afterEdit, fixture.rows())
            assertEquals(listOf("+15551230144"), request.numbers)
            val refreshed = ContactDeletion.prepare(context, fixture.entry(target)).getOrThrow()
            assertEquals(listOf("+15551230144", "+15551230146"), refreshed.numbers)
            assertEquals("Refreshing confirmation is still read-only", afterEdit, fixture.rows())
        }
    }

    @Test
    fun missingOrMismatchedSavedIdentityCannotPrepareDeletion() = runBlocking {
        val context = disposableContext()
        SyntheticContacts(context).use { fixture ->
            val target = fixture.insert("Identity", listOf("+15551230147"))
            val other = fixture.insert("Unrelated", listOf("+15551230148"))
            val entry = fixture.entry(target)
            val foreign = fixture.entry(other)
            val before = fixture.rows()
            for (invalid in listOf(
                entry.copy(lookupKey = null), entry.copy(id = 0), entry.copy(lastUpdatedTimestamp = 0),
                entry.copy(id = foreign.id), entry.copy(number = foreign.number),
                entry.copy(lastUpdatedTimestamp = entry.lastUpdatedTimestamp + 1),
            )) {
                assertTrue("A stale or incomplete identity must require a fresh review", ContactDeletion.prepare(context, invalid).isFailure)
            }
            assertEquals(before, fixture.rows())
        }
    }

    @Test
    fun deniedWriteAccessCannotCommitPreparedDeletion() = runBlocking {
        val context = disposableContext()
        SyntheticContacts(context).use { fixture ->
            val target = fixture.insert("Permission", listOf("+15551230149"))
            val request = ContactDeletion.prepare(context, fixture.entry(target)).getOrThrow()
            val before = fixture.rows()
            // Exercise the app's permission gate without revoking permissions from the
            // instrumentation process or killing the remaining native test suite.
            val deniedContext = object : ContextWrapper(context) {
                override fun checkPermission(permission: String, pid: Int, uid: Int): Int =
                    if (permission == Manifest.permission.WRITE_CONTACTS) PackageManager.PERMISSION_DENIED
                    else super.checkPermission(permission, pid, uid)
            }
            assertEquals(ContactDeleteStatus.PERMISSION_REQUIRED,
                ContactDeletion.deleteConfirmed(deniedContext, request).status)
            assertEquals(before, fixture.rows())
        }
    }

    @Test
    fun linkedRawContactsDeleteAsOneAggregate_andUnrelatedContactSurvives() = runBlocking {
        val context = disposableContext()
        SyntheticContacts(context).use { fixture ->
            val first = fixture.insert("Linked first", listOf("+15551230150"))
            val second = fixture.insert("Linked second", listOf("+15551230151"))
            val other = fixture.insert("Unrelated", listOf("+15551230152"))
            fixture.link(first, second)
            val before = fixture.rows()
            assertEquals("Fixture must really contain two raw records under one contact",
                fixture.contactId(first), fixture.contactId(second))
            val request = ContactDeletion.prepare(context, fixture.entry(first)).getOrThrow()
            assertEquals(2, request.rawContactCount)
            assertEquals(listOf("+15551230150", "+15551230151"), request.numbers)

            val result = ContactDeletion.deleteConfirmed(context, request)
            assertEquals("The provider returns one aggregate deletion, not two raw deletions: $result",
                ContactDeleteStatus.DELETED, result.status)
            assertEquals(before.filterKeys { it == other }, fixture.rows())
        }
    }

    @Test
    fun readOnlySourceIsRejectedDuringPreparation_andBlocksAnEarlierWritableSnapshot() = runBlocking {
        val context = disposableContext()
        SyntheticContacts(context).use { fixture ->
            val target = fixture.insert("Read only", listOf("+15551230153"))
            fixture.insert("Unrelated", listOf("+15551230154"))
            val oldRequest = ContactDeletion.prepare(context, fixture.entry(target)).getOrThrow()
            fixture.markReadOnly(target)
            val before = fixture.rows()
            val preparation = ContactDeletion.prepare(context, fixture.entry(target))
            assertTrue("A documented read-only source cannot be treated as writable", preparation.isFailure)
            assertTrue(preparation.exceptionOrNull()?.message.orEmpty().contains("read-only"))
            assertEquals(ContactDeleteStatus.CHANGED, ContactDeletion.deleteConfirmed(context, oldRequest).status)
            assertEquals("A new read-only restriction must preserve every contact", before, fixture.rows())
        }
    }

    private fun disposableContext(): Context {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.uiAutomation.executeShellCommand(command),
        ).bufferedReader().use { it.readText().trim() }
        assertEquals("com.scaller.premium.preview", context.packageName)
        assertEquals("Refusing Contacts writes outside an emulator", "1", shell("getprop ro.kernel.qemu"))
        assertEquals("Only the disposable owner user is supported", "0", shell("am get-current-user"))
        for (permission in listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)) {
            assertEquals("Host must grant $permission before native tests", PackageManager.PERMISSION_GRANTED,
                ContextCompat.checkSelfPermission(context, permission))
        }
        return context
    }

    private data class FixtureRow(val contactId: Long, val name: String?, val numbers: List<String>)

    private class SyntheticContacts(context: Context) : Closeable {
        private val resolver = context.contentResolver
        private val ids = mutableListOf<Long>()
        private val prefix = "S Caller delete fixture ${UUID.randomUUID()}"

        fun insert(label: String, numbers: List<String>): Long {
            val raw = checkNotNull(resolver.insert(ContactsContract.RawContacts.CONTENT_URI, ContentValues().apply {
                putNull(ContactsContract.RawContacts.ACCOUNT_NAME)
                putNull(ContactsContract.RawContacts.ACCOUNT_TYPE)
                put(ContactsContract.RawContacts.AGGREGATION_MODE, ContactsContract.RawContacts.AGGREGATION_MODE_DISABLED)
            }))
            val id = ContentUris.parseId(raw)
            ids += id // Track before further writes so failed setup can still clean this exact row.
            checkNotNull(resolver.insert(ContactsContract.Data.CONTENT_URI, ContentValues().apply {
                put(ContactsContract.Data.RAW_CONTACT_ID, id)
                put(ContactsContract.Data.MIMETYPE, StructuredName.CONTENT_ITEM_TYPE)
                put(StructuredName.DISPLAY_NAME, "$prefix $label")
            }))
            numbers.forEach { addNumber(id, it) }
            return id
        }

        fun addNumber(rawId: Long, number: String) {
            check(rawId in ids)
            checkNotNull(resolver.insert(ContactsContract.Data.CONTENT_URI, ContentValues().apply {
                put(ContactsContract.Data.RAW_CONTACT_ID, rawId)
                put(ContactsContract.Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE)
                put(Phone.NUMBER, number)
                put(Phone.TYPE, Phone.TYPE_MOBILE)
            }))
        }

        fun contactId(rawId: Long): Long {
            check(rawId in ids)
            return checkNotNull(resolver.query(ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, rawId),
                arrayOf(ContactsContract.RawContacts.CONTACT_ID), null, null, null)).use { cursor ->
                check(cursor.moveToFirst())
                cursor.getLong(0)
            }
        }

        fun entry(rawId: Long): ContactEntry {
            val id = contactId(rawId)
            val columns = arrayOf(ContactsContract.Contacts.DISPLAY_NAME, ContactsContract.Contacts.LOOKUP_KEY,
                ContactsContract.Contacts.CONTACT_LAST_UPDATED_TIMESTAMP)
            return checkNotNull(resolver.query(ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, id),
                columns, null, null, null)).use { cursor ->
                check(cursor.moveToFirst())
                ContactEntry(id, cursor.getString(0), phoneNumbers(rawId).first(), null,
                    lookupKey = cursor.getString(1), lastUpdatedTimestamp = cursor.getLong(2))
            }
        }

        fun link(first: Long, second: Long) {
            check(first in ids && second in ids && first != second)
            val operations = arrayListOf<ContentProviderOperation>()
            for (raw in listOf(first, second)) operations += ContentProviderOperation.newUpdate(
                ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, raw),
            ).withValue(ContactsContract.RawContacts.AGGREGATION_MODE, ContactsContract.RawContacts.AGGREGATION_MODE_DEFAULT)
                .withExpectedCount(1).build()
            operations += ContentProviderOperation.newUpdate(ContactsContract.AggregationExceptions.CONTENT_URI)
                .withValue(ContactsContract.AggregationExceptions.TYPE, ContactsContract.AggregationExceptions.TYPE_KEEP_TOGETHER)
                .withValue(ContactsContract.AggregationExceptions.RAW_CONTACT_ID1, first)
                .withValue(ContactsContract.AggregationExceptions.RAW_CONTACT_ID2, second).build()
            resolver.applyBatch(ContactsContract.AUTHORITY, operations)
            val deadline = SystemClock.elapsedRealtime() + 2_000
            while (contactId(first) != contactId(second) && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(20)
            check(contactId(first) == contactId(second)) { "Synthetic raw contacts did not aggregate" }
        }

        fun markReadOnly(rawId: Long) {
            check(rawId in ids)
            assertEquals("Only the owned fixture is marked read-only", 1, resolver.update(
                ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, rawId),
                ContentValues().apply { put(ContactsContract.RawContacts.RAW_CONTACT_IS_READ_ONLY, 1) }, null, null))
            checkNotNull(resolver.query(ContactsContract.RawContacts.CONTENT_URI,
                arrayOf(ContactsContract.RawContacts._ID),
                "${ContactsContract.RawContacts._ID} = ? AND ${ContactsContract.RawContacts.RAW_CONTACT_IS_READ_ONLY} = 1",
                arrayOf(rawId.toString()), null)).use { cursor ->
                assertEquals("The real provider must store the read-only flag", 1, cursor.count)
            }
        }

        private fun phoneNumbers(rawId: Long): List<String> =
            checkNotNull(resolver.query(Phone.CONTENT_URI, arrayOf(Phone.NUMBER),
                "${Phone.RAW_CONTACT_ID} = ?", arrayOf(rawId.toString()), null)).use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }.sorted()
            }

        fun rows(): Map<Long, FixtureRow> = buildMap {
            for (id in ids) checkNotNull(resolver.query(
                ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, id),
                arrayOf(ContactsContract.RawContacts.CONTACT_ID, ContactsContract.RawContacts.DISPLAY_NAME_PRIMARY,
                    ContactsContract.RawContacts.DELETED), null, null, null,
            )).use { cursor ->
                if (cursor.moveToFirst() && cursor.getInt(2) == 0) {
                    put(id, FixtureRow(cursor.getLong(0), cursor.getString(1), phoneNumbers(id)))
                }
            }
        }

        override fun close() {
            var failure: Throwable? = null
            for (id in ids) try {
                resolver.delete(ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, id), null, null)
            } catch (error: Exception) {
                if (failure == null) failure = error else failure.addSuppressed(error)
            }
            failure?.let { throw it }
            assertTrue("All owned synthetic raw contacts must be cleaned", rows().isEmpty())
        }
    }
}
