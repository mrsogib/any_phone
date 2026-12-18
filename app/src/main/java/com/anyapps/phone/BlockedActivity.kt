// File: BlockedActivity.kt
// WHAT: The screen where blocked numbers are added and removed.
// WHY:  Owner request: manage the block list inside the app.
// USES: Activity, AlertDialog, ArrayAdapter, EditText, ListView
package com.anyapps.phone

import android.app.Activity
import android.app.AlertDialog
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView

class BlockedActivity : BaseActivity() {
    private val shown = ArrayList<String>()
    private lateinit var adapter: ArrayAdapter<String>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Pal.bg)

        val title = tv("Blocked numbers", 22f, Pal.text, true)
        title.setPadding(dp(16), dp(16), dp(16), dp(4))
        root.addView(title, LinearLayout.LayoutParams(MP, WP))
        val note = tv("01XXXXXXXXX and +8801XXXXXXXXX count as the same number. Tap a number to unblock it.", 13f, Pal.dim)
        note.setPadding(dp(16), 0, dp(16), dp(8))
        root.addView(note, LinearLayout.LayoutParams(MP, WP))

        // Add row: a number box and an Add button.
        val addRow = LinearLayout(this)
        addRow.orientation = LinearLayout.HORIZONTAL
        addRow.setPadding(dp(16), 0, dp(8), dp(8))
        val input = EditText(this)
        input.inputType = InputType.TYPE_CLASS_PHONE
        input.hint = "Number to block"
        input.setTextColor(Pal.text)
        input.setHintTextColor(Pal.dim)
        addRow.addView(input, LinearLayout.LayoutParams(0, WP, 1f))
        val add = tv("Add", 16f, Pal.accent, true)
        add.setPadding(dp(16), dp(12), dp(16), dp(12))
        add.setOnClickListener {
            val n = input.text.toString().trim()
            if (n.isEmpty()) {
                toast("Type a number first")
            } else {
                Blocklist.add(n)
                input.setText("")
                reload()
            }
        }
        addRow.addView(add, LinearLayout.LayoutParams(WP, WP))
        root.addView(addRow, LinearLayout.LayoutParams(MP, WP))

        // The blocked numbers.
        adapter = object : ArrayAdapter<String>(this, 0, shown) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val t = tv(getItem(position).orEmpty(), 17f, Pal.text)
                t.setPadding(dp(16), dp(14), dp(16), dp(14))
                return t
            }
        }
        val list = ListView(this)
        list.adapter = adapter
        list.divider = ColorDrawable(Pal.line)
        list.dividerHeight = 1
        list.setOnItemClickListener { _, _, pos, _ ->
            val n = shown[pos]
            AlertDialog.Builder(this)
                .setTitle("Unblock $n?")
                .setPositiveButton("Unblock") { _, _ -> Blocklist.remove(n); reload() }
                .setNegativeButton("Cancel", null)
                .show()
        }
        root.addView(list, LinearLayout.LayoutParams(MP, 0, 1f))
        setContentView(root)
        reload()
    }

    private fun reload() {
        shown.clear()
        shown.addAll(Blocklist.all())
        adapter.notifyDataSetChanged()
    }
}
