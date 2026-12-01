package com.scaller.premium.data

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.os.ParcelFileDescriptor
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.Closeable
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tests actual ContactsProvider writes on an Android emulator only. Never touches
 * the user's real address book. Every contact created here is separately tracked
 * and cleaned by its own RAW_CONTACT_ID.
 */
@RunWith(AndroidJUnit4::class)
class ContactNumberDeletionProviderTest {
    @Test fun twoNumbersSameContactRemovingOneKeepsPersonOtherNumberAndUnrelatedContact() = runBlocking {
        val context = emulatorWithContactsPermission()
        DisposableContacts(context).use { fixture ->
            val target = fixture.insert("Abhijeet Test", listOf("+15551230991", "+15551230992"))
            val unrelated = fixture.insert("Unrelated Test", listOf("+15551230993"))
            val before = fixture.numbers(target)
            assertEquals(2, before.size)
            val rows = ContactStore.contacts(context).filter { it.id == fixture.contactId(target) }
            assertEquals(2, rows.size)
            assertTrue(rows.all { it.rawContactId == target && it.phoneDataId > 0 })
            assertEquals(1, distinctPeopleCards(rows).size)
            val chosen = rows.single { it.number == "+15551230991" }
            val otherNumber = rows.single { it.number == "+15551230992" }

            val request = ContactNumberDeletion.prepare(context, chosen).getOrThrow()
            assertEquals(listOf(otherNumber.number), request.remainingNumbers)
            assertEquals(before, fixture.numbers(target)) // Confirmation preview never writes.
            assertEquals(ContactNumberDeleteStatus.DELETED,
                ContactNumberDeletion.deleteConfirmed(context, request).status)
            assertEquals(listOf(otherNumber.number), fixture.numbers(target))
            assertEquals(listOf("+15551230993"), fixture.numbers(unrelated))
            assertTrue(fixture.rawExists(target))
            assertTrue(fixture.rawExists(unrelated))
            assertEquals(1, distinctPeopleCards(ContactStore.contacts(context)
                .filter { it.id == fixture.contactId(target) }).size)
            assertEquals(ContactNumberDeleteStatus.CHANGED,
                ContactNumberDeletion.deleteConfirmed(context, request).status)
            assertEquals(listOf(otherNumber.number), fixture.numbers(target))
        }
    }

    @Test fun lastNumberAndForgedPhoneDataIdAreAlwaysRejected() = runBlocking {
        val context = emulatorWithContactsPermission()
        DisposableContacts(context).use { fixture ->
            val single = fixture.insert("Only Number Test", listOf("+15551230994"))
            val other = fixture.insert("Someone Else Test", listOf("+15551230995"))
            val a = ContactStore.contacts(context).single { it.id == fixture.contactId(single) }
            val b = ContactStore.contacts(context).single { it.id == fixture.contactId(other) }
            assertTrue(ContactNumberDeletion.prepare(context, a).isFailure)
            assertTrue(ContactNumberDeletion.prepare(context, a.copy(phoneDataId = b.phoneDataId)).isFailure)
            assertEquals(listOf("+15551230994"), fixture.numbers(single))
            assertEquals(listOf("+15551230995"), fixture.numbers(other))
        }
    }

    @Test fun staleConfirmationAfterSecondNumberEditedPreservesAllNumbers() = runBlocking {
        val context = emulatorWithContactsPermission()
        DisposableContacts(context).use { fixture ->
            val id = fixture.insert("Changed Number Test", listOf("+15551230996", "+15551230997"))
            val chosen = ContactStore.contacts(context).first { it.id == fixture.contactId(id) }
            val request = ContactNumberDeletion.prepare(context, chosen).getOrThrow()
            fixture.addNumber(id, "+15551230998")
            val after = fixture.numbers(id)
            val result = ContactNumberDeletion.deleteConfirmed(context, request)
            assertEquals(ContactNumberDeleteStatus.CHANGED, result.status)
            assertEquals(after, fixture.numbers(id))
            assertTrue(fixture.rawExists(id))
        }
    }

    private fun emulatorWithContactsPermission(): Context {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        fun shell(command: String) = ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.uiAutomation.executeShellCommand(command)).bufferedReader().use { it.readText().trim() }
        assertEquals("com.scaller.premium.preview", context.packageName)
        assertEquals("Refusing to edit contacts outside an emulator", "1", shell("getprop ro.kernel.qemu"))
        assertEquals("Only the disposable owner user is allowed", "0", shell("am get-current-user"))
        for (permission in listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)) {
            assertEquals("Emulator must grant $permission", PackageManager.PERMISSION_GRANTED,
                ContextCompat.checkSelfPermission(context, permission))
        }
        return context
    }

    private class DisposableContacts(private val context: Context) : Closeable {
        private val resolver = context.contentResolver
        private val ownedRawIds = mutableListOf<Long>()

        fun insert(name: String, numbers: List<String>): Long {
            val ops = arrayListOf(
                ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                    .withValue(ContactsContract.RawContacts.AGGREGATION_MODE,
                        ContactsContract.RawContacts.AGGREGATION_MODE_DISABLED).build(),
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                    .withValue(ContactsContract.Data.MIMETYPE,
                        ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, name).build(),
            )
            for (number in numbers) {
                ops += ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                    .withValue(ContactsContract.Data.MIMETYPE,
                        ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, number)
                    .withValue(ContactsContract.CommonDataKinds.Phone.TYPE,
                        ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE).build()
            }
            val result = resolver.applyBatch(ContactsContract.AUTHORITY, ops)
            val raw = ContentUris.parseId(checkNotNull(result.first().uri))
            ownedRawIds += raw
            return raw
        }

        fun contactId(raw: Long): Long {
            check(raw in ownedRawIds)
            return checkNotNull(resolver.query(
                ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, raw),
                arrayOf(ContactsContract.RawContacts.CONTACT_ID), null, null, null)).use {
                assertTrue(it.moveToFirst())
                it.getLong(0)
            }
        }

        fun rawExists(raw: Long): Boolean {
            check(raw in ownedRawIds)
            return checkNotNull(resolver.query(
                ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, raw),
                arrayOf(ContactsContract.RawContacts._ID, ContactsContract.RawContacts.DELETED),
                null, null, null)).use { it.moveToFirst() && it.getInt(1) == 0 }
        }

        fun addNumber(raw: Long, number: String) {
            check(raw in ownedRawIds)
            val values = android.content.ContentValues().apply {
                put(ContactsContract.Data.RAW_CONTACT_ID, raw)
                put(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                put(ContactsContract.CommonDataKinds.Phone.NUMBER, number)
                put(ContactsContract.CommonDataKinds.Phone.TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE)
            }
            checkNotNull(resolver.insert(ContactsContract.Data.CONTENT_URI, values))
        }

        fun numbers(raw: Long): List<String> {
            check(raw in ownedRawIds)
            return checkNotNull(resolver.query(
                ContactsContract.Data.CONTENT_URI,
                arrayOf(ContactsContract.Data.DATA1),
                "${ContactsContract.Data.RAW_CONTACT_ID}=? AND ${ContactsContract.Data.MIMETYPE}=?",
                arrayOf(raw.toString(), ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE), null,
            )).use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }.sorted()
            }
        }

        override fun close() {
            for (raw in ownedRawIds) {
                resolver.delete(ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, raw),
                    null, null)
            }
            for (raw in ownedRawIds) assertFalse("Fixture raw contact must be cleaned", rawExists(raw))
        }
    }
}
