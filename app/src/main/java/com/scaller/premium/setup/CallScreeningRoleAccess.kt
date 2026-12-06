package com.scaller.premium.setup

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.annotation.RequiresApi
import android.app.role.RoleManager

/**
 * Isolate API-29 RoleManager references in an API-29-only nested object.
 * Android 8/9 must load the main dialer UI without linking RoleManager.
 */
object CallScreeningRoleAccess {
    fun isAvailable(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 29 && Api29.isAvailable(context)

    fun isGranted(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 29 && Api29.isGranted(context)

    fun requestIntent(context: Context): Intent? =
        if (Build.VERSION.SDK_INT >= 29) Api29.requestIntent(context) else null

    @RequiresApi(29)
    private object Api29 {
        private fun manager(context: Context): RoleManager? =
            context.getSystemService(RoleManager::class.java)

        fun isAvailable(context: Context): Boolean =
            runCatching { manager(context)?.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) == true }
                .getOrDefault(false)

        fun isGranted(context: Context): Boolean =
            runCatching { manager(context)?.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) == true }
                .getOrDefault(false)

        fun requestIntent(context: Context): Intent? =
            runCatching {
                manager(context)?.takeIf { it.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) }
                    ?.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING)
            }.getOrNull()
    }
}
