package com.scaller.premium.data

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.Context
import android.content.OperationApplicationException
import android.content.pm.PackageManager
import android.os.RemoteException
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * A frozen, read-only deletion preview for ONE Phone Data row.
 * This is deliberately different from ContactDeletion, which removes an entire contact.
 */
class ContactNumberDeleteRequest internal constructor(
    internal val identity: PhoneContactIdentity,
    internal val rawVersion: Long,
    internal val dataId: Long,
    internal val rawContactId: Long,
    val contactName: String,
    val number: String,
    val remainingNumbers: List<String>,
    val syncedAccount: Boolean,
) {
    val contactId: Long get() = identity.contactId
}

internal data class PhoneContactIdentity(val contactId: Long, val lookupKey: String, val updated: Long, val name: String?)
enum class ContactNumberDeleteStatus { DELETED, CHANGED, PERMISSION_REQUIRED, FAILED, OUTCOME_UNKNOWN }
data class ContactNumberDeleteResult(val status: ContactNumberDeleteStatus, val message: String)

/**
 * Scope every write to one exact ContactsContract.Data._ID and Phone MIME type.
 * Identity/raw-version assertions and the delete form a single no-yield Contacts
 * batch transaction, so editing another number cannot silently widen its scope.
 * The last phone number is never deleted here: edit it in Android Contacts instead.
 */
object ContactNumberDeletion {
    private const val CHANGED = "This number or contact changed. Refresh Contacts and review it again."
    private val phoneMime = ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE
    private val contactUri = ContactsContract.Contacts.CONTENT_URI
    private val rawUri = ContactsContract.RawContacts.CONTENT_URI
    private val dataUri = ContactsContract.Data.CONTENT_URI

    suspend fun prepare(context: Context, entry: ContactEntry): Result<ContactNumberDeleteRequest> =
        withContext(Dispatchers.IO) {
            try {
                coroutineContext.ensureActive()
                check(permitted(context, Manifest.permission.READ_CONTACTS)) {
                    "Allow Contacts access to review the selected number."
                }
                require(entry.id > 0 && entry.rawContactId > 0 && entry.phoneDataId > 0 &&
                    !entry.lookupKey.isNullOrBlank() && entry.lastUpdatedTimestamp > 0 &&
                    entry.number.isNotBlank()) { "This phone-number row is unavailable. Refresh Contacts or use the Contacts editor." }
                val identity = contactIdentity(context, entry.id) ?: error(CHANGED)
                require(identity.contactId == entry.id && identity.lookupKey == entry.lookupKey &&
                    identity.updated == entry.lastUpdatedTimestamp &&
                    identity.name.orEmpty().ifBlank { entry.number } == entry.name) { CHANGED }

                val versionAndAccount = context.contentResolver.query(
                    rawUri, arrayOf(ContactsContract.RawContacts.VERSION, ContactsContract.RawContacts.ACCOUNT_TYPE),
                    "${ContactsContract.RawContacts._ID}=? AND ${ContactsContract.RawContacts.CONTACT_ID}=? AND " +
                        "${ContactsContract.RawContacts.DELETED}=0 AND ${ContactsContract.RawContacts.RAW_CONTACT_IS_READ_ONLY}=0",
                    arrayOf(entry.rawContactId.toString(), entry.id.toString()), null,
                )?.use { cursor ->
                    if (!cursor.moveToFirst()) null
                    else (cursor.getLong(0) to cursor.getString(1)).also { check(!cursor.moveToNext()) { CHANGED } }
                } ?: error("This number belongs to a read-only or changed source. Edit it in your Contacts app.")

                require(phoneRowMatches(context, entry)) { CHANGED }
                val allNumbers: List<String> = context.contentResolver.query(
                    dataUri, arrayOf(ContactsContract.Data._ID, ContactsContract.Data.DATA1),
                    "${ContactsContract.Data.CONTACT_ID}=? AND ${ContactsContract.Data.MIMETYPE}=?",
                    arrayOf(entry.id.toString(), phoneMime), null,
                )?.use { cursor ->
                    buildList<String> {
                        while (cursor.moveToNext()) {
                            val id = cursor.getLong(0)
                            val number = cursor.getString(1).orEmpty()
                            if (id != entry.phoneDataId && number.isNotBlank()) add(number)
                        }
                    }
                } ?: error(CHANGED)
                require(allNumbers.isNotEmpty()) {
                    "This is the contact's last saved number. Use Edit contact to change it without losing the person."
                }
                coroutineContext.ensureActive()
                require(contactIdentity(context, entry.id) == identity && phoneRowMatches(context, entry)) { CHANGED }
                Result.success(ContactNumberDeleteRequest(identity, versionAndAccount.first,
                    entry.phoneDataId, entry.rawContactId, entry.name, entry.number,
                    allNumbers.distinct(), !versionAndAccount.second.isNullOrBlank()))
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: SecurityException) {
                Result.failure(IllegalStateException("Contact access denied. Review your Android permissions."))
            } catch (error: IllegalArgumentException) {
                Result.failure(error)
            } catch (error: IllegalStateException) {
                Result.failure(error)
            } catch (_: RuntimeException) {
                Result.failure(IllegalStateException("Could not safely verify this number. Edit it in Contacts instead."))
            }
        }

