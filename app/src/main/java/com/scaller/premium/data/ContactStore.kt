package com.scaller.premium.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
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
)

data class RecentCall(
    val id: Long,
    val name: String,
    val number: String,
    val type: Int,
    val timestamp: Long,
    val durationSeconds: Long,
    val numberPresentation: Int = TelecomManager.PRESENTATION_ALLOWED,
)

internal data class CallerIdentity(val name: String, val photoUri: String?)

/** Read-only contacts and call-log queries stay on IO. */
object ContactStore {
    suspend fun contacts(context: Context): List<ContactEntry> = withContext(Dispatchers.IO) {
        if (!context.hasPermission(Manifest.permission.READ_CONTACTS)) return@withContext emptyList()
        val phone = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.PHOTO_THUMBNAIL_URI,
            ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY,
            ContactsContract.CommonDataKinds.Phone.CONTACT_LAST_UPDATED_TIMESTAMP,
        )
        try {
            val rows = mutableListOf<ContactEntry>()
            val seen = hashSetOf<Pair<Long, String>>()
            context.contentResolver.query(
                phone, projection, null, null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} COLLATE LOCALIZED ASC",
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    coroutineContext.ensureActive()
                    val id = cursor.getLong(0)
                    val number = cursor.getString(2).orEmpty()
                    if (number.isNotBlank() && seen.add(id to number.filterNot(Char::isWhitespace))) {
                        rows += ContactEntry(id, cursor.getString(1)?.takeIf(String::isNotBlank) ?: number,
                            number, cursor.getString(3), cursor.getString(4), cursor.getLong(5))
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

    suspend fun recentCalls(context: Context): List<RecentCall> = withContext(Dispatchers.IO) {
        if (!context.hasPermission(Manifest.permission.READ_CALL_LOG)) return@withContext emptyList()
        val projection = arrayOf(
            CallLog.Calls._ID, CallLog.Calls.CACHED_NAME, CallLog.Calls.NUMBER,
            CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION,
            CallLog.Calls.NUMBER_PRESENTATION,
        )
        val rows = mutableListOf<RecentCall>()
        coroutineContext.ensureActive()
        // Read the history actually available from Android, without an arbitrary cap.
        // Provider failures propagate to the UI instead of pretending the history is empty.
        val cursor = context.contentResolver.query(
            CallLog.Calls.CONTENT_URI, projection, null, null,
            "${CallLog.Calls.DATE} DESC, ${CallLog.Calls._ID} DESC",
        ) ?: throw IllegalStateException("Call history is temporarily unavailable. Please try again.")
        cursor.use {
            while (cursor.moveToNext()) {
                coroutineContext.ensureActive()
                val allowed = cursor.getInt(6) == TelecomManager.PRESENTATION_ALLOWED
                val number = if (allowed) cursor.getString(2).orEmpty() else ""
                val name = if (allowed) cursor.getString(1)?.takeIf(String::isNotBlank) ?: number.ifBlank { "Unknown caller" }
                    else "Private caller"
                rows += RecentCall(cursor.getLong(0), name, number, cursor.getInt(3),
                    if (cursor.isNull(4)) 0 else cursor.getLong(4),
                    if (cursor.isNull(5)) -1 else cursor.getLong(5), cursor.getInt(6))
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

