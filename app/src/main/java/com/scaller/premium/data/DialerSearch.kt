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

/** Precompute costly Unicode folding, phone digits and T9 once per provider refresh. */
private data class SearchFields(
    val name: String,
    val number: String,
    val t9: String,
    val words: List<String>,
)
private fun searchFields(name: String, number: String): SearchFields {
    val folded = foldedSearchText(name)
    return SearchFields(folded, decimalDigits(number), keypadNameDigits(name), folded.split(' '))
}

/** All words must match; a phone-shaped query is matched as one formatted number. */
private fun contactMatchRank(fields: SearchFields, query: ContactQuery): Int? {
    if (query.text.isEmpty()) return 0
    val savedName = fields.name
    val savedNumber = fields.number
    val digits = query.digits
    if (digits != null) {
        if (digits.isEmpty()) return null
        return when {
            savedNumber == digits || savedName == query.text -> 0
            savedNumber.startsWith(digits) || savedName.startsWith(query.text) -> 1
            fields.t9.startsWith(digits) -> 2
            savedNumber.contains(digits) || savedName.contains(query.text) -> 3
            fields.t9.contains(digits) -> 4
            else -> null
        }
    }
    // Never treat a post-dial sequence or service code as an ordinary contact.
    if (query.text.any { it in "*#,;" } && query.text.none(Char::isLetter)) return null
    fun tokenMatches(token: String, prefix: Boolean): Boolean {
        val numberToken = token.takeIf(::isPhoneSearchText)?.let(::decimalDigits)?.takeIf(String::isNotEmpty)
        return if (prefix) fields.words.any { it.startsWith(token) } ||
            (numberToken != null && savedNumber.startsWith(numberToken))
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

/**
 * Reusable on-device search index for fast incremental typing on large phonebooks.
 * Build it on Dispatchers.Default and swap together with the matching contact list.
 * Equal-score results keep their original stable provider order.
 */
class IndexedContactDirectory private constructor(private val rows: List<Pair<ContactEntry, SearchFields>>) {
    companion object {
        fun build(contacts: List<ContactEntry>): IndexedContactDirectory =
            IndexedContactDirectory(contacts.map { it to searchFields(it.name, it.number) })
        val EMPTY: IndexedContactDirectory = build(emptyList())
    }

    fun search(query: String): List<ContactEntry> {
        val parsed = contactQuery(query)
        if (parsed.text.isEmpty()) return rows.map { it.first }
        return rows.mapNotNull { (entry, prepared) ->
            contactMatchRank(prepared, parsed)?.let { rank -> entry to rank }
        }.sortedBy { it.second }.map { it.first }
    }

    fun keypad(typed: String): List<ContactEntry> {
        if (typed.any { it in "*#,;" }) return emptyList()
        val normalized = runCatching { normalizeOutgoingNumber(typed) }.getOrNull() ?: return emptyList()
        if (decimalDigits(normalized).length < 2) return emptyList()
        return search(normalized)
    }
}

/**
 * Read-only, reusable index for call-history search. A phone with 3,000 records used
 * to repeat Unicode normalization and query parsing for every record on every key.
 * Grouping and field preparation now happen off the main thread at provider refresh.
 */
class IndexedCallHistory private constructor(
    private val rows: List<Pair<CallHistoryGroup, List<SearchFields>>>,
) {
    companion object {
        fun build(calls: List<RecentCall>): IndexedCallHistory =
            IndexedCallHistory(groupCallHistory(calls).map { group ->
                group to group.records.map { searchFields(it.name, it.number) }
            })
        val EMPTY: IndexedCallHistory = build(emptyList())
    }

    val groups: List<CallHistoryGroup> = rows.map { it.first }
    val byNumber: Map<String, CallHistoryGroup> = groups.mapNotNull { group ->
        group.latest.visibleNumberKey()?.let { key -> key to group }
    }.toMap()

    fun search(query: String, excludedNumbers: Set<String>): List<CallHistoryGroup> {
        val prepared = contactQuery(query)
        return rows.asSequence().filter { (group, fields) ->
            group.latest.visibleNumberKey() !in excludedNumbers &&
                fields.any { contactMatchRank(it, prepared) != null }
        }.map { it.first }.toList()
    }
}

/** Shared live name/number search for contacts and call-history entries. */
fun matchesContactQuery(name: String, number: String, query: String): Boolean =
    contactMatchRank(searchFields(name, number), contactQuery(query)) != null

/** Stable ranking keeps exact and prefix matches before substring matches. */
fun searchContactEntries(contacts: List<ContactEntry>, query: String): List<ContactEntry> =
    IndexedContactDirectory.build(contacts).search(query)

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

fun dialerContactMatches(contacts: List<ContactEntry>, typed: String): List<ContactEntry> =
    IndexedContactDirectory.build(contacts).keypad(typed)

fun keypadMessageReady(number: String): Boolean = runCatching {
    normalizeSmsRecipient(number).removePrefix("+").length >= 3
}.getOrDefault(false)

fun keypadSocialReady(number: String): Boolean = runCatching {
    val normalized = normalizeSmsRecipient(number)
    val digits = normalized.removePrefix("+")
    digits.length in 6..15 && (!normalized.startsWith('+') || digits.first() != '0')
}.getOrDefault(false)

fun keypadCallReady(number: String): Boolean = runCatching { normalizeOutgoingNumber(number) }.isSuccess
