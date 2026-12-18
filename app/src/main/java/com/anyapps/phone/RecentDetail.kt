// File: RecentDetail.kt
// WHAT: The call history screen of a Recent entry: every call with that contact (all its numbers), newest first, grouped
//       under day headings (Today, Yesterday, a date) like the Recent list, plus the actions: Add to contacts / Edit contact,
//       See notes, Edit notes.
// WHY:  Owner request: the history shows the total call history, not one day and not only the consecutive calls.
//       [OWNER] second round: group the list date-wise, as Recent does. The heading text comes from Fmt.day, the same
//       function Recent uses, so both screens always agree on what "Today" means.
// USES: Activity, CallLog, ContactsContract, SimpleDateFormat
package com.anyapps.phone

import android.content.Intent
import android.os.Bundle
import android.provider.CallLog
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import java.text.SimpleDateFormat
import java.util.Locale

// The row the user tapped, handed from the Recent list to this screen.
object RecentStore {
    var row: CallRow? = null
}

class RecentDetailActivity : BaseActivity() {
    private class Item(val number: String, val type: Int, val date: Long, val duration: Long, val sim: String)

    // Only the time: the day is in the heading above. Locale and the 12/24-hour habit of the phone come from the system.
    private val stamp = SimpleDateFormat("h:mm a", Locale.getDefault())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val r = RecentStore.row
        if (r == null) {
            finish()
            return
        }
        setContentView(build(r))
    }

    /**
     * DECISION: the history is every call of the contact, across all its numbers and all SIMs, newest first, in one list
     * (owner request). A number that is not a contact shows the calls of that number. A private number has no way to
     * be matched, so it shows only the calls of the tapped entry.
     */
    private fun history(r: CallRow): List<Item> {
        val person = ContactsRepo.personFor(r.number)
        val keys = if (person != null) person.numbers.map { matchKey(it.value) }.filter { it.isNotEmpty() }.toSet() else setOf(matchKey(r.number))
        val out = ArrayList<Item>()
        if (r.number.isNotBlank()) {
            try {
                val sims = Sims.snapshot(this)
                contentResolver.query(
                    CallLog.Calls.CONTENT_URI,
                    arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION,
                        CallLog.Calls.PHONE_ACCOUNT_ID, CallLog.Calls.PHONE_ACCOUNT_COMPONENT_NAME),
                    null, null, "${CallLog.Calls.DATE} DESC"
                )?.use { c ->
                    while (c.moveToNext()) {
                        val n = c.getString(0) ?: ""
                        if (matchKey(n) !in keys) continue
                        out.add(Item(n, c.getInt(1), c.getLong(2), c.getLong(3), sims.label(c.getString(4) ?: "", c.getString(5) ?: "")))
                    }
                }
            } catch (e: SecurityException) {
                // no call-log permission: fall back to the calls of the tapped entry below
            }
        }
        if (out.isEmpty()) for (leg in r.legs) out.add(Item(r.number, leg.type, leg.date, leg.duration, r.sim))
        return out
    }

    private fun build(r: CallRow): View {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Pal.bg)

        // Header: who, the number, the favourite mark and groups, and the actions.
        val person = ContactsRepo.personFor(r.number)
        val head = LinearLayout(this)
        head.orientation = LinearLayout.VERTICAL
        head.setPadding(dp(16), dp(16), dp(16), dp(12))
        head.addView(tv(r.name, 22f, Pal.text), LinearLayout.LayoutParams(MP, WP))
        head.addView(tv(r.numberShown, 14f, Pal.dim), LinearLayout.LayoutParams(MP, WP).apply { topMargin = dp(4) })
        // DECISION: the favourite mark and groups show here, on the detail page, and not on Recent rows (owner request).
        if (person != null) {
            val extra = ArrayList<String>()
            if (person.starred) extra.add("\u2605 Favourite")
            val g = Groups.namesFor(person.contactId)
            if (g.isNotEmpty()) extra.add("Groups: " + g.joinToString(", "))
            if (extra.isNotEmpty()) head.addView(tv(extra.joinToString("   "), 14f, Pal.dim), LinearLayout.LayoutParams(MP, WP).apply { topMargin = dp(4) })
        }
        // DECISION (owner list): no Call and no Block here. The actions are: Add to contacts or Edit contact,
        // See notes, and Edit notes (the note of this call).
        fun action(label: String, onClick: () -> Unit) {
            val t = tv(label, 15f, Pal.accent, true)
            t.setPadding(0, dp(12), 0, 0)
            t.setOnClickListener { onClick() }
            head.addView(t, LinearLayout.LayoutParams(MP, WP))
        }
        if (person != null) {
            action("Edit contact") {
                if (ContactsRepo.isMessenger(person.account)) {
                    toast("${person.source} contacts are managed by that app. Copy this contact to Phone to edit it.")
                } else {
                    startActivity(Intent(this, ContactEditActivity::class.java).putExtra("rawId", person.rawId))
                }
            }
        } else if (r.number.isNotBlank()) {
            action("Add to contacts") {
                startActivity(Intent(this, ContactEditActivity::class.java).putExtra("number", r.number))
            }
        }
        action("See notes") { Dialogs.seeNotes(this, r.number) }
        action("Edit notes") { Dialogs.note(this, r.number, r.date) }
        root.addView(head, LinearLayout.LayoutParams(MP, WP))

        // The whole call history, one line per call: icon, date and time, duration, SIM.
        val items = history(r)
        val severalNumbers = items.map { matchKey(it.number) }.toSet().size > 1
        val body = LinearLayout(this)
        body.orientation = LinearLayout.VERTICAL
        body.setPadding(dp(16), 0, dp(16), dp(16))
        var lastDay = ""
        for (it in items) {
            val day = Fmt.day(it.date)
            if (day != lastDay) {                       // a new day starts: put its heading first
                lastDay = day
                val h = tv(day, 13f, Pal.dim, true)
                h.setPadding(0, dp(16), 0, dp(2))
                body.addView(h, LinearLayout.LayoutParams(MP, WP))
            }
            val line = LinearLayout(this)
            line.orientation = LinearLayout.HORIZONTAL
            line.gravity = Gravity.CENTER_VERTICAL
            line.setPadding(0, dp(10), 0, dp(10))

            val kind = when (it.type) {
                CallLog.Calls.OUTGOING_TYPE -> Ic.DIALED
                CallLog.Calls.INCOMING_TYPE -> Ic.RECEIVED
                CallLog.Calls.MISSED_TYPE -> Ic.MISSED
                else -> Ic.REJECTED
            }
            val icon = ImageView(this)
            icon.setImageDrawable(IconDrawable(kind, if (it.type == CallLog.Calls.MISSED_TYPE) 0xFFD64545.toInt() else Pal.dim))
            line.addView(icon, LinearLayout.LayoutParams(dp(22), dp(22)).apply { rightMargin = dp(12) })

            val col = LinearLayout(this)
            col.orientation = LinearLayout.VERTICAL
            col.addView(tv(stamp.format(it.date), 16f, Pal.text))
            if (severalNumbers) col.addView(tv(it.number.ifBlank { "Private number" }, 13f, Pal.dim))
            line.addView(col, LinearLayout.LayoutParams(0, WP, 1f))

            line.addView(tv(Fmt.duration(it.duration), 15f, Pal.dim), LinearLayout.LayoutParams(WP, WP).apply { rightMargin = dp(10) })

            val slot = when (it.sim) { "SIM 1" -> 1; "SIM 2" -> 2; else -> 0 }
            if (slot > 0) {
                val badge = ImageView(this)
                badge.setImageDrawable(simBadge(this, slot))
                line.addView(badge, LinearLayout.LayoutParams(dp(15), dp(19)))
            } else if (it.sim.isNotEmpty()) {
                line.addView(tv(it.sim, 12f, Pal.dim), LinearLayout.LayoutParams(WP, WP))
            }
            body.addView(line, LinearLayout.LayoutParams(MP, WP))
            body.addView(View(this).apply { setBackgroundColor(Pal.line) }, LinearLayout.LayoutParams(MP, 1))
        }
        val scroll = ScrollView(this)
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(MP, 0, 1f))
        return root
    }
}
