package com.scaller.premium.telecom

/** Network phone-number authenticity, when Android Telecom provides this signal. */
enum class CallerVerification { PASSED, FAILED, NOT_VERIFIED }

enum class CallStatus {
    RINGING, DIALING, CONNECTING, ACTIVE, HOLDING, DISCONNECTING, DISCONNECTED, OTHER
}

enum class AudioOutputType { EARPIECE, SPEAKER, WIRED_HEADSET, BLUETOOTH, OTHER }

data class AudioOutput(val id: String, val label: String, val type: AudioOutputType)

data class ConferenceParticipant(
    val id: String,
    val displayName: String,
    val number: String,
    val photoUri: String? = null,
    val state: CallStatus,
    val canDisconnect: Boolean = false,
    val canSeparate: Boolean = false,
)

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
    /** Phonebook lookup only; a network-supplied caller name must never populate this. */
    val savedContactName: String? = null,
    val isConference: Boolean = false,
    val participants: List<ConferenceParticipant> = emptyList(),
    val conferenceableCallIds: List<String> = emptyList(),
    val canMergeConference: Boolean = false,
    val canSwapConference: Boolean = false,
    val canAnswer: Boolean = true,
    val answerRequiresHold: Boolean = false,
    val answerUnavailableReason: String? = null,
    val swappableCallIds: List<String> = emptyList(),
    val callerVerification: CallerVerification = CallerVerification.NOT_VERIFIED,
    /** Android Telecom supplied a caller name; this is not a verified directory match. */
    val networkCallerName: Boolean = false,
)

data class CallUiState(
    val calls: List<CallInfo> = emptyList(),
    val muted: Boolean = false,
    val speaker: Boolean = false,
    val canUseSpeaker: Boolean = true,
    val message: String? = null,
    val availableAudioOutputs: List<AudioOutput> = emptyList(),
    val selectedAudioOutputId: String? = null,
    /** Additional in-call placement only; false while no InCallService is bound. */
    val canAddCall: Boolean = false,
    val operationInProgress: Boolean = false,
)

/** Pure selection policy shared by the activity and notification layer. */
fun List<CallInfo>.primaryCall(preferredId: String? = null): CallInfo? =
    firstOrNull { it.state == CallStatus.RINGING }
        ?: firstOrNull { it.id == preferredId && it.state != CallStatus.DISCONNECTED }
        ?: firstOrNull { it.state == CallStatus.ACTIVE }
        ?: firstOrNull { it.state != CallStatus.DISCONNECTED }

