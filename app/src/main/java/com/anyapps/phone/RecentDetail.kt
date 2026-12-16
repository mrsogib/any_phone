// File: RecentDetail.kt
// WHAT: The call detail screen for one Recent entry (a lot): every call in it, newest first, with its
//       time, duration, type and SIM, and a Call button at the top.
// WHY:  Owner request: tapping a Recent entry shows its history, and the list itself stays one line per lot.
// USES: Activity, Bundle, CallLog, View, LinearLayout, ScrollView
package com.anyapps.phone

import android.app.Activity
import android.os.Bundle
import android.provider.CallLog
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView

// The row the user tapped, handed from the Recent list to this screen.
object RecentStore {
    var row: CallRow? = null
}

class RecentDetailActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val r = RecentStore.row
        if (r == null) {
            finish()
            return
        }
        setContentView(build(r))
    }

    private fun build(r: CallRow): View {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Pal.bg)

        // Header: who, the number, the SIM, and a Call button.
        val head = LinearLayout(this)
        head.orientation = LinearLayout.VERTICAL
        head.setPadding(dp(16), dp(16), dp(16), dp(12))
        head.addView(tv(r.name, 22f, Pal.text, true), LinearLayout.LayoutParams(MP, WP))
        head.addView(tv(r.numberShown + if (r.sim.isEmpty()) "" else "  \u00B7  " + r.sim, 14f, Pal.dim),
            LinearLayout.LayoutParams(MP, WP).apply { topMargin = dp(4) })
        val call = tv("Call " + r.numberShown, 16f, Pal.green, true)
        call.setPadding(0, dp(12), 0, 0)
        call.setOnClickListener { CallPlacer.call(this, r.number, null) { } }
        head.addView(call, LinearLayout.LayoutParams(MP, WP))
        // DECISION: block or unblock the number right from its call history (owner request: blocking is a switch).
        if (r.number.isNotBlank()) {
            val block = tv(if (Blocklist.contains(r.number)) "Unblock this number" else "Block this number", 14f, 0xFFD64545.toInt(), true)
            block.setPadding(0, dp(12), 0, 0)
            block.setOnClickListener {
                if (Blocklist.contains(r.number)) Blocklist.remove(r.number) else Blocklist.add(r.number)
                block.text = if (Blocklist.contains(r.number)) "Unblock this number" else "Block this number"
            }
            head.addView(block, LinearLayout.LayoutParams(MP, WP))
        }
        root.addView(head, LinearLayout.LayoutParams(MP, WP))

        // The calls in this lot, newest first, with a day heading whenever the date changes.
        val body = LinearLayout(this)
        body.orientation = LinearLayout.VERTICAL
        body.setPadding(dp(16), 0, dp(16), dp(16))
        var lastDay = Long.MIN_VALUE
        for (leg in r.legs) {
            val day = Fmt.dayStart(leg.date)
            if (day != lastDay) {
                body.addView(tv(Fmt.day(leg.date), 13f, Pal.accent, true),
                    LinearLayout.LayoutParams(MP, WP).apply { topMargin = dp(12); bottomMargin = dp(4) })
                lastDay = day
            }
            val line = LinearLayout(this)
            line.orientation = LinearLayout.HORIZONTAL
            line.gravity = Gravity.CENTER_VERTICAL
            line.setPadding(0, dp(10), 0, dp(10))
            line.addView(tv(Fmt.time(leg.date) + "  \u00B7  " + typeName(leg.type), 16f, Pal.text),
                LinearLayout.LayoutParams(0, WP, 1f))
            line.addView(tv(Fmt.duration(leg.duration), 16f, Pal.dim), LinearLayout.LayoutParams(WP, WP))
            body.addView(line, LinearLayout.LayoutParams(MP, WP))
            body.addView(View(this).apply { setBackgroundColor(Pal.line) }, LinearLayout.LayoutParams(MP, 1))
        }

        val scroll = ScrollView(this)
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(MP, 0, 1f))
        return root
    }

    // DECISION: the call type names match the Recent tabs (Dialed, Received, Missed, Rejected).
    private fun typeName(type: Int): String = when (type) {
        CallLog.Calls.INCOMING_TYPE -> "Received"
        CallLog.Calls.OUTGOING_TYPE -> "Dialed"
        CallLog.Calls.MISSED_TYPE -> "Missed"
        CallLog.Calls.REJECTED_TYPE -> "Rejected"
        else -> "Other"
    }
}
