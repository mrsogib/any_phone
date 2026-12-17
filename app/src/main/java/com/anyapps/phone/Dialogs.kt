/*
 * File: Dialogs.kt
 * WHAT: The small pop-up windows used around the app: a one-choice list, the sub-tab switch/order editor,
 *       the "show contacts from" source filter, the SIM numbers list and the call-note box.
 * WHY:  Several screens need the same dialogs (for example the source filter opens from both the Contacts header
 *       and Settings; the note box from Recent and from the call screen), so they live in one place.
 * TAGS: [OWNER] sub-tab on/off and order, source filter, SIM number typing, notes.
 */
package com.anyapps.phone
// USES (platform APIs, no third-party libraries): Activity, AlertDialog, CheckBox, Collections, EditText, Gravity, InputType, LinearLayout, ScrollView, TextView

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.view.Gravity
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Collections

object Dialogs {

    /** A simple pick-one list. [checked] is the currently selected index (or -1). */
    fun choose(act: Activity, title: String, items: List<String>, checked: Int, onPick: (Int) -> Unit) {
        AlertDialog.Builder(act)
            .setTitle(title)
            .setSingleChoiceItems(items.toTypedArray(), checked) { d, i ->
                onPick(i)
                d.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /**
     * [OWNER] Switch each sub-tab on or off and move it up or down.
     * The list keeps every tab; Prefs makes sure at least one stays on.
     */
    fun orderEditor(
        act: Activity,
        title: String,
        names: Map<Int, String>,
        start: List<Pair<Int, Boolean>>,
        onSave: (List<Pair<Int, Boolean>>) -> Unit
    ) {
        val state = start.toMutableList()
        val box = LinearLayout(act)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(act.dp(16), act.dp(8), act.dp(16), act.dp(8))

        fun arrow(label: String, onClick: () -> Unit): TextView {
            val t = act.tv(label, 20f, Pal.accent, true)
            t.setPadding(act.dp(14), act.dp(8), act.dp(14), act.dp(8))
            t.setOnClickListener { onClick() }
            return t
        }

        fun render() {
            box.removeAllViews()
            for (i in state.indices) {
                val id = state[i].first
                val row = LinearLayout(act)
                row.orientation = LinearLayout.HORIZONTAL
                row.gravity = Gravity.CENTER_VERTICAL
                val cb = CheckBox(act)
                cb.text = names[id] ?: "Tab"
                cb.isChecked = state[i].second
                cb.setOnCheckedChangeListener { _, v -> state[i] = id to v }
                row.addView(cb, LinearLayout.LayoutParams(0, WP, 1f))
                row.addView(arrow("\u25B2") {
                    if (i > 0) {
                        Collections.swap(state, i, i - 1)
                        render()
                    }
                })
                row.addView(arrow("\u25BC") {
                    if (i < state.size - 1) {
                        Collections.swap(state, i, i + 1)
                        render()
                    }
                })
                box.addView(row, LinearLayout.LayoutParams(MP, WP))
            }
        }
        render()

        val scroll = ScrollView(act)
        scroll.addView(box)
        AlertDialog.Builder(act)
            .setTitle(title)
            .setView(scroll)
            .setPositiveButton("Save") { _, _ -> onSave(state.toList()) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** [OWNER] "Show contacts from": tick the sources whose contacts should appear. */
    fun sources(act: Activity, onDone: () -> Unit) {
        val srcs = ContactsRepo.sources()
        if (srcs.isEmpty()) {
            act.toast("No contacts loaded yet")
            return
        }
        val hidden = Prefs.hiddenSources
        val checked = BooleanArray(srcs.size) { srcs[it].type !in hidden }
        val labels = srcs.map { "${it.label}  (${it.count})" }.toTypedArray()
        AlertDialog.Builder(act)
            .setTitle("Show contacts from")
            .setMultiChoiceItems(labels, checked) { _, i, on -> checked[i] = on }
            .setPositiveButton("Save") { _, _ ->
                // keep earlier choices for sources that have no contacts right now
                val shown = srcs.map { it.type }.toSet()
                val newHidden = hidden.filter { it !in shown }.toMutableSet()
                for (i in srcs.indices) if (!checked[i]) newHidden.add(srcs[i].type)
                Prefs.hiddenSources = newHidden
                onDone()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** [OWNER] SIM numbers the phone did not reveal can be typed here. */
    fun simNumbers(act: Activity) {
        val entries = Sims.entries(act)
        if (entries.isEmpty()) {
            act.toast("No SIM has been seen yet. Place or receive a call first.")
            return
        }
        val labels = entries.map { e ->
            val num = if (e.number.isBlank()) "number unknown" else e.number
            "SIM ${e.slot} \u00B7 $num" + (if (e.active) "  (in phone)" else "  (removed)")
        }.toTypedArray()
        AlertDialog.Builder(act)
            .setTitle("SIM numbers")
            .setItems(labels) { _, i -> askNumber(act, entries[i]) }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun askNumber(act: Activity, e: Sims.Entry) {
        val input = EditText(act)
        input.inputType = InputType.TYPE_CLASS_PHONE
        input.setText(e.user)
        input.hint = if (e.auto.isNotBlank()) "Detected: ${e.auto}" else "Type this SIM's phone number"
        val pad = act.dp(20)
        input.setPadding(pad, act.dp(12), pad, act.dp(12))
        AlertDialog.Builder(act)
            .setTitle("SIM ${e.slot} number")
            .setView(input)
            .setPositiveButton("Save") { _, _ -> Sims.setUserNumber(e.key, input.text.toString()) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** [OWNER] Note for one call, matched by number and call time. Saving an empty text removes the note. */
    /**
     * Asks for the phone number of a SIM that is new in the phone, when it could not be read automatically. The dialog
     * appears once per SIM; saving stores the number, "Not now" leaves it unknown (the app then shows "Removed SIM"
     * labels without a number for that SIM's old calls).
     */
    fun askSimNumbers(act: Activity) {
        val need = Sims.needNumber(act)
        if (need.isEmpty()) return
        val box = android.widget.LinearLayout(act)
        box.orientation = android.widget.LinearLayout.VERTICAL
        box.setPadding(act.dp(20), act.dp(8), act.dp(20), act.dp(8))
        val inputs = ArrayList<Pair<Sims.Entry, EditText>>()
        for (e in need) {
            val label = android.widget.TextView(act)
            label.text = "SIM ${e.slot}: the phone did not tell the number"
            box.addView(label)
            val input = EditText(act)
            input.inputType = android.text.InputType.TYPE_CLASS_PHONE
            input.hint = "Phone number of this SIM"
            box.addView(input)
            inputs.add(e to input)
        }
        val keys = need.map { it.key }
        AlertDialog.Builder(act)
            .setTitle("New SIM detected")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                for ((e, input) in inputs) {
                    val n = input.text.toString().trim()
                    if (n.isNotEmpty()) Sims.setUserNumber(e.key, n)
                }
                Sims.markAsked(keys)
            }
            .setNegativeButton("Not now") { _, _ -> Sims.markAsked(keys) }
            .setOnCancelListener { Sims.markAsked(keys) }
            .show()
    }

    /** Shows every note of the contact (all its numbers together), as it is written in the notes file. */
    fun seeNotes(act: Activity, number: String) {
        val t = NoteFiles.text(number)
        val body = android.widget.TextView(act)
        body.text = if (t.isBlank()) "No notes yet" else t
        body.textSize = 15f
        body.setPadding(act.dp(20), act.dp(12), act.dp(20), act.dp(12))
        val scroll = android.widget.ScrollView(act)
        scroll.addView(body)
        AlertDialog.Builder(act).setTitle("Notes").setView(scroll).setPositiveButton("Close", null).show()
    }

    fun note(act: Activity, number: String, whenMs: Long) {
        val input = EditText(act)
        input.setText(CallNotes.find(number, whenMs))
        input.minLines = 3
        input.gravity = Gravity.TOP or Gravity.START
        val pad = act.dp(20)
        input.setPadding(pad, act.dp(12), pad, act.dp(12))
        AlertDialog.Builder(act)
            .setTitle("Call note")
            .setView(input)
            .setPositiveButton("Save") { _, _ -> CallNotes.save(number, whenMs, input.text.toString()) }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
