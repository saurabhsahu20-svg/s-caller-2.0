package com.scaller.premium.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.CancellationSignal
import android.provider.CallLog
import android.provider.ContactsContract
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

data class ContactEntry(
    val id: Long,
    val name: String,
    val number: String,
    val photoUri: String?,
    val lookupKey: String? = null,
    val lastUpdatedTimestamp: Long = 0,
    val canonicalNumber: String? = null,
    /** A phone-number Data row has its own ID, separate from the shared aggregate contact ID. */
    val phoneDataId: Long = -1,
    val rawContactId: Long = -1,
)

data class RecentCall(
    val id: Long,
    val name: String,
    val number: String,
    val type: Int,
    val timestamp: Long,
    val durationSeconds: Long,
    val numberPresentation: Int = TelecomManager.PRESENTATION_ALLOWED,
    val canonicalNumber: String? = null,
    /** Android CallLog phone-account ID; absent on some carriers/OEMs. */
    val phoneAccountId: String? = null,
)

internal data class CallerIdentity(val name: String, val photoUri: String?)

/** Read-only contacts and call-log queries stay on IO. */
object ContactStore {
    suspend fun contacts(context: Context, cancellationSignal: CancellationSignal? = null): List<ContactEntry> = withContext(Dispatchers.IO) {
        if (!context.hasPermission(Manifest.permission.READ_CONTACTS)) return@withContext emptyList()
        val phone = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.PHOTO_THUMBNAIL_URI,
            ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY,
            ContactsContract.CommonDataKinds.Phone.CONTACT_LAST_UPDATED_TIMESTAMP,
            ContactsContract.CommonDataKinds.Phone._ID,
            ContactsContract.CommonDataKinds.Phone.RAW_CONTACT_ID,
        )
        try {
            val rows = mutableListOf<ContactEntry>()
            val seen = hashSetOf<Pair<Long, String>>()
            val country = defaultHistoryCountry(context)
            val canonical = hashMapOf<String, String?>()
            context.contentResolver.query(
                phone, projection, null, null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} COLLATE LOCALIZED ASC",
                cancellationSignal,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    coroutineContext.ensureActive()
                    val id = cursor.getLong(0)
                    val number = cursor.getString(2).orEmpty()
                    if (number.isNotBlank() && seen.add(id to number.filterNot(Char::isWhitespace))) {
                        rows += ContactEntry(id, cursor.getString(1)?.takeIf(String::isNotBlank) ?: number,
                            number, cursor.getString(3), cursor.getString(4), cursor.getLong(5),
                            canonical.getOrPut(number) { canonicalHistoryNumber(number, country) },
                            phoneDataId = cursor.getLong(6), rawContactId = cursor.getLong(7))
                    }
                }
            }
            rows
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RuntimeException) {
            // A revoked permission or unavailable contacts provider must not break calling.
            emptyList()
        }
    }

    /**
     * Publish an early immutable snapshot while large/OEM call-log queries continue.
     * On first launch this prevents thousands of historical rows from blocking Recents.
     * Never cap the final result: complete history is still read when available.
     */
    suspend fun recentCalls(
        context: Context,
        cancellationSignal: CancellationSignal? = null,
        onFirstPage: suspend (List<RecentCall>) -> Unit = {},
    ): List<RecentCall> = withContext(Dispatchers.IO) {
        if (!context.hasPermission(Manifest.permission.READ_CALL_LOG)) return@withContext emptyList()
        val projection = arrayOf(
            CallLog.Calls._ID, CallLog.Calls.CACHED_NAME, CallLog.Calls.NUMBER,
            CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION,
            CallLog.Calls.NUMBER_PRESENTATION,
            CallLog.Calls.COUNTRY_ISO,
            CallLog.Calls.PHONE_ACCOUNT_ID,
        )
        val rows = mutableListOf<RecentCall>()
        val defaultCountry = defaultHistoryCountry(context)
        val canonical = hashMapOf<Pair<String, String?>, String?>()
        coroutineContext.ensureActive()
        // Read the history actually available from Android, without an arbitrary cap.
        // Provider failures propagate to the UI instead of pretending the history is empty.
        val cursor = try {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI, projection, null, null,
                "${CallLog.Calls.DATE} DESC, ${CallLog.Calls._ID} DESC",
                cancellationSignal,
            )
        } catch (_: IllegalArgumentException) {
            // Some vendor providers do not expose PHONE_ACCOUNT_ID. Keep every
            // call rather than failing the entire history query for SIM filters.
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI, projection.dropLast(1).toTypedArray(), null, null,
                "${CallLog.Calls.DATE} DESC, ${CallLog.Calls._ID} DESC",
                cancellationSignal,
            )
        } ?: throw IllegalStateException("Call history is temporarily unavailable. Please try again.")
        cursor.use {
            val accountColumn = cursor.getColumnIndex(CallLog.Calls.PHONE_ACCOUNT_ID)
            while (cursor.moveToNext()) {
                coroutineContext.ensureActive()
                val allowed = cursor.getInt(6) == TelecomManager.PRESENTATION_ALLOWED
                val number = if (allowed) cursor.getString(2).orEmpty() else ""
                val name = if (allowed) cursor.getString(1)?.takeIf(String::isNotBlank) ?: number.ifBlank { "Unknown caller" }
                    else "Private caller"
                val country = historyCountryIso(cursor.getString(7)) ?: defaultCountry
                val accountId = if (accountColumn >= 0 && !cursor.isNull(accountColumn))
                    cursor.getString(accountColumn)?.takeIf(String::isNotBlank) else null
                rows += RecentCall(cursor.getLong(0), name, number, cursor.getInt(3),
                    if (cursor.isNull(4)) 0 else cursor.getLong(4),
                    if (cursor.isNull(5)) -1 else cursor.getLong(5), cursor.getInt(6),
                    if (allowed) canonical.getOrPut(number to country) { canonicalHistoryNumber(number, country) } else null,
                    phoneAccountId = accountId)
                if (rows.size == 80) {
                    // An early, independent render without changing IDs/group semantics.
                    onFirstPage(rows.toList())
                }
            }
        }
        rows
    }

    internal suspend fun lookup(context: Context, number: String): CallerIdentity? = withContext(Dispatchers.IO) {
        if (number.isBlank() || !context.hasPermission(Manifest.permission.READ_CONTACTS)) return@withContext null
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        try {
            context.contentResolver.query(uri, arrayOf(
                ContactsContract.PhoneLookup.DISPLAY_NAME, ContactsContract.PhoneLookup.PHOTO_URI,
            ), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val name = cursor.getString(0)?.takeIf(String::isNotBlank) ?: return@use null
                    CallerIdentity(name, cursor.getString(1))
                } else null
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RuntimeException) {
            null
        }
    }
}

private fun Context.hasPermission(permission: String): Boolean =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

