package com.scaller.premium.telecom

import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService

/**
 * User-opt-in Android call screening role. This first version offers caller-ID
 * information in our InCallService, not blocking. Never wait for a network
 * lookup here: Android requires a response within five seconds.
 */
class SafeCallerScreeningService : CallScreeningService() {
    override fun onScreenCall(callDetails: Call.Details) {
        if (Build.VERSION.SDK_INT >= 29 &&
            callDetails.callDirection != Call.Details.DIRECTION_INCOMING) return

        // No auto-reject/auto-silence. Detection/UI live in the dialer, so even
        // suspected scam callers can still ring and be answered normally.
        val response = CallResponse.Builder()
            .setDisallowCall(false)
            .setRejectCall(false)
            .setSilenceCall(false)
            .setSkipCallLog(false)
            .setSkipNotification(false)
            .build()
        respondToCall(callDetails, response)
    }
}
