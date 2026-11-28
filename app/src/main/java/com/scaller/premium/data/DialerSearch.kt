package com.scaller.premium.data

import com.scaller.premium.telecom.normalizeSmsRecipient
import com.scaller.premium.telecom.normalizeOutgoingNumber
import java.text.Normalizer
import java.util.Locale

private val searchWhitespace = Regex("[\\s\\p{Z}]+")

private fun decimalDigits(value: String): String = buildString {
    value.codePoints().forEach { symbol -> Character.digit(symbol, 10).takeIf { it in 0..9 }?.let { append(('0'.code + it).toChar()) } }
}

private fun foldedSearchText(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKC)
    .lowercase(Locale.ROOT).splitToSequence(searchWhitespace).filter(String::isNotBlank).joinToString(" ")

private data class ContactQuery(val text: String, val tokens: List<String>, val digits: String?)

private fun isPhoneSearchText(text: String): Boolean = text.codePoints().allMatch {
    Character.digit(it, 10) in 0..9 || (it <= Char.MAX_VALUE.code && it.toChar() in "+-(). ")
}

private fun contactQuery(raw: String): ContactQuery {
    val text = foldedSearchText(raw)
    return ContactQuery(text, text.split(' ').filter(String::isNotEmpty).distinct(), if (isPhoneSearchText(text)) decimalDigits(text) else null)
}

/** All words must match; a phone-shaped query is matched as one formatted number. */
private fun contactMatchRank(name: String, number: String, query: ContactQuery): Int? {
    if (query.text.isEmpty()) return 0
    val savedName = foldedSearchText(name)
    val savedNumber = decimalDigits(number)
    val digits = query.digits
    if (digits != null) {
        if (digits.isEmpty()) return null
        val t9 = keypadNameDigits(name)
        return when {
            savedNumber == digits || savedName == query.text -> 0
            savedNumber.startsWith(digits) || savedName.startsWith(query.text) -> 1
            t9.startsWith(digits) -> 2
            savedNumber.contains(digits) || savedName.contains(query.text) -> 3
            t9.contains(digits) -> 4
            else -> null
        }
    }
    // Symbols in a service/post-dial sequence must not be stripped into an
    // unrelated recipient. Text queries may still contain punctuation in names.
    if (query.text.any { it in "*#,;" } && query.text.none(Char::isLetter)) return null
    val words = savedName.split(' ')
    fun tokenMatches(token: String, prefix: Boolean): Boolean {
        val numberToken = token.takeIf(::isPhoneSearchText)?.let(::decimalDigits)?.takeIf(String::isNotEmpty)
        return if (prefix) words.any { it.startsWith(token) } || (numberToken != null && savedNumber.startsWith(numberToken))
        else savedName.contains(token) || (numberToken != null && savedNumber.contains(numberToken))
    }
    return when {
        savedName == query.text -> 0
        savedName.startsWith(query.text) -> 1
        query.tokens.all { tokenMatches(it, prefix = true) } -> 2
        savedName.contains(query.text) -> 3
        query.tokens.all { tokenMatches(it, prefix = false) } -> 4
        else -> null
    }
}

/** Shared live name/number search for contacts and call-history entries. */
fun matchesContactQuery(name: String, number: String, query: String): Boolean =
    contactMatchRank(name, number, contactQuery(query)) != null

/** Stable ranking keeps exact and prefix matches before substring matches. */
fun searchContactEntries(contacts: List<ContactEntry>, query: String): List<ContactEntry> {
    val prepared = contactQuery(query)
    return contacts.mapNotNull { contact -> contactMatchRank(contact.name, contact.number, prepared)?.let { contact to it } }
        .sortedBy { it.second }.map { it.first }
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
    val normalized = runCatching { normalizeOutgoingNumber(typed) }.getOrNull() ?: return emptyList()
    if (decimalDigits(normalized).length < 2) return emptyList()
    return searchContactEntries(contacts, normalized)
}

fun keypadMessageReady(number: String): Boolean = runCatching {
    normalizeSmsRecipient(number).removePrefix("+").length >= 3
}.getOrDefault(false)

fun keypadSocialReady(number: String): Boolean = runCatching {
    val normalized = normalizeSmsRecipient(number)
    val digits = normalized.removePrefix("+")
    digits.length in 6..15 && (!normalized.startsWith('+') || digits.first() != '0')
}.getOrDefault(false)

fun keypadCallReady(number: String): Boolean = runCatching { normalizeOutgoingNumber(number) }.isSuccess
