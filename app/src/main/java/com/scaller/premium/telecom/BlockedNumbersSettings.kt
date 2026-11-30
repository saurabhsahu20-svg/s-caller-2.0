package com.scaller.premium.telecom

import android.content.Context
import android.os.Build
import android.provider.BlockedNumberContract
import android.telecom.TelecomManager

/**
 * Opens Android's own block list (calls and SMS) after the user taps Settings.
 * Never blocks a number automatically and never changes Android's global list.
 */
object BlockedNumbersSettings {
    fun open(context: Context): Result<Unit> = runCatching {
        check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            "Number blocking requires Android 7 or later."
        }
        check(BlockedNumberContract.canCurrentUserBlockNumbers(context)) {
            "Blocking is unavailable for this Android user. Try the device phone settings."
        }
        val telecom = context.getSystemService(TelecomManager::class.java)
            ?: error("Android Telecom is unavailable.")
        val intent = telecom.createManageBlockedNumbersIntent()
            ?: error("Your device has no blocked-numbers screen.")
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
