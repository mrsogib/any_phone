// File: NoteFiles.kt
// WHAT: One notes file per contact, in AnyApps/AnyPhone/Notes. Every note starts with its number, date and time.
// WHY:  Owner request: all notes of one contact live in one file; a contact with several numbers still has one file.
// USES: File, SimpleDateFormat
package com.anyapps.phone

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * DECISION: the file is rewritten when a note is saved, not continuously. Saving is the owner's own action, the file is
 * small, and one write per save is the cheapest way to keep it always up to date. The notes themselves stay in the
 * app's settings store, so a missing folder never loses a note.
 */
object NoteFiles {
    private val stamp = SimpleDateFormat("d MMM yyyy  ·  h:mm a", Locale.getDefault())

    /** AnyApps/AnyPhone/Notes, or a Notes folder in the app's own storage when "All files access" is off. */
    fun folder(ctx: Context): File =
        Storage.shared("Notes") ?: File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "Notes").apply { mkdirs() }

    /** The numbers that belong together (every number of one contact, or just this one) and the file's name. */
    private fun group(number: String): Pair<Set<String>, String> {
        val p = ContactsRepo.personFor(number)
        if (p != null) return p.numbers.map { matchKey(it.value) }.filter { it.isNotEmpty() }.toSet() to p.name
        return setOf(matchKey(number)) to Blocklist.normalize(number).ifEmpty { "unknown" }
    }

    private fun safe(name: String): String =
        name.map { if (it in "\\/:*?\"<>|\n\r") '_' else it }.joinToString("").trim().take(60).ifEmpty { "unknown" }

    /** The text of the file: number, date and time first, then the note. Newest first. */
    fun text(number: String): String {
        val sb = StringBuilder()
        for (e in CallNotes.entriesFor(group(number).first)) {
            sb.append(e.number).append("  ·  ").append(stamp.format(Date(e.whenMs))).append('\n')
            sb.append(e.text).append("\n\n")
        }
        return sb.toString().trimEnd()
    }

    /** Rewrites the contact's notes file, or deletes it when no note is left. */
    fun update(ctx: Context, number: String) {
        try {
            val file = File(folder(ctx), safe(group(number).second) + ".txt")
            val body = text(number)
            if (body.isEmpty()) file.delete() else file.writeText(body)
        } catch (e: Exception) {
            // the notes are safe in the app's store; the file is rewritten at the next save
        }
    }
}
