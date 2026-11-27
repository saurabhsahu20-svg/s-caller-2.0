package com.scaller.premium.telecom

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Private component; only our explicit immutable PendingIntents reach call controls. */
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(CallNotifications.EXTRA_CALL_ID) ?: return
        when (intent.action) {
            CallNotifications.ACTION_DECLINE -> CallController.reject(id)
            CallNotifications.ACTION_HANG_UP -> CallController.disconnect(id)
        }
    }
}
