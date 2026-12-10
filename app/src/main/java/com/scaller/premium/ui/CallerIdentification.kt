package com.scaller.premium.ui

import com.scaller.premium.telecom.CallInfo
import com.scaller.premium.telecom.CallStatus
import com.scaller.premium.telecom.CallerVerification

/** Facts from Android Contacts and Telecom, not an external caller-name database. */
internal data class CallerIdBadge(
    val label: String,
    val positive: Boolean = false,
    val warning: Boolean = false,
)

/**
 * Phonebook identity and carrier number verification are independent facts.
 * A saved name must not be hidden when the carrier also verifies (or fails to
 * verify) the number. Unknown/unverified is not evidence of fraud.
 */
internal fun callerIdentificationBadges(call: CallInfo): List<CallerIdBadge> {
    if (call.state != CallStatus.RINGING || call.isConference) return emptyList()
    val identity = when {
        call.number.isBlank() || call.displayName == "Private caller" ->
            CallerIdBadge("Private or hidden caller")
        !call.savedContactName.isNullOrBlank() ->
            CallerIdBadge("Saved contact", positive = true)
        call.networkCallerName ->
            CallerIdBadge("Caller name supplied by network")
        else -> CallerIdBadge("Unknown or unverified number")
    }
    val verification = when (call.callerVerification) {
        CallerVerification.PASSED -> CallerIdBadge("Network verified number", positive = true)
        CallerVerification.FAILED -> CallerIdBadge("Caller number verification failed", warning = true)
        CallerVerification.NOT_VERIFIED -> null
    }
    return listOfNotNull(identity, verification)
}
