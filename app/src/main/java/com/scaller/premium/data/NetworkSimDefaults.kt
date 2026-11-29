package com.scaller.premium.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat

enum class NetworkSimReadState { LOADING, AVAILABLE, PERMISSION_REQUIRED, UNAVAILABLE }

data class SystemSimProfile(val subscriptionId: Int, val slotIndex: Int, val label: String)

/** A read-only view of Android's defaults; changing them belongs to system Settings. */
data class NetworkSimDefaults(
    val state: NetworkSimReadState = NetworkSimReadState.LOADING,
    val profiles: List<SystemSimProfile> = emptyList(),
    val smsSubscriptionId: Int? = null,
    val dataSubscriptionId: Int? = null,
) {
    val smsSummary: String get() = systemSimSummary(state, profiles, smsSubscriptionId)
    val dataSummary: String get() = systemSimSummary(state, profiles, dataSubscriptionId)

    companion object {
        @SuppressLint("MissingPermission") // Check immediately before querying subscription labels.
        fun read(context: Context): NetworkSimDefaults {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
                return NetworkSimDefaults(NetworkSimReadState.PERMISSION_REQUIRED)
            }
            return try {
                val manager = context.getSystemService(SubscriptionManager::class.java)
                    ?: return NetworkSimDefaults(NetworkSimReadState.UNAVAILABLE)
                val profiles = manager.activeSubscriptionInfoList.orEmpty()
                    .filter { it.subscriptionId >= 0 }
                    .distinctBy { it.subscriptionId }
                    .map { info ->
                        val label = info.displayName?.toString()?.takeIf(String::isNotBlank)
                            ?: info.carrierName?.toString()?.takeIf(String::isNotBlank)
                            ?: "SIM"
                        SystemSimProfile(info.subscriptionId, info.simSlotIndex, label)
                    }.sortedWith(compareBy({ it.slotIndex }, { it.subscriptionId }))
                NetworkSimDefaults(NetworkSimReadState.AVAILABLE, profiles,
                    SubscriptionManager.getDefaultSmsSubscriptionId().takeIf { it >= 0 },
                    SubscriptionManager.getDefaultDataSubscriptionId().takeIf { it >= 0 })
            } catch (_: SecurityException) {
                NetworkSimDefaults(NetworkSimReadState.PERMISSION_REQUIRED)
            } catch (_: RuntimeException) {
                NetworkSimDefaults(NetworkSimReadState.UNAVAILABLE)
            }
        }
    }
}

/** Never infer a default from list order, an old slot, or the only visible SIM. */
internal fun systemSimSummary(state: NetworkSimReadState, profiles: List<SystemSimProfile>, selectedId: Int?): String = when (state) {
    NetworkSimReadState.LOADING -> "Checking phone settings…"
    NetworkSimReadState.PERMISSION_REQUIRED -> "Allow SIM access to show the current SIM"
    NetworkSimReadState.UNAVAILABLE -> "Review the current SIM in phone settings"
    NetworkSimReadState.AVAILABLE -> {
        val selected = profiles.singleOrNull { it.subscriptionId == selectedId }
        when {
            selected != null -> listOfNotNull(selected.label.takeIf(String::isNotBlank),
                selected.slotIndex.takeIf { it >= 0 }?.let { "SIM " + (it + 1) }).distinct().joinToString(" · ")
            profiles.isEmpty() && selectedId == null -> "No active SIM"
            else -> "Choose or review the default in phone settings"
        }
    }
}
