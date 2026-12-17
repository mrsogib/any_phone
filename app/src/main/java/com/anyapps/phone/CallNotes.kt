/*
 * File: CallNotes.kt
 * WHAT: Stores the short notes the owner writes during or after a call, tied to the number and the moment
 *       of that call.
 * WHY:  [OWNER] "Notes saved to that number's call history, visible in call details."
 *       The phone's own call log has no note field, so the app keeps its own small list and matches a note
 *       to a call by number + call start time (within 20 seconds, because the log and the call service
 *       record the start a moment apart).
 * STAGE: Stage 1 shows/edits notes from the call menu. The dedicated "call details" screen and including
 *       notes in the call-history backup come in Stage 2.
 * TAGS: [OWNER] notes feature. [COMMON] none.
 */
package com.anyapps.phone
// USES (platform APIs, no third-party libraries): JSONArray, JSONObject

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

object CallNotes {
    private const val TOLERANCE_MS = 20_000L

    private fun load(): JSONArray = try {
        JSONArray(Prefs.notesJson)
    } catch (e: Exception) {
        JSONArray()
    }

    class Entry(val number: String, val whenMs: Long, val text: String)

    /** Every saved note whose number is one of [keys] (in matchKey form), newest first. */
    fun entriesFor(keys: Set<String>): List<Entry> {
        val a = load()
        val out = ArrayList<Entry>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            if (matchKey(o.optString("n")) in keys) out.add(Entry(o.optString("n"), o.optLong("t"), o.optString("x")))
        }
        return out.sortedByDescending { it.whenMs }
    }

    /** The note for a call, or "" when there is none. */
    fun find(number: String, whenMs: Long): String {
        val a = load()
        val key = matchKey(number)
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            if (matchKey(o.optString("n")) == key && abs(o.optLong("t") - whenMs) <= TOLERANCE_MS) {
                return o.optString("x")
            }
        }
        return ""
    }

    /** Saves, replaces or (when [text] is blank) removes the note of a call. */
    fun save(number: String, whenMs: Long, text: String) {
        val old = load()
        val key = matchKey(number)
        val out = JSONArray()
        for (i in 0 until old.length()) {
            val o = old.optJSONObject(i) ?: continue
            val same = matchKey(o.optString("n")) == key && abs(o.optLong("t") - whenMs) <= TOLERANCE_MS
            if (!same) out.put(o)
        }
        if (text.isNotBlank()) {
            val o = JSONObject()
            o.put("n", number)
            o.put("t", whenMs)
            o.put("x", text.trim())
            out.put(o)
        }
        Prefs.notesJson = out.toString()
        NoteFiles.update(App.instance, number)    // DECISION: the contact's notes file is rewritten each time a note is saved
    }
}
