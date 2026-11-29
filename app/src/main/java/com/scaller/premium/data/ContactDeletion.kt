package com.scaller.premium.data

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.Context
import android.content.OperationApplicationException
import android.content.pm.PackageManager
import android.os.RemoteException
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** A read-only snapshot shown to the user before one saved contact can be deleted. */
class ContactDeleteRequest internal constructor(
    internal val identity: ContactDeleteIdentity,
    internal val rawContacts: List<ContactDeleteRaw>,
    val name: String,
    val numbers: List<String>,
) {
    val contactId: Long get() = identity.id
    val rawContactCount: Int get() = rawContacts.size
    val hasSyncedAccount: Boolean get() = rawContacts.any { !it.accountType.isNullOrBlank() }
}

enum class ContactDeleteStatus { DELETED, CHANGED, PERMISSION_REQUIRED, READ_ONLY, FAILED, OUTCOME_UNKNOWN }

data class ContactDeleteResult(val status: ContactDeleteStatus, val message: String)

internal data class ContactDeleteIdentity(
    val id: Long,
    val lookupKey: String,
    val updated: Long,
    val providerName: String?,
)

internal data class ContactDeleteRaw(
    val id: Long,
    val version: Long,
    val readOnly: Boolean,
    val accountName: String?,
    val accountType: String?,
)

/**
 * Deletes a single confirmed aggregate contact, including its saved numbers/linked sources.
 * No URI supplied by a caller, lookup fallback, number selection or bulk deletion is accepted.
 * A non-yielding provider batch makes identity/version assertions and the one deletion atomic.
 */
object ContactDeletion {
    private const val MAX_LINKED_SOURCES = 64
    private const val CHANGED = "This contact changed or is no longer available. Refresh Contacts and review it again."

    /** This prepares confirmation only; it never writes to Contacts or asks for write access. */
    suspend fun prepare(context: Context, entry: ContactEntry): Result<ContactDeleteRequest> =
        withContext(Dispatchers.IO) {
            try {
                coroutineContext.ensureActive()
                require(hasPermission(context, Manifest.permission.READ_CONTACTS)) {
                    "Allow Contacts access before reviewing this saved contact."
                }
                require(entry.id > 0 && !entry.lookupKey.isNullOrBlank() &&
                    entry.lastUpdatedTimestamp > 0 && entry.number.isNotBlank()) { CHANGED }
                val identity = readIdentity(context, entry.id) ?: error(CHANGED)
                require(identity.lookupKey == entry.lookupKey && identity.updated == entry.lastUpdatedTimestamp &&
                    identity.providerName?.takeIf(String::isNotBlank).orEmpty().ifBlank { entry.number } == entry.name) { CHANGED }
                coroutineContext.ensureActive()
                val sources = readRawContacts(context, entry.id)
                require(sources.isNotEmpty() && sources.size <= MAX_LINKED_SOURCES) {
                    "This contact's linked sources could not be safely confirmed. Manage it in your Contacts app."
                }
                require(sources.none { it.readOnly }) {
                    "This contact includes a read-only account. Manage or delete it in your Contacts app or linked account."
                }
                val numbers = readNumbers(context, entry.id)
                require(entry.number in numbers) { CHANGED }
                coroutineContext.ensureActive()
                // Do not display confirmation assembled across an intervening contact change.
                require(readIdentity(context, entry.id) == identity) { CHANGED }
                Result.success(ContactDeleteRequest(identity, sources.toList(), entry.name, numbers.toList()))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: SecurityException) {
                Result.failure(IllegalStateException("Contacts access was denied. Review permissions or use your Contacts app."))
            } catch (error: IllegalArgumentException) {
                Result.failure(error)
            } catch (error: IllegalStateException) {
                Result.failure(error)
            } catch (_: RuntimeException) {
                Result.failure(IllegalStateException("The saved contact could not be read. Refresh Contacts and try again."))
            }
        }

