package com.scaller.premium.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Joins two independently saved contacts without deleting numbers, raw contacts or call history. */
object ContactMerge {
    /**
     * Apply only after a separate, explicit user confirmation. We deliberately reject
     * multi-source contacts, cross-account pairs and stale lookup keys.
     * The Contacts provider, not this app, chooses final aggregate display details.
     */
    suspend fun mergeConfirmed(context: Context, first: ContactEntry, second: ContactEntry): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(first.id > 0 && second.id > 0 && first.id != second.id) {
                    "Choose two different saved contacts."
                }
                check(ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
                    PackageManager.PERMISSION_GRANTED &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CONTACTS) ==
                    PackageManager.PERMISSION_GRANTED) {
                    "Allow Contacts read and write access in Android settings, then confirm again."
                }
                val resolver = context.contentResolver
                fun rawContact(contact: ContactEntry): Triple<Long, String?, String?> {
                    val key = contact.lookupKey?.takeIf { it.isNotBlank() }
                        ?: error("This contact has no stable identity. Refresh Contacts.")
                    resolver.query(
                        ContactsContract.Contacts.CONTENT_URI,
                        arrayOf(ContactsContract.Contacts.LOOKUP_KEY),
                        "${ContactsContract.Contacts._ID}=?",
                        arrayOf(contact.id.toString()), null,
                    )?.use { cursor ->
                        check(cursor.moveToFirst() && cursor.getString(0) == key) {
                            "Contacts changed. Refresh and review them before merging."
                        }
                    } ?: error("Contact is no longer available.")
                    val rawIds = mutableListOf<Triple<Long, String?, String?>>()
                    resolver.query(
                        ContactsContract.RawContacts.CONTENT_URI,
                        arrayOf(
                            ContactsContract.RawContacts._ID,
                            ContactsContract.RawContacts.ACCOUNT_TYPE,
                            ContactsContract.RawContacts.ACCOUNT_NAME,
                            ContactsContract.RawContacts.DELETED,
                        ),
                        "${ContactsContract.RawContacts.CONTACT_ID}=?",
                        arrayOf(contact.id.toString()), null,
                    )?.use { cursor ->
                        while (cursor.moveToNext()) {
                            if (cursor.getInt(3) == 0) rawIds += Triple(cursor.getLong(0),
                                cursor.getString(1), cursor.getString(2))
                        }
                    } ?: error("Contact source is unavailable.")
                    check(rawIds.size == 1) {
                        "This contact contains multiple linked sources. Merge it in your Contacts app."
                    }
                    return rawIds.single()
                }
                val a = rawContact(first)
                val b = rawContact(second)
                check(a.first != b.first && a.second == b.second && a.third == b.third) {
                    "Only two contacts in the same account can be joined here. Use your Contacts app for cross-account merges."
                }
                val values = android.content.ContentValues().apply {
                    put(ContactsContract.AggregationExceptions.TYPE,
                        ContactsContract.AggregationExceptions.TYPE_KEEP_TOGETHER)
                    put(ContactsContract.AggregationExceptions.RAW_CONTACT_ID1, a.first)
                    put(ContactsContract.AggregationExceptions.RAW_CONTACT_ID2, b.first)
                }
                // No delete, overwrite, or name/number mutation. Provider may reject the request.
                val changed = resolver.update(ContactsContract.AggregationExceptions.CONTENT_URI, values, null, null)
                check(changed >= 0) { "Android Contacts could not join these entries." }
            }
        }
}
