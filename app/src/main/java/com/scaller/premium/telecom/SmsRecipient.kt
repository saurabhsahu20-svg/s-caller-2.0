package com.scaller.premium.telecom

/**
 * Accept one telephone recipient, retaining its country prefix and leading zeroes.
 * Validate before removing display formatting: stripping arbitrary punctuation would
 * turn multi-recipient/query payloads into a different, unintended phone number.
 */
internal fun normalizeSmsRecipient(number: String): String {
    val candidate = number.trim()
    require(candidate.isNotEmpty() && candidate !in setOf("-1", "-2", "-3")) {
        "A text message needs a visible phone number. Private or unknown callers cannot be messaged."
    }
    require(candidate.length <= 128) { "This phone number is too long for a text message." }
    val recipient = buildString {
        candidate.forEach { symbol ->
            val digit = Character.digit(symbol, 10)
            when {
                digit in 0..9 -> append(('0'.code + digit).toChar())
                symbol == '+' -> append(symbol)
                symbol in " -().\u00a0\u202f" -> Unit
                else -> throw IllegalArgumentException(
                    "Choose a single phone number for this message. Extensions, service codes and links are not supported.",
                )
            }
        }
    }
    val digits = recipient.removePrefix("+")
    require(digits.isNotEmpty() && digits.all { it in '0'..'9' }) {
        "This is not a valid phone number for a text message."
    }
    return recipient
}
