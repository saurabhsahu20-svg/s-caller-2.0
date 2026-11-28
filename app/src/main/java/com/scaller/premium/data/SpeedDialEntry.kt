package com.scaller.premium.data

import com.scaller.premium.telecom.normalizeSmsRecipient

/** A deliberate number snapshot; a contact-ID change can never redirect this shortcut. */
data class SpeedDialEntry(val name: String, val number: String)

val SPEED_DIAL_SLOTS: IntRange = 2..9

fun validatedSpeedDialEntry(name: String, number: String): SpeedDialEntry {
    require(number.trim().length <= 100) { "Use a phone number up to 100 characters." }
    val normalized = runCatching { normalizeSmsRecipient(number) }.getOrElse {
        throw IllegalArgumentException("Use one phone number. Links, extensions and service codes cannot be saved to speed dial.")
    }
    val label = name.trim().ifBlank { normalized }
    require(label.length <= 512) { "Use a shorter name for this shortcut." }
    return SpeedDialEntry(label, normalized)
}

/** Length prefixes retain names containing punctuation, Unicode and line breaks. */
internal fun encodeSpeedDialEntry(entry: SpeedDialEntry): String {
    val value = validatedSpeedDialEntry(entry.name, entry.number)
    return "v1:${value.name.length}:${value.name}${value.number.length}:${value.number}"
}

/** Damaged or unsupported data never becomes a different dialable recipient. */
internal fun decodeSpeedDialEntry(encoded: String?): SpeedDialEntry? = runCatching {
    require(encoded != null && encoded.length <= 640 && encoded.startsWith("v1:"))
    var cursor = 3
    fun field(limit: Int): String {
        val end = encoded.indexOf(':', cursor)
        require(end > cursor && end - cursor <= 3)
        val lengthText = encoded.substring(cursor, end)
        require(lengthText.all { it in '0'..'9' })
        val length = lengthText.toInt()
        require(length in 1..limit)
        cursor = end + 1
        require(length <= encoded.length - cursor)
        return encoded.substring(cursor, cursor + length).also { cursor += length }
    }
    val entry = SpeedDialEntry(field(512), field(100))
    require(cursor == encoded.length)
    // Current writes are canonical. Reinterpreting damaged stored formatting
    // would make a corrupted address appear valid after silently changing it.
    require(validatedSpeedDialEntry(entry.name, entry.number) == entry)
    entry
}.getOrNull()
