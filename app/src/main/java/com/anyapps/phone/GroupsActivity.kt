// File: GroupsActivity.kt
// WHAT: The screen where groups are made, renamed, deleted and filled with contacts (Settings > Groups).
// WHY:  Owner request: groups are grabbed totally in Settings.
// USES: Activity, AlertDialog, EditText
package com.anyapps.phone

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView

class GroupsActivity : BaseActivity() {
    private lateinit var listBox: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Pal.bg)

        val title = tv("Groups", 22f, Pal.text, true)
        title.setPadding(dp(16), dp(16), dp(16), dp(4))
        root.addView(title, LinearLayout.LayoutParams(MP, WP))
        val note = tv("Groups stay inside Any Phone. A contact's groups show as a tag on its row and on its detail page.", 13f, Pal.dim)
        note.setPadding(dp(16), 0, dp(16), dp(8))
        root.addView(note, LinearLayout.LayoutParams(MP, WP))
        val add = tv("New group", 16f, Pal.accent, true)
        add.setPadding(dp(16), dp(12), dp(16), dp(12))
        add.setOnClickListener { newGroup() }
        root.addView(add, LinearLayout.LayoutParams(MP, WP))

        listBox = LinearLayout(this)
        listBox.orientation = LinearLayout.VERTICAL
        val scroll = ScrollView(this)
        scroll.addView(listBox)
        root.addView(scroll, LinearLayout.LayoutParams(MP, 0, 1f))
        setContentView(root)
        reload()
    }

    private fun reload() {
        listBox.removeAllViews()
        val names = Groups.names()
        if (names.isEmpty()) {
            val empty = tv("No groups yet", 15f, Pal.dim)
            empty.setPadding(dp(16), dp(12), dp(16), dp(12))
            listBox.addView(empty, LinearLayout.LayoutParams(MP, WP))
        }
        for (n in names) {
            val row = tv("$n  (${Groups.members(n).size})", 17f, Pal.text)
            row.setPadding(dp(16), dp(14), dp(16), dp(14))
            row.setOnClickListener { menu(n) }
            listBox.addView(row, LinearLayout.LayoutParams(MP, WP))
            listBox.addView(View(this).apply { setBackgroundColor(Pal.line) }, LinearLayout.LayoutParams(MP, 1))
        }
    }

    private fun askName(title: String, start: String, done: (String) -> Unit) {
        val input = EditText(this)
        input.inputType = InputType.TYPE_CLASS_TEXT
        input.setText(start)
        AlertDialog.Builder(this).setTitle(title).setView(input)
            .setPositiveButton("Save") { _, _ -> done(input.text.toString()) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun newGroup() = askName("New group", "") { n ->
        if (!Groups.add(n)) toast("Type a name that is not used yet")
        reload()
    }

    private fun menu(name: String) {
        AlertDialog.Builder(this).setTitle(name)
            .setItems(arrayOf("Choose members", "Rename", "Delete")) { _, i ->
                when (i) {
                    0 -> pickMembers(name)
                    1 -> askName("Rename group", name) { n ->
                        if (!Groups.rename(name, n)) toast("That name is not available")
                        reload()
                    }
                    2 -> AlertDialog.Builder(this).setTitle("Delete $name?")
                        .setPositiveButton("Delete") { _, _ -> Groups.delete(name); reload() }
                        .setNegativeButton("Cancel", null).show()
                }
            }.show()
    }

    /** A checklist of every named contact; the ticked ones are the members. */
    private fun pickMembers(name: String) {
        val people = ContactsRepo.visible()
            .filter { it.first.isNotBlank() || it.last.isNotBlank() || it.display.isNotBlank() }
            .sortedBy { it.name.lowercase() }
        val current = Groups.members(name)
        val checked = BooleanArray(people.size) { people[it].contactId in current }
        AlertDialog.Builder(this).setTitle(name)
            .setMultiChoiceItems(people.map { it.name }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton("Save") { _, _ ->
                Groups.setMembers(name, people.indices.filter { checked[it] }.map { people[it].contactId }.toSet())
                reload()
            }
            .setNegativeButton("Cancel", null).show()
    }
}
