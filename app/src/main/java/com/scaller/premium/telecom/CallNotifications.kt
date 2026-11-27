package com.scaller.premium.telecom

import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import com.scaller.premium.CallActivity
import com.scaller.premium.MainActivity
import com.scaller.premium.R

/** Notifications are the incoming-call entry point, including when the process was cold. */
object CallNotifications {
    const val INCOMING_CHANNEL_ID = "incoming_calls_v1"
    const val ONGOING_CHANNEL_ID = "ongoing_calls_v1"
    const val MISSED_CHANNEL_ID = "missed_calls_v1"
    const val EXTRA_CALL_ID = "call_id"
    const val EXTRA_SHOW_DIALPAD = "show_dialpad"
    const val ACTION_ANSWER = "com.scaller.premium.action.ANSWER_CALL"
    const val ACTION_DECLINE = "com.scaller.premium.action.DECLINE_CALL"
    const val ACTION_HANG_UP = "com.scaller.premium.action.HANG_UP_CALL"
    private const val ACTION_VIEW = "com.scaller.premium.action.VIEW_CALL"
    private const val TAG_PREFIX = "s_call:"
    private const val CALL_ID = 1001
    private const val ONGOING_ID = 1003
    private const val MISSED_ID = 1002
    private const val LOG_TAG = "SCallerNotifications"

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannels(listOf(
            NotificationChannel(INCOMING_CHANNEL_ID, "Incoming calls", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Incoming call screen and Answer / Decline buttons"
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                // Telecom owns the actual ringtone (IN_CALL_SERVICE_RINGING is false).
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            },
            NotificationChannel(ONGOING_CHANNEL_ID, "Calls in progress", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Return to an ongoing call or hang up"
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            },
            NotificationChannel(MISSED_CHANNEL_ID, "Missed calls", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Calls you did not answer"
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            },
        ))
    }

    fun callIntent(context: Context, id: String? = null, showDialpad: Boolean = false): Intent =
        Intent(context, CallActivity::class.java).apply {
            action = ACTION_VIEW
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_CALL_ID, id)
            putExtra(EXTRA_SHOW_DIALPAD, showDialpad)
        }

    @SuppressLint("MissingPermission")
    internal fun show(context: Context, info: CallInfo): Boolean {
        if (info.state == CallStatus.DISCONNECTED) {
            cancel(context, info.id)
            return true
        }
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        val ringing = info.state == CallStatus.RINGING
        val channel = if (ringing) INCOMING_CHANNEL_ID else ONGOING_CHANNEL_ID
        // A call may be NEW before RINGING. Give its first ringing notification a
        // fresh identity so FLAG_ONLY_ALERT_ONCE on an earlier low-priority card
        // cannot suppress the first heads-up/full-screen incoming presentation.
        manager.cancel(TAG_PREFIX + info.id, if (ringing) ONGOING_ID else CALL_ID)
        val content = activityIntent(context, info.id, ACTION_VIEW)
        val stateLabel = if (info.requiresAccountSelection) "Choose a SIM to call" else when (info.state) {
            CallStatus.RINGING -> "Incoming call"
            CallStatus.DIALING, CallStatus.CONNECTING -> "Calling…"
            CallStatus.HOLDING -> "Call on hold"
            CallStatus.DISCONNECTING -> "Ending call…"
            else -> "Call in progress"
        }
        val public = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_call_notification)
            .setContentTitle(stateLabel)
            .setContentText("S Caller Premium")
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .build()
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_call_notification)
            .setContentTitle(info.displayName)
            .setContentText(listOfNotNull(stateLabel, info.accountLabel).joinToString(" · "))
            .setContentIntent(content)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(if (ringing) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setAutoCancel(false)
            .setColor(Color.rgb(69, 130, 255))
            .setAllowSystemGeneratedContextualActions(false)
        if (ringing) {
            val person = Person.Builder().setName(info.displayName.ifBlank { "Unknown caller" }).setImportant(true).build()
            // Both full-screen and Answer target the Activity directly: no notification trampoline.
            builder.setFullScreenIntent(content, true)
                .setStyle(NotificationCompat.CallStyle.forIncomingCall(
                    person, actionIntent(context, info.id, ACTION_DECLINE),
                    activityIntent(context, info.id, ACTION_ANSWER),
                ))
        } else {
            // A Telecom-bound InCallService is not a foreground service. Android 17
            // rejects ongoing CallStyle without FGS/job/FSI eligibility. An ordinary
            // CATEGORY_CALL notification keeps controls available without adding a
            // misleading full-screen intent or an unnecessary foreground service.
            builder.addAction(R.drawable.ic_call_notification, "End call",
                actionIntent(context, info.id, ACTION_HANG_UP))
            if (info.connectTimeMillis > 0) builder.setWhen(info.connectTimeMillis).setUsesChronometer(true)
        }
        return try {
            manager.notify(TAG_PREFIX + info.id, if (ringing) CALL_ID else ONGOING_ID, builder.build())
            manager.areNotificationsEnabled() && manager.getNotificationChannel(channel)?.let {
                it.importance != NotificationManager.IMPORTANCE_NONE
            } == true
        } catch (failure: RuntimeException) {
            // NotificationManager may throw SecurityException or reject a notification
            // with IllegalArgumentException. Either must leave Telecom and call UI alive.
            // Report failure to the controller; never claim a notification was displayed.
            logPostFailure("Call", failure)
            false
        }
    }

    internal fun cancel(context: Context, id: String) {
        context.getSystemService(NotificationManager::class.java)?.let {
            it.cancel(TAG_PREFIX + id, CALL_ID)
            it.cancel(TAG_PREFIX + id, ONGOING_ID)
        }
    }

    /** A new Telecom binding invalidates old process-local call IDs and their actions. */
    internal fun clearStaleCallNotifications(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.activeNotifications.filter { (it.id == CALL_ID || it.id == ONGOING_ID) && it.tag?.startsWith(TAG_PREFIX) == true }
            .forEach { manager.cancel(it.tag, it.id) }
    }

    @SuppressLint("MissingPermission")
    internal fun showMissed(context: Context, info: CallInfo) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val openHistory = Intent(context, MainActivity::class.java)
            .setAction("com.scaller.premium.action.RECENTS")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pending = PendingIntent.getActivity(context, info.id.hashCode(), openHistory,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val public = NotificationCompat.Builder(context, MISSED_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_call_notification).setContentTitle("Missed call")
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC).build()
        val builder = NotificationCompat.Builder(context, MISSED_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_call_notification)
            .setContentTitle("Missed call")
            .setContentText(info.displayName)
            .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setAutoCancel(true)
            .setContentIntent(pending)
        if (info.number.isNotBlank()) {
            val dial = Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_DIAL
                data = Uri.fromParts("tel", info.number, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            builder.addAction(R.drawable.ic_call_notification, "Call back",
                PendingIntent.getActivity(context, info.id.hashCode(), dial,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        }
        try { manager.notify("missed:${info.id}", MISSED_ID, builder.build()) }
        catch (failure: RuntimeException) { logPostFailure("Missed-call", failure) }
    }

    private fun logPostFailure(kind: String, failure: RuntimeException) {
        // Do not write the exception payload, call identifier or phone number to logs.
        Log.w(LOG_TAG, "$kind notification was not posted (${failure.javaClass.simpleName}).")
    }

    private fun activityIntent(context: Context, id: String, action: String): PendingIntent {
        val intent = callIntent(context, id).apply {
            this.action = action
            data = Uri.Builder().scheme("scaller").authority("call").appendPath(id).appendPath(action).build()
        }
        val options = when {
            Build.VERSION.SDK_INT >= 36 -> ActivityOptions.makeBasic().apply {
                setPendingIntentCreatorBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS)
            }.toBundle()
            Build.VERSION.SDK_INT >= 35 -> ActivityOptions.makeBasic().apply {
                @Suppress("DEPRECATION")
                setPendingIntentCreatorBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
            }.toBundle()
            else -> null
        }
        return PendingIntent.getActivity(context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE, options)
    }

    private fun actionIntent(context: Context, id: String, action: String): PendingIntent =
        PendingIntent.getBroadcast(context, 0, Intent(context, CallActionReceiver::class.java).apply {
            this.action = action
            data = Uri.Builder().scheme("scaller").authority("call").appendPath(id).appendPath(action).build()
            putExtra(EXTRA_CALL_ID, id)
        }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
}

