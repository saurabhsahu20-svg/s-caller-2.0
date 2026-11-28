package com.scaller.premium.telecom

/**
 * Validate the original address before removing phone-display formatting. Android's
 * stripSeparators also drops arbitrary letters, which can change the destination.
 * Keep carrier service codes and post-dial pauses/waits for Telecom to interpret;
 * this validates syntax, not whether a carrier supports a particular code.
 */
fun normalizeOutgoingNumber(raw: String): String {
    require(raw.isNotEmpty() && raw.length <= 128) { "Enter a phone number of at most 128 characters." }
    require(raw.trim(' ', '\u00a0', '\u202f') !in setOf("-1", "-2", "-3")) {
        "Private or unknown callers do not have a phone number to call."
    }
    val number = buildString {
        var offset = 0
        while (offset < raw.length) {
            val symbol = raw.codePointAt(offset)
            val digit = Character.digit(symbol, 10)
            when {
                digit in 0..9 && Character.getType(symbol) == Character.DECIMAL_DIGIT_NUMBER.toInt() ->
                    append(('0'.code + digit).toChar())
                symbol <= Char.MAX_VALUE.code && symbol.toChar() in "+*#,;" -> append(symbol.toChar())
                symbol <= Char.MAX_VALUE.code && symbol.toChar() in " -().\u00a0\u202f" -> Unit
                else -> throw IllegalArgumentException("Use a phone number or service code without letters, links or unsupported characters.")
            }
            offset += Character.charCount(symbol)
        }
    }
    val postDialStart = number.indexOfFirst { it == ',' || it == ';' }
        .let { if (it < 0) number.length else it }
    val network = number.substring(0, postDialStart)
    require(network.any { it in '0'..'9' }) { "Enter a phone number before any pause or wait." }

    val plus = network.indexOf('+')
    if (plus >= 0) {
        // CLIR prefixes (#31#+...) and forwarding/USSD parameters (**21*+...#)
        // may contain an international destination after a service delimiter.
        val atAddressStart = plus == 0 ||
            (network.first() in "*#" && network[plus - 1] in "*#" && network.take(plus).any { it in '0'..'9' })
        require(atAddressStart && network.count { it == '+' } == 1 &&
            network.getOrNull(plus + 1)?.let { it in '0'..'9' } == true) {
            "Put + at the start of a phone number or service-code number parameter."
        }
    }
    if (postDialStart < number.length) {
        val postDial = number.substring(postDialStart)
        require('+' !in postDial && postDial.last() in "0123456789*#") {
            "Add extension digits after a pause or wait. A post-dial extension cannot contain +."
        }
    }
    return number
}