    /** Call only after the user confirms the exact snapshot; permission approval is not consent. */
    suspend fun deleteConfirmed(context: Context, request: ContactDeleteRequest): ContactDeleteResult =
        withContext(Dispatchers.IO) {
            coroutineContext.ensureActive()
            if (!hasPermission(context, Manifest.permission.READ_CONTACTS) ||
                !hasPermission(context, Manifest.permission.WRITE_CONTACTS)) {
                return@withContext ContactDeleteResult(ContactDeleteStatus.PERMISSION_REQUIRED,
                    "Allow contact changes, then review and confirm the contact again.")
            }
            val identity = request.identity
            val sources = request.rawContacts
            if (identity.id <= 0 || identity.lookupKey.isBlank() || identity.updated <= 0 ||
                sources.isEmpty() || sources.size > MAX_LINKED_SOURCES ||
                sources.any { it.id <= 0 || it.version < 0 } || sources.map { it.id }.distinct().size != sources.size) {
                return@withContext ContactDeleteResult(ContactDeleteStatus.CHANGED, CHANGED)
            }
            if (sources.any { it.readOnly }) {
                return@withContext ContactDeleteResult(ContactDeleteStatus.READ_ONLY,
                    "This contact is read-only. Manage it in your Contacts app or linked account.")
            }
            val operations = arrayListOf(
                ContentProviderOperation.newAssertQuery(ContactsContract.Contacts.CONTENT_URI)
                    .withSelection("${ContactsContract.Contacts._ID} = ?", arrayOf(identity.id.toString()))
                    .withValue(ContactsContract.Contacts.LOOKUP_KEY, identity.lookupKey)
                    .withValue(ContactsContract.Contacts.CONTACT_LAST_UPDATED_TIMESTAMP, identity.updated)
                    .withValue(ContactsContract.Contacts.DISPLAY_NAME, identity.providerName)
                    .withExpectedCount(1).build(),
                ContentProviderOperation.newAssertQuery(ContactsContract.RawContacts.CONTENT_URI)
                    .withSelection("${ContactsContract.RawContacts.CONTACT_ID} = ? AND ${ContactsContract.RawContacts.DELETED} = 0",
                        arrayOf(identity.id.toString()))
                    .withExpectedCount(sources.size).build(),
            )
            sources.forEach { source ->
                operations += ContentProviderOperation.newAssertQuery(ContactsContract.RawContacts.CONTENT_URI)
                    .withSelection("${ContactsContract.RawContacts._ID} = ? AND ${ContactsContract.RawContacts.CONTACT_ID} = ? AND ${ContactsContract.RawContacts.DELETED} = 0 AND ${ContactsContract.RawContacts.RAW_CONTACT_IS_READ_ONLY} = 0",
                        arrayOf(source.id.toString(), identity.id.toString()))
                    .withValue(ContactsContract.RawContacts.VERSION, source.version)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, source.accountName)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, source.accountType)
                    .withExpectedCount(1).build()
            }
            operations += ContentProviderOperation.newDelete(
                ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, identity.id),
            ).withExpectedCount(1).build()
            // Every operation intentionally keeps yieldAllowed=false. A sync/merge cannot
            // slip between these assertions and expand the user's confirmed deletion.
            try {
                coroutineContext.ensureActive()
                val results = context.contentResolver.applyBatch(ContactsContract.AUTHORITY, operations)
                if (results.size == operations.size && results.last().count == 1) {
                    ContactDeleteResult(ContactDeleteStatus.DELETED, "Saved contact deleted.")
                } else {
                    ContactDeleteResult(ContactDeleteStatus.OUTCOME_UNKNOWN,
                        "Deletion could not be confirmed. Refresh Contacts before trying again.")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: OperationApplicationException) {
                // Contacts applies the no-yield batch in one transaction: failed assertions
                // roll it back, including if one linked raw contact was edited or merged.
                ContactDeleteResult(ContactDeleteStatus.CHANGED, CHANGED)
            } catch (_: SecurityException) {
                ContactDeleteResult(ContactDeleteStatus.PERMISSION_REQUIRED,
                    "Contacts changes were denied. Refresh and review permissions, or use your Contacts app.")
            } catch (_: IllegalArgumentException) {
                ContactDeleteResult(ContactDeleteStatus.FAILED,
                    "This Contacts provider does not support this change. Manage the contact in your Contacts app.")
            } catch (_: RemoteException) {
                ContactDeleteResult(ContactDeleteStatus.OUTCOME_UNKNOWN,
                    "The Contacts service was interrupted. Refresh Contacts to check whether deletion completed.")
            } catch (_: RuntimeException) {
                ContactDeleteResult(ContactDeleteStatus.OUTCOME_UNKNOWN,
                    "Deletion could not be confirmed. Refresh Contacts before trying again.")
            }
        }

    private fun readIdentity(context: Context, id: Long): ContactDeleteIdentity? {
        val columns = arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.LOOKUP_KEY,
            ContactsContract.Contacts.CONTACT_LAST_UPDATED_TIMESTAMP, ContactsContract.Contacts.DISPLAY_NAME)
        return checkNotNull(context.contentResolver.query(
            ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, id), columns, null, null, null,
        )) { "The Contacts provider is unavailable. Try again later." }.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val value = ContactDeleteIdentity(cursor.getLong(0), cursor.getString(1).orEmpty(),
                cursor.getLong(2), cursor.getString(3))
            check(!cursor.moveToNext() && value.id == id) { CHANGED }
            value
        }
    }

    private fun readRawContacts(context: Context, id: Long): List<ContactDeleteRaw> {
        val columns = arrayOf(ContactsContract.RawContacts._ID, ContactsContract.RawContacts.VERSION,
            ContactsContract.RawContacts.ACCOUNT_NAME, ContactsContract.RawContacts.ACCOUNT_TYPE)
        val sources = checkNotNull(context.contentResolver.query(ContactsContract.RawContacts.CONTENT_URI, columns,
            "${ContactsContract.RawContacts.CONTACT_ID} = ? AND ${ContactsContract.RawContacts.DELETED} = 0",
            arrayOf(id.toString()), "${ContactsContract.RawContacts._ID} ASC")) {
            "The contact's linked sources could not be read. Try again later."
        }.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    check(size < MAX_LINKED_SOURCES) { "Manage this contact's many linked sources in your Contacts app." }
                    // Unknown writability is deliberately not treated as writable.
                    add(ContactDeleteRaw(cursor.getLong(0), cursor.getLong(1), true,
                        cursor.getString(2), cursor.getString(3)))
                }
            }
        }
        // AOSP exposes this documented flag in the raw-contact view for selection,
        // but omits it from the public projection map (including on Android 8).
        // Select IDs known to be writable instead of projecting an unsupported column.
        val writableIds: Set<Long> = try {
            checkNotNull(context.contentResolver.query(ContactsContract.RawContacts.CONTENT_URI,
                arrayOf(ContactsContract.RawContacts._ID),
                "${ContactsContract.RawContacts.CONTACT_ID} = ? AND ${ContactsContract.RawContacts.DELETED} = 0 AND ${ContactsContract.RawContacts.RAW_CONTACT_IS_READ_ONLY} = 0",
                arrayOf(id.toString()), null)) {
                "The Contacts provider could not confirm writable sources. Manage this contact in your Contacts app."
            }.use { cursor -> buildSet<Long> { while (cursor.moveToNext()) add(cursor.getLong(0)) } }
        } catch (_: IllegalArgumentException) {
            throw IllegalStateException("This Contacts provider cannot confirm writable sources. Manage this contact in your Contacts app.")
        }
        return sources.map { it.copy(readOnly = it.id !in writableIds) }
    }

    private fun readNumbers(context: Context, id: Long): List<String> {
        return checkNotNull(context.contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.NUMBER),
            "${Phone.CONTACT_ID} = ?", arrayOf(id.toString()), null)) {
            "The contact's saved numbers could not be read. Try again later."
        }.use { cursor ->
            buildSet { while (cursor.moveToNext()) cursor.getString(0)?.takeIf(String::isNotBlank)?.let(::add) }
                .sorted()
        }
    }

    private fun hasPermission(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
