package com.scaller.premium.telecom

/** A country code is explicit: device locale must never silently select another recipient. */
internal fun normalizeInternationalRecipient(number: String): String {
    val normalized = normalizeSmsRecipient(number)
    require(Regex("\\+[1-9][0-9]{5,14}").matches(normalized)) {
        "Use the full international number with + and its country code."
    }
    return normalized
}
