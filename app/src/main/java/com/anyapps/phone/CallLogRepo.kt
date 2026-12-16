/*
 * File: CallLogRepo.kt
 * WHAT: Reads the phone's call history, filters it for the chosen Recent sub-tab, folds repeated calls,
 *       inserts the day headings and deletes selected entries.
 * WHY:  The Recent screen only wants a ready-to-show list. Doing the sorting and folding here keeps the
 *       screen code simple and lets it run on a background thread.
 * TAGS: [OWNER] sub-tab meanings, folding "Rahim (3)", day headings, delete several, SIM label per call.
 *       [COMMON] reading and deleting the call log.
 */
package com.anyapps.phone
// USES (platform APIs, no third-party libraries): CallLog, Context

import android.content.Context
import android.provider.CallLog

object CallLogRepo {

    /** One stored call, exactly as the phone has it. */
    class Raw(
        val id: Long,
        val number: String,
        val cachedName: String,
        val type: Int,
        val date: Long,
        val duration: Long,
        val accountId: String,
        val component: String
    )

    /** [COMMON] Newest first. Returns an empty list when the permission is missing. */
    fun read(ctx: Context): List<Raw> {
        val out = ArrayList<Raw>()
        try {
            ctx.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(
                    CallLog.Calls._ID, CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.TYPE,
                    CallLog.Calls.DATE, CallLog.Calls.DURATION,
                    CallLog.Calls.PHONE_ACCOUNT_ID, CallLog.Calls.PHONE_ACCOUNT_COMPONENT_NAME
                ),
                null, null, "${CallLog.Calls.DATE} DESC"
            )?.use { c ->
                while (c.moveToNext()) {
                    out.add(
                        Raw(
                            c.getLong(0), c.getString(1).orEmpty(), c.getString(2).orEmpty(), c.getInt(3),
                            c.getLong(4), c.getLong(5), c.getString(6).orEmpty(), c.getString(7).orEmpty()
                        )
                    )
                }
            }
        } catch (e: SecurityException) {
            // permission not granted yet
        }
        return out
    }

    /**
     * [OWNER] What each Recent sub-tab shows:
     *  Dialed    = every call I made
     *  Connected = calls I made that the other person answered (talk time above zero)
     *  Received  = calls I received
     *  Missed    = calls I missed
     *  Rejected  = calls I declined
     *  All       = everything, including blocked and voicemail entries
     */
    private fun accept(tab: Int, r: Raw): Boolean = when (tab) {
        RecentTab.DIALED -> r.type == CallLog.Calls.OUTGOING_TYPE
        RecentTab.CONNECTED -> r.type == CallLog.Calls.OUTGOING_TYPE && r.duration > 0
        RecentTab.RECEIVED -> r.type == CallLog.Calls.INCOMING_TYPE
        RecentTab.MISSED -> r.type == CallLog.Calls.MISSED_TYPE
        RecentTab.REJECTED -> r.type == CallLog.Calls.REJECTED_TYPE
        else -> true
    }

    private class Group(val first: Raw, val key: String) {
        val legs = ArrayList<Raw>()
    }

    /**
     * Builds the Recent list: day headings and lots.
     * A call joins the lot before it only when all of these match:
     * - the same SIM (a call through another SIM never joins, even right after),
     * - the same direction (dialled or received),
     * - the same other number (sender and receiver match),
     * - the same day (a new day starts a new heading and a new lot).
     */
    fun build(ctx: Context, raws: List<Raw>, tab: Int, query: String): List<Any> {
        val q = query.trim().lowercase()
        val sims = Sims.snapshot(ctx)
        val groups = ArrayList<Group>()
        for (r in raws) {
            if (!accept(tab, r)) continue
            // DECISION: with "Show blocked calls in Recent" off, blocked calls are left out of the list completely.
            if (!Prefs.blockShowRecent && isBlockedCall(r)) continue
            if (q.isNotEmpty()) {
                val nm = (ContactsRepo.personFor(r.number)?.name ?: r.cachedName).lowercase()
                if (!nm.contains(q) && !r.number.contains(q)) continue
            }
            val key = lotKey(r)
            val last = groups.lastOrNull()
            if (last != null && last.key == key && Fmt.dayStart(last.first.date) == Fmt.dayStart(r.date)) {
                last.legs.add(r)
            } else {
                groups.add(Group(r, key).also { it.legs.add(r) })
            }
        }

        val out = ArrayList<Any>()
        var lastDay = Long.MIN_VALUE
        for (g in groups) {
            val r = g.first
            val day = Fmt.dayStart(r.date)
            if (day != lastDay) {
                out.add(DayHeader(Fmt.day(r.date)))
                lastDay = day
            }
            val person = ContactsRepo.personFor(r.number)
            val name = person?.name ?: r.cachedName.ifBlank { r.number.ifBlank { "Unknown" } }
            val legs = g.legs.map { CallLeg(it.id, it.date, it.duration, it.type) }
            out.add(CallRow(legs, r.number, name, person?.contactId ?: 0L, sims.label(r.accountId, r.component), isBlockedCall(r)))
        }
        return out
    }

    /** Sender and receiver as one key: the SIM, the direction, and the other number. */
    // DECISION: a "lot" is only consecutive calls with the same SIM, direction and other number (owner rule).
    // Why: calls through different SIMs are different conversations even when they come one after another.
    /**
     * DECISION: a call counts as "blocked" when its number is blocked and nobody answered it (rejected, missed, or
     * type 6 = blocked on newer phones). An answered call from a number blocked later is not marked.
     */
    private fun isBlockedCall(r: Raw): Boolean =
        (r.type == CallLog.Calls.REJECTED_TYPE || r.type == CallLog.Calls.MISSED_TYPE || r.type == 6) && Blocklist.isBlocked(r.number)

    private fun lotKey(r: Raw): String {
        if (r.number.isBlank()) return "private|${r.id}"   // a private number never clusters
        val sim = "${r.accountId}|${r.component}"
        val dir = if (r.type == CallLog.Calls.OUTGOING_TYPE) "out" else "in"
        return "$sim|$dir|${matchKey(r.number)}"
    }

    /** [OWNER] "Select several, then delete". [COMMON] deleting needs the call-log write permission. */
    fun delete(ctx: Context, ids: List<Long>): Int {
        var n = 0
        try {
            for (chunk in ids.chunked(400)) {
                n += ctx.contentResolver.delete(
                    CallLog.Calls.CONTENT_URI,
                    "${CallLog.Calls._ID} IN (${chunk.joinToString(",")})",
                    null
                )
            }
        } catch (e: SecurityException) {
            // not allowed: nothing deleted
        }
        return n
    }
}
