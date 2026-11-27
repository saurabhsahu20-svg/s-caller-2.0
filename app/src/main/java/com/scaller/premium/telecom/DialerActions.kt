package com.scaller.premium.telecom

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.PhoneNumberUtils
import androidx.core.content.ContextCompat

data class DialerAccount(val handle: PhoneAccountHandle, val label: String)

object DialerActions {
    /** Opens a composer for one recipient. Sending remains an action in the SMS app. */
    fun composeMessage(context: Context, number: String): Result<Unit> {
        val intent = try {
            messageIntent(number)
        } catch (invalid: IllegalArgumentException) {
            return Result.failure(invalid)
        }
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            // Launch directly: package visibility can hide valid handlers from
            // resolveActivity() on Android 11+, but does not prevent this launch.
            context.startActivity(intent)
            Result.success(Unit)
        } catch (missing: ActivityNotFoundException) {
            Result.failure(IllegalStateException("No text messaging app is available. Install or enable one, then try again.", missing))
        } catch (blocked: SecurityException) {
            Result.failure(IllegalStateException("Android blocked the messaging app. Check your device or work profile restrictions.", blocked))
        } catch (failure: RuntimeException) {
            Result.failure(IllegalStateException("Could not open a messaging app. Please try again.", failure))
        }
    }

    /** Internal so instrumentation can check the real Android Intent without sending a message. */
    internal fun messageIntent(number: String): Intent =
        Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", normalizeSmsRecipient(number), null))

    @SuppressLint("MissingPermission")
    fun placeCall(context: Context, number: String, accountHandle: PhoneAccountHandle? = null): Result<Unit> = runCatching {
        check(ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
            "Allow Phone permission before placing a call."
        }
        val dialString = PhoneNumberUtils.stripSeparators(number.trim())
        require(dialString.isNotBlank() && dialString.length <= 128) { "Enter a phone number." }
        require(dialString.all { it in '0'..'9' || it in "+*#,;N" }) { "The phone number contains unsupported characters." }
        val telecom = checkNotNull(context.getSystemService(TelecomManager::class.java)) { "Calling is unavailable on this device." }
        val extras = Bundle().apply {
            if (accountHandle != null) putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, accountHandle)
        }
        // Telecom decides the right SIM, supplementary service and emergency dialer.
        // Never intercept emergency numbers or call a ConnectionService directly.
        telecom.placeCall(Uri.fromParts(PhoneAccount.SCHEME_TEL, dialString, null), extras)
    }

    @SuppressLint("MissingPermission")
    fun availableAccounts(context: Context): List<DialerAccount> {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return emptyList()
        return try {
            val telecom = context.getSystemService(TelecomManager::class.java) ?: return emptyList()
            telecom.callCapablePhoneAccounts.mapNotNull { handle ->
                telecom.getPhoneAccount(handle)?.let { DialerAccount(handle, it.label?.toString().orEmpty().ifBlank { "SIM" }) }
            }
        } catch (_: SecurityException) {
            emptyList()
        }
    }
}
