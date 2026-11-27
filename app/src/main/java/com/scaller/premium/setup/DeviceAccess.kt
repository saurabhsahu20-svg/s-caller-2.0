package com.scaller.premium.setup

import android.Manifest
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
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
