package com.scaller.premium.data

import com.scaller.premium.telecom.normalizeSmsRecipient
import java.text.Normalizer
import java.util.Locale

private fun decimalDigits(value: String): String = buildString {
    value.forEach { symbol -> Character.digit(symbol, 10).takeIf { it in 0..9 }?.let { append(('0'.code + it).toChar()) } }
}

fun keypadNameDigits(name: String): String = buildString {
    Normalizer.normalize(name, Normalizer.Form.NFD).uppercase(Locale.ROOT).forEach { letter ->
        when (letter) {
            in 'A'..'C' -> append('2')
            in 'D'..'F' -> append('3')
            in 'G'..'I' -> append('4')
            in 'J'..'L' -> append('5')
            in 'M'..'O' -> append('6')
            in 'P'..'S' -> append('7')
            in 'T'..'V' -> append('8')
            in 'W'..'Z' -> append('9')
        }
    }
}

fun dialerContactMatches(contacts: List<ContactEntry>, typed: String): List<ContactEntry> {
    if (typed.any { it in "*#,;" }) return emptyList()
    val query = decimalDigits(typed)
    if (query.length < 2) return emptyList()
    return contacts.mapNotNull { contact ->
        val number = decimalDigits(contact.number)
        val name = keypadNameDigits(contact.name)
        val rank = when {
            number == query -> 0
            number.startsWith(query) -> 1
            name.startsWith(query) -> 2
            number.contains(query) -> 3
            name.contains(query) -> 4
            else -> return@mapNotNull null
        }
        contact to rank
    }.sortedBy { it.second }.map { it.first }
}

fun keypadMessageReady(number: String): Boolean = runCatching {
    normalizeSmsRecipient(number).removePrefix("+").length >= 3
}.getOrDefault(false)

fun keypadSocialReady(number: String): Boolean = runCatching {
    val normalized = normalizeSmsRecipient(number)
    val digits = normalized.removePrefix("+")
    digits.length in 6..15 && (!normalized.startsWith('+') || digits.first() != '0')
}.getOrDefault(false)

fun keypadCallReady(number: String): Boolean = number.any { Character.digit(it, 10) in 0..9 } &&
    number.all { Character.digit(it, 10) in 0..9 || it in "+*#,; -().\u00a0\u202f" }
