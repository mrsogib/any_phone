// File: Blocklist.kt
// WHAT: The list of blocked numbers and the rules that decide whether a call is blocked.
// WHY:  Owner request: blocking can be switched on and off; 01XXXXXXXXX and +8801XXXXXXXXX are the same number.
// USES: none beyond the app's own Prefs and ContactsRepo
package com.anyapps.phone

object Blocklist {

    /**
     * DECISION: Bangladeshi numbers are compared in one form. 01712345678, 8801712345678, +8801712345678 and
     * 008801712345678 all become 01712345678. Other numbers keep only their digits.
     */
    fun normalize(number: String): String {
        val d = number.filter { it.isDigit() }
        return when {
            d.startsWith("00880") && d.length == 15 -> "0" + d.substring(5)
            d.startsWith("880") && d.length == 13 -> "0" + d.substring(3)
            else -> d
        }
    }

    /** The blocked numbers as the owner typed them. */
    fun all(): List<String> = Prefs.blockedRaw.split("\n").filter { it.isNotBlank() }

    fun contains(number: String): Boolean {
        if (number.isBlank()) return false
        val key = normalize(number)
        return all().any { normalize(it) == key }
    }

    fun add(number: String) {
        if (number.isBlank() || contains(number)) return
        Prefs.blockedRaw = (all() + number.trim()).joinToString("\n")
    }

    fun remove(number: String) {
        val key = normalize(number)
        Prefs.blockedRaw = all().filter { normalize(it) != key }.joinToString("\n")
    }

    /**
     * The one question every part of the app asks: should a call from [number] be blocked?
     * Each rule has its own switch in Settings. An empty number is a private (hidden) number.
     */
    fun isBlocked(number: String): Boolean {
        if (number.isBlank()) return Prefs.blockPrivate
        if (Prefs.blockOn && contains(number)) return true
        if (Prefs.blockUnknown && ContactsRepo.personFor(number) == null) return true
        return false
    }
}
