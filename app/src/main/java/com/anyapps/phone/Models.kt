/*
 * File: Models.kt
 * WHAT: The plain data shapes the screens work with: a phone number, a contact (Person),
 *       a Recent row (CallRow) and a day heading (DayHeader).
 * WHY:  Screens never touch Android's raw database rows. They only see these small classes, which
 *       keeps screen code short and lets the data code change without breaking the screens.
 * TAGS: [OWNER] number types with custom names, source label per contact, never merging contacts.
 *       [COMMON] the rest.
 */
package com.anyapps.phone
// USES (platform APIs, no third-party libraries): Phone

import android.provider.ContactsContract.CommonDataKinds.Phone

/**
 * One phone number of a contact.
 * [OWNER] The number's category (Mobile, Home, Work, Other) and an optional custom name are kept, so
 * editing a contact never turns every number into "Mobile" (a flaw of the previous version).
 */
class PhoneNum(val value: String, val type: Int, val label: String) {
    fun typeName(): String = when (type) {
        Phone.TYPE_MOBILE -> "Mobile"
        Phone.TYPE_HOME -> "Home"
        Phone.TYPE_WORK -> "Work"
        Phone.TYPE_CUSTOM -> label.ifBlank { "Custom" }
        else -> "Other"
    }
}

/**
 * One contact entry.
 * [OWNER] Each stored contact entry is shown separately and never merged with look-alikes, because the same
 * person may exist once in Google, once on the phone and once in WhatsApp, and the owner wants to see and
 * filter by source.
 */
class Person(
    val rawId: Long,            // id of this exact entry in the phone's contact database
    val contactId: Long,        // id of the combined contact (used for the photo)
    val first: String,
    val last: String,
    val display: String,        // name as stored when no first/last split exists (typical for SIM contacts)
    val numbers: List<PhoneNum>,
    val account: String,        // account type, e.g. com.google, com.whatsapp ("" = phone only)
    val accountName: String,
    val starred: Boolean,
    /** True for a number that is only in the call history (no saved contact): shown for searching, never stored. */
    val unsaved: Boolean = false
) {
    /** Name shown on screen: first + last, else the stored display name, else the first number. */
    val name: String = listOf(first, last).filter { it.isNotBlank() }.joinToString(" ")
        .ifBlank { display.ifBlank { numbers.firstOrNull()?.value.orEmpty() } }

    /** [OWNER] Sorting uses the first name only; last-name sorting was explicitly rejected. */
    val sortKey: String = first.ifBlank { name }.lowercase()

    val primaryNumber: String get() = numbers.firstOrNull()?.value.orEmpty()

    /** [OWNER] Human-readable source: Google, Phone, SIM 1, WhatsApp, Telegram... */
    val source: String by lazy { if (unsaved) "" else ContactsRepo.tagFor(account, accountName) }

    /** Letter used by the A-Z bar; anything that is not a letter goes under '#'. */
    // DECISION: letters group contacts for the A-Z side bar. English A-Z and Bangla letters (Unicode block
    // U+0980-U+09FF) each get their own group; any other first character goes under '#'.
    val letter: Char
        get() {
            val c = sortKey.firstOrNull() ?: return '#'
            return when {
                c in 'a'..'z' || c in 'A'..'Z' -> c.uppercaseChar()
                c in '\u0980'..'\u09FF' -> c            // Bangla letters keep their own group
                else -> '#'
            }
        }
}

/** One call inside a lot: its own time and duration. */
class CallLeg(val id: Long, val date: Long, val duration: Long, val type: Int)

/**
 * One row of the Recent list: a "lot" of consecutive calls.
 * A lot holds the calls between the same sender and receiver through the same SIM, on the same day.
 * Each call keeps its own time and duration, so the row can list them.
 * legs are newest first.
 */
class CallRow(
    val legs: List<CallLeg>,
    val number: String,
    val name: String,
    val contactId: Long,
    val sim: String,            // "SIM 1" / "SIM 2" while inserted, else the SIM's own number, else ""
    val blocked: Boolean = false   // an unanswered call from a blocked number: shown with a red mark
) {
    val ids: List<Long> get() = legs.map { it.id }
    val count: Int get() = legs.size
    val type: Int get() = legs.first().type
    val date: Long get() = legs.first().date
    val numberShown: String get() = if (number.isBlank()) "Private number" else number
}

/** [OWNER] The "Today / Yesterday / date" heading that separates calls of different days. */
class DayHeader(val label: String)