    suspend fun deleteConfirmed(context: Context, request: ContactNumberDeleteRequest): ContactNumberDeleteResult =
        withContext(Dispatchers.IO) {
            coroutineContext.ensureActive()
            if (!permitted(context, Manifest.permission.READ_CONTACTS) ||
                !permitted(context, Manifest.permission.WRITE_CONTACTS)) {
                return@withContext ContactNumberDeleteResult(ContactNumberDeleteStatus.PERMISSION_REQUIRED,
                    "Allow contact changes, then review and confirm this number again.")
            }
            val identity = request.identity
            if (identity.contactId <= 0 || request.dataId <= 0 || request.rawContactId <= 0 ||
                identity.lookupKey.isBlank() || identity.updated <= 0 || request.number.isBlank() ||
                request.remainingNumbers.isEmpty() || request.rawVersion < 0) {
                return@withContext ContactNumberDeleteResult(ContactNumberDeleteStatus.CHANGED, CHANGED)
            }
            val phoneSelection =
                "${ContactsContract.Data._ID}=? AND ${ContactsContract.Data.CONTACT_ID}=? AND " +
                "${ContactsContract.Data.RAW_CONTACT_ID}=? AND ${ContactsContract.Data.MIMETYPE}=? AND " +
                "${ContactsContract.Data.DATA1}=?"
            val args = arrayOf(request.dataId.toString(), identity.contactId.toString(),
                request.rawContactId.toString(), phoneMime, request.number)
            val operations = arrayListOf(
                ContentProviderOperation.newAssertQuery(contactUri)
                    .withSelection("${ContactsContract.Contacts._ID}=?", arrayOf(identity.contactId.toString()))
                    .withValue(ContactsContract.Contacts.LOOKUP_KEY, identity.lookupKey)
                    .withValue(ContactsContract.Contacts.CONTACT_LAST_UPDATED_TIMESTAMP, identity.updated)
                    .withValue(ContactsContract.Contacts.DISPLAY_NAME, identity.name)
                    .withExpectedCount(1).build(),
                ContentProviderOperation.newAssertQuery(rawUri)
                    .withSelection("${ContactsContract.RawContacts._ID}=? AND ${ContactsContract.RawContacts.CONTACT_ID}=? AND " +
                        "${ContactsContract.RawContacts.DELETED}=0 AND ${ContactsContract.RawContacts.RAW_CONTACT_IS_READ_ONLY}=0",
                        arrayOf(request.rawContactId.toString(), identity.contactId.toString()))
                    .withValue(ContactsContract.RawContacts.VERSION, request.rawVersion)
                    .withExpectedCount(1).build(),
                ContentProviderOperation.newAssertQuery(dataUri)
                    .withSelection(phoneSelection, args)
                    .withExpectedCount(1).build(),
                ContentProviderOperation.newDelete(dataUri)
                    .withSelection(phoneSelection, args)
                    .withExpectedCount(1).build(),
            )
            try {
                coroutineContext.ensureActive()
                val results = context.contentResolver.applyBatch(ContactsContract.AUTHORITY, operations)
                if (results.size == operations.size && results.last().count == 1)
                    ContactNumberDeleteResult(ContactNumberDeleteStatus.DELETED, "Only the selected number was removed.")
                else ContactNumberDeleteResult(ContactNumberDeleteStatus.OUTCOME_UNKNOWN,
                    "Could not confirm the change. Refresh contacts before trying again.")
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: OperationApplicationException) {
                ContactNumberDeleteResult(ContactNumberDeleteStatus.CHANGED, CHANGED)
            } catch (_: SecurityException) {
                ContactNumberDeleteResult(ContactNumberDeleteStatus.PERMISSION_REQUIRED,
                    "Contact changes were denied. Review permissions.")
            } catch (_: IllegalArgumentException) {
                ContactNumberDeleteResult(ContactNumberDeleteStatus.FAILED,
                    "This phone's Contacts provider cannot safely remove that row. Use Edit contact.")
            } catch (_: RemoteException) {
                ContactNumberDeleteResult(ContactNumberDeleteStatus.OUTCOME_UNKNOWN,
                    "Contacts service was interrupted. Refresh the numbers before continuing.")
            } catch (_: RuntimeException) {
                ContactNumberDeleteResult(ContactNumberDeleteStatus.OUTCOME_UNKNOWN,
                    "Could not confirm removal. Refresh contacts before trying again.")
            }
        }

    private fun contactIdentity(context: Context, id: Long): PhoneContactIdentity? =
        context.contentResolver.query(ContentUris.withAppendedId(contactUri, id),
            arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.LOOKUP_KEY,
                ContactsContract.Contacts.CONTACT_LAST_UPDATED_TIMESTAMP, ContactsContract.Contacts.DISPLAY_NAME),
            null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) null
            else PhoneContactIdentity(cursor.getLong(0), cursor.getString(1).orEmpty(),
                cursor.getLong(2), cursor.getString(3)).also { check(!cursor.moveToNext()) { CHANGED } }
        }

    private fun phoneRowMatches(context: Context, entry: ContactEntry): Boolean =
        context.contentResolver.query(dataUri, arrayOf(ContactsContract.Data._ID),
            "${ContactsContract.Data._ID}=? AND ${ContactsContract.Data.CONTACT_ID}=? AND " +
                "${ContactsContract.Data.RAW_CONTACT_ID}=? AND ${ContactsContract.Data.MIMETYPE}=? AND ${ContactsContract.Data.DATA1}=?",
            arrayOf(entry.phoneDataId.toString(), entry.id.toString(),
                entry.rawContactId.toString(), phoneMime, entry.number), null,
        )?.use { it.moveToFirst() && !it.moveToNext() } == true

    private fun permitted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
