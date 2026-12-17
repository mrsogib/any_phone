// File: ContactDetail.kt
// WHAT: The contact detail screen: name, source app, every number (tap to call), and a ⋮ menu.
// WHY:  Owner request: tapping a contact opens its details, not a pop-up.
// USES: Activity, ContentUris, Intent, ContactsContract, PopupMenu, ScrollView
package com.anyapps.phone

import android.app.Activity
import android.content.ContentUris
import android.content.Intent
import android.os.Bundle
import android.provider.ContactsContract
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.Toast

class ContactDetailActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val rawId = intent.getLongExtra("rawId", -1L)
        val p = ContactsRepo.visible().firstOrNull { it.rawId == rawId }
        if (p == null) {
            finish()
            return
        }
        setContentView(build(p))
    }

    private fun build(p: Person): View {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Pal.bg)

        // Top bar: the name, then the ⋮ menu on the right.
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(dp(16), dp(12), dp(8), dp(12))
        bar.addView(tv(p.name, 20f, Pal.text, true), LinearLayout.LayoutParams(0, WP, 1f))
        val more = tv("\u22EE", 26f, Pal.text, true)
        more.setPadding(dp(12), 0, dp(12), 0)
        more.setOnClickListener { showMenu(it, p) }
        bar.addView(more, LinearLayout.LayoutParams(WP, WP))
        root.addView(bar, LinearLayout.LayoutParams(MP, WP))

        // Body: first-name initial in the circle, the source app, then each number.
        val body = LinearLayout(this)
        body.orientation = LinearLayout.VERTICAL
        body.setPadding(dp(16), dp(8), dp(16), dp(16))
        val initial = tv(initialsOf(p.name), 36f, Pal.accent, true)
        initial.gravity = Gravity.CENTER
        body.addView(initial, LinearLayout.LayoutParams(MP, WP))
        val source = tv("Saved in: " + p.accountName.ifBlank { "Phone" }, 13f, Pal.dim)
        body.addView(source, LinearLayout.LayoutParams(MP, WP).apply { topMargin = dp(8) })
        // DECISION: the favourite mark and the groups are shown on the detail page (Recent rows do not show them).
        val extra = ArrayList<String>()
        if (p.starred) extra.add("\u2605 Favourite")
        val inGroups = Groups.namesFor(p.contactId)
        if (inGroups.isNotEmpty()) extra.add("Groups: " + inGroups.joinToString(", "))
        if (extra.isNotEmpty()) body.addView(tv(extra.joinToString("\n"), 14f, Pal.dim), LinearLayout.LayoutParams(MP, WP).apply { topMargin = dp(4) })
        for (n in p.numbers) {
            val row = tv(n.value, 18f, Pal.text)
            row.setPadding(0, dp(14), 0, dp(14))
            row.setOnClickListener { CallPlacer.call(this, n.value, null) { } }
            body.addView(row, LinearLayout.LayoutParams(MP, WP))
            body.addView(View(this).apply { setBackgroundColor(Pal.line) }, LinearLayout.LayoutParams(MP, 1))
        }
        val scroll = ScrollView(this)
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(MP, 0, 1f))
        return root
    }

    private fun showMenu(anchor: View, p: Person) {
        val menu = PopupMenu(this, anchor)
        menu.menu.add(0, 1, 0, "Edit")
        menu.menu.add(0, 2, 1, "Share")
        menu.menu.add(0, 3, 2, if (p.starred) "Remove from favourites" else "Add to favourites")
        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> startActivity(Intent(Intent.ACTION_EDIT)
                    .setData(ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, p.contactId)))
                2 -> {
                    val text = p.name + "\n" + p.numbers.joinToString("\n") { it.value }
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share"))
                }
                3 -> {
                    ContactsRepo.setStarred(this, p.rawId, !p.starred)
                    Toast.makeText(this, "Updated", Toast.LENGTH_SHORT).show()
                    finish()
                }
            }
            true
        }
        menu.show()
    }
}
