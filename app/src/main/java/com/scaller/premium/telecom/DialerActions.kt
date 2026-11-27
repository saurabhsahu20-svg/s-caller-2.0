package com.scaller.premium.telecom

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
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
