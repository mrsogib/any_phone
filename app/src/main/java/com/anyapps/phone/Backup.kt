// File: Backup.kt
// WHAT: Backup and restore of contacts (.vcf) and call history (.json), with basic fields only.
// WHY:  Owner request: back up every contact source and the call history into the AnyPhone folder, and restore
//       by merging, so nothing already on the phone is removed or overwritten.
// USES: ContentProviderOperation, ContentValues, CallLog, ContactsContract, JSONArray, JSONObject, File
package com.anyapps.phone

import android.content.ContentProviderOperation
import android.content.ContentValues
import android.content.Context
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object Backup {
    private const val VCF = "contacts.vcf"
    private const val JSON = "calls.json"

    /**
     * DECISION: the two files go straight into AnyApps/AnyPhone (owner request: not inside another backup folder).
     * Without "All files access" the app's own external folder is used instead, and the result message says where.
     */
    fun folder(ctx: Context): File = Storage.shared() ?: (ctx.getExternalFilesDir(null) ?: ctx.filesDir)

    // ---- backup -------------------------------------------------------------------------------

    /** Writes contacts.vcf with every contact source. Returns a message to show. */
    fun backupContacts(ctx: Context): String {
        val dir = folder(ctx)
        val people = ContactsRepo.all          // DECISION: all sources, including ones hidden from the list
        val vcf = StringBuilder()
        for (p in people) {
            // Basic fields only: name, numbers with their type, and the source the contact came from.
            val given = if (p.first.isBlank() && p.last.isBlank()) p.display else p.first
            vcf.append("BEGIN:VCARD\r\nVERSION:3.0\r\n")
            vcf.append("N:").append(esc(p.last)).append(';').append(esc(given)).append(";;;\r\n")
            vcf.append("FN:").append(esc(p.name)).append("\r\n")
            for (n in p.numbers) vcf.append("TEL;TYPE=").append(typeName(n.type)).append(':').append(n.value).append("\r\n")
            if (p.account.isNotBlank()) vcf.append("X-ANYPHONE-SOURCE:").append(esc(p.account)).append("\r\n")
            vcf.append("END:VCARD\r\n")
        }
        File(dir, VCF).writeText(vcf.toString())
        return "Saved ${people.size} contacts in ${dir.path}"
    }

    /**
     * DECISION: a readable time, yyyyMMddiHHmmss, where i is the weekday from 1 to 7 with Monday = 1 (owner request).
     * Example: 202612152195800 is Tuesday 15 December 2026, 19:58:00 (the digit after 20261215 is 2 = Tuesday).
     */
    private fun stamp(ms: Long): String {
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = ms
        val weekday = (cal.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7 + 1      // Sunday 1 -> 7, Monday 2 -> 1
        val day = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date(ms))
        val time = java.text.SimpleDateFormat("HHmmss", java.util.Locale.US).format(java.util.Date(ms))
        return day + weekday + time
    }

    /** The exact time back from a stamp, or 0 when it cannot be read. */
    private fun parseStamp(s: String): Long {
        if (s.length != 15) return 0L
        return try {
            java.text.SimpleDateFormat("yyyyMMddHHmmss", java.util.Locale.US).parse(s.substring(0, 8) + s.substring(9))?.time ?: 0L
        } catch (e: Exception) {
            0L
        }
    }

    private fun kindName(type: Int): String = when (type) {
        CallLog.Calls.OUTGOING_TYPE -> "dialed"
        CallLog.Calls.INCOMING_TYPE -> "received"
        CallLog.Calls.MISSED_TYPE -> "missed"
        CallLog.Calls.REJECTED_TYPE -> "rejected"
        else -> "other"
    }

    /**
     * Writes calls.json with the whole call history. Each call has a readable time ("when"), its kind, the other number,
     * the duration in seconds, and "sim": the owner's own number for the SIM that carried the call (typed, read from the
     * phone, or saved from when that SIM was last seen). The exact time in milliseconds ("date") stays in, so a
     * restore can tell calls apart to the second.
     */
    fun backupCalls(ctx: Context): String {
        val dir = folder(ctx)
        val calls = JSONArray()
        try {
            val sims = Sims.snapshot(ctx)
            ctx.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION, CallLog.Calls.CACHED_NAME,
                    CallLog.Calls.PHONE_ACCOUNT_ID, CallLog.Calls.PHONE_ACCOUNT_COMPONENT_NAME),
                null, null, "${CallLog.Calls.DATE} ASC"
            )?.use { c ->
                while (c.moveToNext()) {
                    val ms = c.getLong(2)
                    calls.put(
                        JSONObject()
                            .put("when", stamp(ms))
                            .put("kind", kindName(c.getInt(1)))
                            .put("number", c.getString(0) ?: "")
                            .put("name", c.getString(4) ?: "")
                            .put("duration", c.getLong(3))
                            .put("sim", sims.numberFor(c.getString(5) ?: "", c.getString(6) ?: ""))
                            .put("date", ms)
                            .put("type", c.getInt(1))
                    )
                }
            }
        } catch (e: SecurityException) {
            return "Allow call log permission first"
        }
        File(dir, JSON).writeText(JSONObject().put("version", 2).put("calls", calls).toString())
        return "Saved ${calls.length()} calls in ${dir.path}"
    }

    // ---- restore (merge) ----------------------------------------------------------------------

    /**
     * DECISION: contacts and call history are restored separately (owner request), and restore only ADDS what is missing.
     * A contact is skipped when any of its numbers is already on the phone (01XXXXXXXXX and +8801XXXXXXXXX count as the
     * same). A call is skipped when the same number, time and type is already in the call log. New contacts are saved on
     * the phone itself (no account).
     */
    fun restoreContactsFile(ctx: Context): String {
        val dir = folder(ctx)
        val f = File(dir, VCF)
        if (!f.exists()) return "No contacts.vcf found in ${dir.path}"
        val r = restoreContacts(ctx, f.readText())
        ContactsRepo.reload(ctx) { }
        return "Restored ${r.first} new contacts (${r.second} were already there)"
    }

    fun restoreCallsFile(ctx: Context): String {
        val dir = folder(ctx)
        val f = File(dir, JSON)
        if (!f.exists()) return "No calls.json found in ${dir.path}"
        return "Restored ${restoreCalls(ctx, f.readText())} calls"
    }

    private class Card {
        var first = ""
        var last = ""
        var full = ""
        val numbers = ArrayList<Pair<String, Int>>()
    }

    private fun parse(text: String): List<Card> {
        val out = ArrayList<Card>()
        var cur: Card? = null
        for (raw in text.lines()) {
            val line = raw.trim()
            val c = cur
            when {
                line.equals("BEGIN:VCARD", true) -> cur = Card()
                line.equals("END:VCARD", true) -> { if (c != null) out.add(c); cur = null }
                c == null -> {}
                line.startsWith("N:", true) -> {
                    val parts = line.substring(2).split(";")
                    c.last = unesc(parts.getOrElse(0) { "" })
                    c.first = unesc(parts.getOrElse(1) { "" })
                }
                line.startsWith("FN:", true) -> c.full = unesc(line.substring(3))
                line.startsWith("TEL", true) -> {
                    val number = line.substringAfterLast(':').trim()
                    val head = line.substringBefore(':').uppercase()
                    val type = when {
                        head.contains("CELL") -> Phone.TYPE_MOBILE
                        head.contains("HOME") -> Phone.TYPE_HOME
                        head.contains("WORK") -> Phone.TYPE_WORK
                        else -> Phone.TYPE_OTHER
                    }
                    if (number.isNotEmpty()) c.numbers.add(number to type)
                }
            }
        }
        return out
    }

    private fun restoreContacts(ctx: Context, text: String): Pair<Int, Int> {
        val have = HashSet<String>()
        for (p in ContactsRepo.all) for (n in p.numbers) matchKey(n.value).takeIf { it.isNotEmpty() }?.let { have.add(it) }

        val ops = ArrayList<ContentProviderOperation>()
        fun flush() {
            if (ops.isEmpty()) return
            try {
                ctx.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
            } catch (e: Exception) {
                // a rejected batch (for example no contacts permission) only loses that batch
            }
            ops.clear()
        }

        var added = 0
        var skipped = 0
        for (card in parse(text)) {
            val keys = card.numbers.map { matchKey(it.first) }.filter { it.isNotEmpty() }
            if (keys.isEmpty() || keys.any { it in have }) { skipped++; continue }
            have.addAll(keys)
            val given = if (card.first.isBlank() && card.last.isBlank()) card.full else card.first
            val base = ops.size
            ops.add(
                ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null).build()
            )
            ops.add(
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, base)
                    .withValue(ContactsContract.Data.MIMETYPE, StructuredName.CONTENT_ITEM_TYPE)
                    .withValue(StructuredName.GIVEN_NAME, given)
                    .withValue(StructuredName.FAMILY_NAME, card.last).build()
            )
            for ((number, type) in card.numbers) {
                ops.add(
                    ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, base)
                        .withValue(ContactsContract.Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE)
                        .withValue(Phone.NUMBER, number)
                        .withValue(Phone.TYPE, type).build()
                )
            }
            added++
            if (ops.size > 300) flush()        // keep each batch small enough for Android
        }
        flush()
        return added to skipped
    }

    private fun restoreCalls(ctx: Context, text: String): Int {
        val arr = try { JSONObject(text).getJSONArray("calls") } catch (e: Exception) { return 0 }
        val have = HashSet<String>()
        try {
            ctx.contentResolver.query(
                CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.DATE, CallLog.Calls.TYPE), null, null, null
            )?.use { c ->
                while (c.moveToNext()) have.add("${matchKey(c.getString(0) ?: "")}|${c.getLong(1)}|${c.getInt(2)}")
            }
        } catch (e: SecurityException) {
            return 0
        }
        var added = 0
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val whenMs = o.optLong("date", 0L).takeIf { it > 0L } ?: parseStamp(o.optString("when"))
            val key = "${matchKey(o.optString("number"))}|$whenMs|${o.optInt("type")}"
            if (key in have) continue
            val v = ContentValues()
            v.put(CallLog.Calls.NUMBER, o.optString("number"))
            v.put(CallLog.Calls.TYPE, o.optInt("type"))
            v.put(CallLog.Calls.DATE, whenMs)
            v.put(CallLog.Calls.DURATION, o.optLong("duration"))
            o.optString("name").takeIf { it.isNotBlank() }?.let { v.put(CallLog.Calls.CACHED_NAME, it) }
            v.put(CallLog.Calls.NEW, 0)
            try {
                ctx.contentResolver.insert(CallLog.Calls.CONTENT_URI, v)
                have.add(key)
                added++
            } catch (e: Exception) {
                // the call log refused this row: keep going with the others
            }
        }
        return added
    }

    private fun typeName(type: Int): String = when (type) {
        Phone.TYPE_MOBILE -> "CELL"
        Phone.TYPE_HOME -> "HOME"
        Phone.TYPE_WORK -> "WORK"
        else -> "VOICE"
    }

    private fun esc(s: String): String = s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\n", " ")
    private fun unesc(s: String): String = s.replace("\\;", ";").replace("\\,", ",").replace("\\\\", "\\")
}
