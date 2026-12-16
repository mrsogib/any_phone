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

    /** Writes contacts.vcf (every source) and calls.json. Returns a message to show. */
    fun backup(ctx: Context): String {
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

        val calls = JSONArray()
        try {
            ctx.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION, CallLog.Calls.CACHED_NAME),
                null, null, "${CallLog.Calls.DATE} ASC"
            )?.use { c ->
                while (c.moveToNext()) {
                    calls.put(
                        JSONObject()
                            .put("number", c.getString(0) ?: "")
                            .put("type", c.getInt(1))
                            .put("date", c.getLong(2))
                            .put("duration", c.getLong(3))
                            .put("name", c.getString(4) ?: "")
                    )
                }
            }
        } catch (e: SecurityException) {
            return "Allow call log permission first"
        }
        File(dir, JSON).writeText(JSONObject().put("version", 1).put("calls", calls).toString())
        return "Saved ${people.size} contacts and ${calls.length()} calls in ${dir.path}"
    }

    // ---- restore (merge) ----------------------------------------------------------------------

    /**
     * DECISION: restore only ADDS what is missing. A contact is skipped when any of its numbers is already on the
     * phone (01XXXXXXXXX and +8801XXXXXXXXX count as the same). A call is skipped when the same number, time and
     * type is already in the call log. New contacts are saved on the phone itself (no account).
     */
    fun restore(ctx: Context): String {
        val dir = folder(ctx)
        val vcf = File(dir, VCF)
        val json = File(dir, JSON)
        if (!vcf.exists() && !json.exists()) return "No backup found in ${dir.path}"
        var added = 0
        var skipped = 0
        if (vcf.exists()) {
            val r = restoreContacts(ctx, vcf.readText())
            added = r.first
            skipped = r.second
        }
        val calls = if (json.exists()) restoreCalls(ctx, json.readText()) else 0
        ContactsRepo.reload(ctx) { }
        return "Restored $added new contacts ($skipped were already there) and $calls calls"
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
            val key = "${matchKey(o.optString("number"))}|${o.optLong("date")}|${o.optInt("type")}"
            if (key in have) continue
            val v = ContentValues()
            v.put(CallLog.Calls.NUMBER, o.optString("number"))
            v.put(CallLog.Calls.TYPE, o.optInt("type"))
            v.put(CallLog.Calls.DATE, o.optLong("date"))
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
