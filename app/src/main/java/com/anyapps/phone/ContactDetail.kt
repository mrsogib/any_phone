/*
 * File: ContactDetail.kt
 * WHAT: The contact info page: photo, name, every number (tap to call), where the contact is saved, then its notes.
 *       The ⋮ menu offers Edit, Share, Favourite, Copy to..., Move to... and Delete.
 * WHY:  [OWNER] tapping a contact opens its details, not a pop-up. [OWNER] layout asked for: photo, then name, then
 *       "category - number", then source, then notes, "not too cluttered, not too empty".
 * HOW:  the page is built in code. The basics (photo, name, numbers, source) show at once; the extra details (email, company,
 *       birthday, address, the contact's own note) are read in the background and added only if the contact has them, so a
 *       plain contact stays clean. Call notes (written after calls) come from NoteFiles.
 * TAGS: [OWNER] layout and menu. [COMMON] building screens in code.
 */
package com.anyapps.phone
// USES: Activity, Intent, PopupMenu, ScrollView

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView

class ContactDetailActivity : BaseActivity() {

    private var rawId = -1L
    private var shown: Person? = null
    private lateinit var holder: LinearLayout      // the whole page lives in here; rebuilt after an edit
    private var firstResume = true                 // the first resume follows onCreate, which already built the page

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        rawId = intent.getLongExtra("rawId", -1L)
        holder = LinearLayout(this)
        holder.orientation = LinearLayout.VERTICAL
        setContentView(holder)
        if (!show()) finish()
    }

    /** Coming back from the editor: read the contacts again so the page shows what was just saved. */
    override fun onResume() {
        super.onResume()
        if (firstResume) { firstResume = false; return }
        if (shown != null) {
            ContactsRepo.reload(applicationContext) {
                if (!isFinishing && !show()) finish()      // the contact was deleted or moved away
            }
        }
    }

    /** Builds the page for the current data. Returns false when the contact no longer exists. */
    private fun show(): Boolean {
        val p = ContactsRepo.visible().firstOrNull { it.rawId == rawId } ?: ContactsRepo.all.firstOrNull { it.rawId == rawId } ?: return false
        shown = p
        holder.removeAllViews()
        holder.addView(build(p), LinearLayout.LayoutParams(MP, MP))
        return true
    }

    private fun sectionLabel(text: String): TextView {
        val t = tv(text, 12f, Pal.dim, true)
        t.setPadding(0, dp(22), 0, dp(6))
        return t
    }

    private fun line(): View {
        val v = View(this)
        v.setBackgroundColor(Pal.line)
        return v
    }

    private fun build(p: Person): View {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Pal.bg)

        // Top bar: only the ⋮ menu, so the photo and name below get the space.
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL or Gravity.END
        bar.setPadding(dp(8), dp(8), dp(8), 0)
        val more = tv("\u22EE", 26f, Pal.text, true)
        more.setPadding(dp(14), dp(4), dp(14), dp(4))
        more.setOnClickListener { showMenu(it, p) }
        bar.addView(more, LinearLayout.LayoutParams(WP, WP))
        root.addView(bar, LinearLayout.LayoutParams(MP, WP))

        val body = LinearLayout(this)
        body.orientation = LinearLayout.VERTICAL
        body.setPadding(dp(22), dp(0), dp(22), dp(36))

        // 1. photo (the full-size one, or the coloured initials)
        val photo = AvatarView(this, 112)
        photo.bind(p.name, p.contactId, true)
        body.addView(photo, LinearLayout.LayoutParams(WP, WP).apply { gravity = Gravity.CENTER_HORIZONTAL })

        // 2. name, with a favourite star
        val name = tv(p.name + (if (p.starred) "  \u2605" else ""), 24f, Pal.text, true)
        name.gravity = Gravity.CENTER
        body.addView(name, LinearLayout.LayoutParams(MP, WP).apply { topMargin = dp(14) })
        val inGroups = Groups.namesFor(p.contactId)
        if (inGroups.isNotEmpty()) {
            val g = tv(inGroups.joinToString(", "), 13f, Pal.dim)
            g.gravity = Gravity.CENTER
            body.addView(g, LinearLayout.LayoutParams(MP, WP).apply { topMargin = dp(2) })
        }

        // 3. "category - number", one line each; tapping calls. A small handset on the right says so.
        body.addView(sectionLabel("PHONE"))
        for ((i, n) in p.numbers.withIndex()) {
            if (i > 0) body.addView(line(), LinearLayout.LayoutParams(MP, 1))
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(0, dp(13), 0, dp(13))
            val text = tv("${n.typeName()}  -  ${n.value}", 18f, Pal.text)
            row.addView(text, LinearLayout.LayoutParams(0, WP, 1f))
            val call = android.widget.ImageView(this)
            call.setImageDrawable(IconDrawable(Ic.PHONE, Pal.green))
            row.addView(call, LinearLayout.LayoutParams(dp(22), dp(22)))
            row.setOnClickListener { CallPlacer.call(this, n.value, null) { } }
            body.addView(row, LinearLayout.LayoutParams(MP, WP))
        }

        // 4. source: where this contact is saved
        body.addView(sectionLabel("SOURCE"))
        val src = ContactsRepo.sourceLine(p)
        body.addView(tv(src, 16f, Pal.text), LinearLayout.LayoutParams(MP, WP))

        // 5. the extras (read in the background) and the notes
        val extras = LinearLayout(this)
        extras.orientation = LinearLayout.VERTICAL
        body.addView(extras, LinearLayout.LayoutParams(MP, WP))

        // Notes: call notes written after calls with this contact (all its numbers), newest first.
        val callNotes = NoteFiles.text(p.primaryNumber)
        val notes = LinearLayout(this)
        notes.orientation = LinearLayout.VERTICAL
        body.addView(notes, LinearLayout.LayoutParams(MP, WP))
        if (callNotes.isNotBlank()) {
            notes.addView(sectionLabel("CALL NOTES"))
            notes.addView(tv(callNotes, 14f, Pal.text), LinearLayout.LayoutParams(MP, WP))
        }

        val rid = p.rawId
        Bg.run {
            val f = ContactStore.load(this, rid)
            Bg.main { if (!isFinishing && shown?.rawId == rid) addExtras(extras, f) }
        }

        val scroll = ScrollView(this)
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(MP, 0, 1f))
        return root
    }

    /** Adds email, company, birthday, address and the contact's own note, each only when it exists. */
    private fun addExtras(box: LinearLayout, f: ContactStore.Full) {
        fun add(title: String, value: String) {
            if (value.isBlank()) return
            box.addView(sectionLabel(title))
            box.addView(tv(value, 16f, Pal.text), LinearLayout.LayoutParams(MP, WP))
        }
        add("EMAIL", f.emails.joinToString("\n"))
        add("WORK", listOf(f.title, f.company).filter { it.isNotBlank() }.joinToString(", "))
        add("BIRTHDAY", f.birthday)
        add("ADDRESS", f.addresses.joinToString("\n\n"))
        add("NOTE", f.note)
    }

    private fun showMenu(anchor: View, p: Person) {
        val menu = PopupMenu(this, anchor)
        menu.menu.add(0, 1, 0, "Edit")
        menu.menu.add(0, 2, 1, "Share")
        menu.menu.add(0, 3, 2, if (p.starred) "Remove from favourites" else "Add to favourites")
        menu.menu.add(0, 4, 3, "Copy to...")
        menu.menu.add(0, 5, 4, "Move to...")
        menu.menu.add(0, 6, 5, "Delete")
        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> {
                    if (ContactsRepo.isMessenger(p.account)) {
                        toast("${p.source} contacts are managed by that app. Copy this contact to Phone to edit it.")
                    } else {
                        startActivity(Intent(this, ContactEditActivity::class.java).putExtra("rawId", p.rawId))
                    }
                }
                2 -> {
                    val text = p.name + "\n" + p.numbers.joinToString("\n") { it.value }
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share"))
                }
                3 -> {
                    ContactsRepo.setStarred(this, p.rawId, !p.starred)
                    toast("Updated")
                    finish()
                }
                4 -> ContactActions.transfer(this, listOf(p), false) { }
                5 -> ContactActions.transfer(this, listOf(p), true) { finish() }
                6 -> ContactActions.delete(this, listOf(p)) { finish() }
            }
            true
        }
        menu.show()
    }
}
