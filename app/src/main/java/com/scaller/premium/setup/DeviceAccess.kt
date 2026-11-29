package com.scaller.premium.setup

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.Context
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.scaller.premium.telecom.CallNotifications

data class DeviceAccess(
    val defaultPhone: Boolean,
    val calling: Boolean,
    val contacts: Boolean,
    val history: Boolean,
    val notifications: Boolean,
    val fullScreen: Boolean,
    val incomingChannel: Boolean,
    val historyWrite: Boolean = false,
) {
    val ready: Boolean get() = defaultPhone && calling && notifications && fullScreen && incomingChannel

    companion object {
        fun read(context: Context): DeviceAccess {
            fun allowed(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
            val telecom = context.getSystemService(TelecomManager::class.java)
            val notificationManager = context.getSystemService(NotificationManager::class.java)
            CallNotifications.ensureChannels(context)
            return DeviceAccess(
                defaultPhone = runCatching { telecom?.defaultDialerPackage == context.packageName }.getOrDefault(false),
                calling = allowed(Manifest.permission.CALL_PHONE),
                contacts = allowed(Manifest.permission.READ_CONTACTS),
                history = allowed(Manifest.permission.READ_CALL_LOG),
                historyWrite = allowed(Manifest.permission.WRITE_CALL_LOG),
                notifications = NotificationManagerCompat.from(context).areNotificationsEnabled() &&
                    (Build.VERSION.SDK_INT < 33 || allowed(Manifest.permission.POST_NOTIFICATIONS)),
                fullScreen = Build.VERSION.SDK_INT < 34 || notificationManager?.canUseFullScreenIntent() == true,
                incomingChannel = (notificationManager?.getNotificationChannel(CallNotifications.INCOMING_CHANNEL_ID)?.importance ?: NotificationManager.IMPORTANCE_NONE) >= NotificationManager.IMPORTANCE_HIGH,
            )
        }
    }
}

fun defaultPhoneRequest(context: Context): Intent? {
    if (Build.VERSION.SDK_INT >= 29) {
        val roles = context.getSystemService(RoleManager::class.java)
        if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_DIALER)) return roles.createRequestRoleIntent(RoleManager.ROLE_DIALER)
        return null
    }
    @Suppress("DEPRECATION")
    return Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER).putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, context.packageName)
}

fun notificationSettings(context: Context) = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

fun incomingChannelSettings(context: Context) = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    .putExtra(Settings.EXTRA_CHANNEL_ID, CallNotifications.INCOMING_CHANNEL_ID)

fun fullScreenSettings(context: Context): Intent = if (Build.VERSION.SDK_INT >= 34) {
    Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${context.packageName}"))
} else notificationSettings(context)

fun applicationSettings(context: Context) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))

/** Uses the user's actual SMS app. A dialer cannot edit another app's notification channel. */
fun openMessageAppNotificationSettings(context: Context): Result<Unit> {
    val packageName = runCatching { Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull()
        ?.takeIf(String::isNotBlank)
        ?: return Result.failure(IllegalStateException("Choose a default Messages app in your phone's settings first."))
    for (intent in messageAppSettingsIntents(packageName)) {
        try {
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return Result.success(Unit)
        } catch (_: ActivityNotFoundException) {
            // Try the app-details screen when a device omits notification settings.
        } catch (_: SecurityException) {
            // Managed phones can restrict a notification-settings destination.
        } catch (_: RuntimeException) {
            // Keep the failure visible instead of claiming that an SMS tone changed.
        }
    }
    return Result.failure(IllegalStateException("Open your Messages app's settings to choose its notification sound."))
}

internal fun messageAppSettingsIntents(packageName: String): List<Intent> = listOf(
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
)

/** Opens the phone's own SIM/network controls; available screens differ between manufacturers. */
fun openSimNetworkSettings(context: Context): Result<Unit> {
    val actions = listOf(Settings.ACTION_WIRELESS_SETTINGS, Settings.ACTION_NETWORK_OPERATOR_SETTINGS, Settings.ACTION_SETTINGS)
    for (action in actions) {
        try {
            val intent = Intent(action)
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return Result.success(Unit)
        } catch (_: ActivityNotFoundException) {
            // Try the next public Android settings screen.
        } catch (_: SecurityException) {
            // A managed phone may block individual settings activities.
        } catch (_: RuntimeException) {
            // OEM implementations can omit a settings destination.
        }
    }
    return Result.failure(IllegalStateException("Open your phone's Settings, then Network & internet or SIMs."))
}

/** The carrier owns call waiting; this opens settings without sending a service code. */
fun openCallingSettings(context: Context): Result<Unit> {
    val actions = listOf(TelecomManager.ACTION_SHOW_CALL_SETTINGS, TelecomManager.ACTION_CHANGE_PHONE_ACCOUNTS)
    for (action in actions) {
        try {
            val intent = Intent(action)
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return Result.success(Unit)
        } catch (_: ActivityNotFoundException) {
            // OEM phone-settings applications may not provide this public destination.
        } catch (_: SecurityException) {
            // Fall back to network settings on restricted devices.
        } catch (_: RuntimeException) {
            // Leave the user a working public settings destination when possible.
        }
    }
    return openSimNetworkSettings(context)
}
