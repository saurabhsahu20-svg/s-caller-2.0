package com.scaller.premium.data

enum class CallingSimMode { SYSTEM, ASK, SAVED }

/** An account identity, never its position in a changing SIM list. */
data class CallingSimPreference(
    val mode: CallingSimMode = CallingSimMode.SYSTEM,
    val accountKey: String? = null,
    val accountLabel: String? = null,
) {
    companion object {
        fun saved(accountKey: String, accountLabel: String): CallingSimPreference {
            require(accountKey.isNotBlank()) { "This calling account cannot be saved." }
            return CallingSimPreference(CallingSimMode.SAVED, accountKey, accountLabel)
        }
    }
}

sealed interface CallingSimDecision {
    data object SystemDefault : CallingSimDecision
    data class Selected(val accountKey: String) : CallingSimDecision
    data object Choose : CallingSimDecision
    data object PermissionRequired : CallingSimDecision
    data object SavedUnavailable : CallingSimDecision
}

/** Resolve from a fresh snapshot immediately before dispatch, without changing the preference. */
fun resolveCallingSim(
    preference: CallingSimPreference,
    availableKeys: List<String>,
    hasPhoneStatePermission: Boolean,
    platformEmergency: Boolean? = false,
): CallingSimDecision = when {
    // A stored or unavailable SIM must never block Android's emergency routing.
    platformEmergency == true -> CallingSimDecision.SystemDefault
    preference.mode == CallingSimMode.SYSTEM -> CallingSimDecision.SystemDefault
    !hasPhoneStatePermission -> CallingSimDecision.PermissionRequired
    preference.mode == CallingSimMode.SAVED -> {
        val key = preference.accountKey?.takeIf(String::isNotBlank)
        if (key != null && key in availableKeys) CallingSimDecision.Selected(key)
        else CallingSimDecision.SavedUnavailable
    }
    // Telecom owns the no-SIM system UI. Never manufacture a SIM.
    availableKeys.isEmpty() -> CallingSimDecision.SystemDefault
    else -> CallingSimDecision.Choose
}

/** Length prefixes prevent delimiters in opaque Android account IDs from colliding. */
fun callingAccountKey(component: String, accountId: String, userSerialNumber: Long): String {
    require(component.isNotBlank() && userSerialNumber >= 0)
    return "v1:${component.length}:$component${accountId.length}:$accountId:$userSerialNumber"
}
