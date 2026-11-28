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
import android.os.Build
import android.os.UserManager
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.telephony.PhoneNumberUtils
import androidx.core.content.ContextCompat
import com.scaller.premium.data.callingAccountKey

data class DialerAccount(
    val handle: PhoneAccountHandle,
    val label: String,
    /** Empty only when Android did not expose a stable user identity; do not persist it. */
    val key: String = "",
    val detail: String = "",
)

object DialerActions {
    /** Android owns emergency classification. Unavailable classification stays unknown. */
    @Suppress("DEPRECATION")
    fun platformEmergencyNumber(context: Context, number: String): Boolean? = try {
        val dialString = PhoneNumberUtils.extractNetworkPortion(PhoneNumberUtils.stripSeparators(number.trim()))
        if (Build.VERSION.SDK_INT >= 29) context.getSystemService(TelephonyManager::class.java)?.isEmergencyNumber(dialString)
        else PhoneNumberUtils.isLocalEmergencyNumber(context, dialString)
    } catch (_: RuntimeException) {
        // Public API documents unavailable telephony / unsupported-device errors.
        // A local hold guard must never decide that an unknown number is non-emergency.
        null
    }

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
        val dialString = normalizeOutgoingNumber(number)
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
                val account = telecom.getPhoneAccount(handle) ?: return@mapNotNull null
                if (!account.isEnabled || !account.supportsUriScheme(PhoneAccount.SCHEME_TEL) ||
                    !account.hasCapabilities(PhoneAccount.CAPABILITY_SIM_SUBSCRIPTION)) return@mapNotNull null
                val label = account.label?.toString().orEmpty().ifBlank { "Calling SIM" }
                val userSerial = runCatching {
                    context.getSystemService(UserManager::class.java)?.getSerialNumberForUser(handle.userHandle)
                }.getOrNull()?.takeIf { it >= 0 }
                val key = userSerial?.let { callingAccountKey(handle.componentName.flattenToString(), handle.id, it) }.orEmpty()
                val reportedDetail = account.shortDescription?.toString().orEmpty().takeUnless { it == label }.orEmpty()
                val slot = reportedSimSlot(context, handle)
                val detail = listOfNotNull(slot?.let { "SIM ${it + 1}" }, reportedDetail.takeIf(String::isNotBlank)).distinct().joinToString(" · ")
                DialerAccount(handle, label, key, detail)
            }
        } catch (_: SecurityException) {
            emptyList()
        } catch (_: RuntimeException) {
            emptyList()
        }
    }

    /** Show a slot only when the platform maps this exact account to an active subscription. */
    @SuppressLint("MissingPermission")
    private fun reportedSimSlot(context: Context, handle: PhoneAccountHandle): Int? {
        if (Build.VERSION.SDK_INT < 30) return null
        return runCatching {
            val telephony = context.getSystemService(TelephonyManager::class.java) ?: return@runCatching null
            val subscriptions = context.getSystemService(SubscriptionManager::class.java) ?: return@runCatching null
            val subscriptionId = telephony.getSubscriptionId(handle)
            if (subscriptionId == SubscriptionManager.INVALID_SUBSCRIPTION_ID) null
            else subscriptions.getActiveSubscriptionInfo(subscriptionId)?.simSlotIndex?.takeIf { it >= 0 }
        }.getOrNull()
    }
}
