package com.scaller.premium.telecom

enum class CallStatus {
    RINGING, DIALING, CONNECTING, ACTIVE, HOLDING, DISCONNECTING, DISCONNECTED, OTHER
}

data class CallInfo(
    val id: String,
    val displayName: String,
    val number: String,
    val photoUri: String? = null,
    val state: CallStatus,
    val connectTimeMillis: Long = 0,
    val canHold: Boolean = false,
    val accountLabel: String? = null,
    val requiresAccountSelection: Boolean = false,
    val availableAccounts: List<DialerAccount> = emptyList(),
)

data class CallUiState(
    val calls: List<CallInfo> = emptyList(),
    val muted: Boolean = false,
    val speaker: Boolean = false,
    val canUseSpeaker: Boolean = true,
    val message: String? = null,
)

/** Pure selection policy shared by the activity and notification layer. */
fun List<CallInfo>.primaryCall(preferredId: String? = null): CallInfo? =
    firstOrNull { it.state == CallStatus.RINGING }
        ?: firstOrNull { it.id == preferredId && it.state != CallStatus.DISCONNECTED }
        ?: firstOrNull { it.state == CallStatus.ACTIVE }
        ?: firstOrNull { it.state != CallStatus.DISCONNECTED }

