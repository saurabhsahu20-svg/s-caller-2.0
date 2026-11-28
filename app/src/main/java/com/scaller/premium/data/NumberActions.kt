package com.scaller.premium.data

import com.scaller.premium.telecom.normalizeOutgoingNumber

/** Clipboard text is one reviewed draft, never an instruction to start a call. */
fun clipboardNumberDraft(text: String): String {
    val draft = text.trim()
    require(draft.length in 1..100) { "Copy one phone number of up to 100 characters." }
    normalizeOutgoingNumber(draft)
    return draft
}

/** The Contacts editor receives one telephone address, with no URI or service-code payload. */
fun numberForContact(number: String): String {
    val normalized = normalizeOutgoingNumber(number)
    require(normalized.removePrefix("+").all { it in '0'..'9' }) {
        "Save a phone number without a service code, pause or extension."
    }
    return normalized
}

fun canSavePhoneNumber(number: String): Boolean = runCatching { numberForContact(number) }.isSuccess
