/*
 * File: ContactEdit.kt
 * WHAT: Any Phone's own contact editor: photo, first / last name, several numbers (each with a type), emails, company and
 *       job title, addresses, birthday and a note. Used for "New contact", "Add to contacts" and "Edit contact".
 * WHY:  - [OWNER] Editing was handed to the phone's contacts app, and that crashed. This screen needs no other app.
 *       - [OWNER] There is NO source choice here. A new contact is saved on the phone itself; moving or copying a contact
 *         to another source is done from the Contacts list (select several) or the contact page (see ContactActions).
 * HOW:  the screen is built in code (like every screen of the app). Number and email rows are added and removed as the owner
 *       taps; Save collects them into ContactStore.Full and ContactStore.save() writes them in one batch on a background
 *       thread, so a failure leaves the old contact untouched.
 * INTENT EXTRAS: "rawId" (Long) = edit this entry; "number" (String) = start a new contact with this number.
 * TAGS: [OWNER] the editor and its fields. [COMMON] building screens in code.
 */
package com.anyapps.phone
// USES: Activity, Intent (image picker), ScrollView, EditText, AlertDialog, ContactStore

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class ContactEditActivity : BaseActivity() {

    /** One editable number line: its type and the box holding the digits. */
    private class NumRow(var type: Int, var label: String, val box: EditText, val typeView: TextView, val row: View)

    private var rawId = -1L
    private var person: Person? = null
    private var simOnly = false                      // a SIM card holds just one name and one number, so the other fields are hidden
    private val full = ContactStore.Full()           // what was loaded (and the new photo, once picked)
    private val numRows = ArrayList<NumRow>()
    private val emailBoxes = ArrayList<Pair<EditText, View>>()
    private val addrBoxes = ArrayList<Pair<EditText, View>>()

    // [OWNER] A NEW contact can be saved to any source (Phone by default). An existing contact stays where it is: move or copy it
    // from the contact list or its info page.
    private var target: ContactStore.Target? = null
    private lateinit var targetView: TextView

    private lateinit var firstBox: EditText
    private lateinit var lastBox: EditText
    private lateinit var companyBox: EditText
    private lateinit var titleBox: EditText
    private lateinit var birthdayBox: EditText
    private lateinit var noteBox: EditText
    private lateinit var numBox: LinearLayout
    private lateinit var emailBox: LinearLayout
    private lateinit var addrBox: LinearLayout
    private lateinit var avatar: AvatarView
    private lateinit var saveBtn: TextView
    private var saving = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        rawId = intent.getLongExtra("rawId", -1L)
        if (rawId > 0) {
            person = ContactsRepo.all.firstOrNull { it.rawId == rawId }
            val p = person
            if (p == null || ContactsRepo.isMessenger(p.account)) {   // gone, or owned by a messaging app
                toast("This contact cannot be edited here")
                finish()
                return
            }
            simOnly = ContactsRepo.isSimAccount(p.account)
        }
        setContentView(build())
        if (rawId > 0) {
            // reading the details can take a moment: do it off the main thread, then fill the boxes
            Bg.run {
                val f = ContactStore.load(this, rawId)
                Bg.main { if (!isFinishing) fill(f) }
            }
        } else {
            addNumberRow(intent.getStringExtra("number").orEmpty(), Phone.TYPE_MOBILE, "")
            if (simOnly) numBox.visibility = View.VISIBLE
        }
    }

    // ---- building the screen ------------------------------------------------------------------------

    private fun field(hint: String, type: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS): EditText {
        val e = EditText(this)
        e.hint = hint
        e.inputType = type
        e.setTextColor(Pal.text)
        e.setHintTextColor(Pal.dim)
        e.textSize = 16f
        e.background = pillBg(Pal.surface, 12)
        e.setPadding(dp(14), dp(11), dp(14), dp(11))
        return e
    }

    private fun label(text: String): TextView {
        val t = tv(text, 12f, Pal.dim, true)
        t.setPadding(dp(4), dp(18), 0, dp(6))
        return t
    }

    private fun build(): View {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Pal.bg)

        // top bar: Cancel - title - Save
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(dp(8), dp(10), dp(8), dp(10))
        bar.addView(textBtn("Cancel", Pal.dim) { finish() })
        val title = tv(if (rawId > 0) "Edit contact" else "New contact", 18f, Pal.text, true)
        title.gravity = Gravity.CENTER
        bar.addView(title, LinearLayout.LayoutParams(0, WP, 1f))
        saveBtn = textBtn("Save", Pal.accent) { save() }
        bar.addView(saveBtn)
        root.addView(bar, LinearLayout.LayoutParams(MP, WP))

        val scroll = ScrollView(this)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(18), dp(4), dp(18), dp(40))
        scroll.addView(col, android.widget.FrameLayout.LayoutParams(MP, WP))
        root.addView(scroll, LinearLayout.LayoutParams(MP, 0, 1f))

        // photo (not for SIM contacts: a SIM cannot hold one)
        avatar = AvatarView(this, 96)
        avatar.bind(person?.name ?: "", person?.contactId ?: 0L)
        val photoRow = LinearLayout(this)
        photoRow.orientation = LinearLayout.VERTICAL
        photoRow.gravity = Gravity.CENTER_HORIZONTAL
        photoRow.addView(avatar, LinearLayout.LayoutParams(WP, WP))
        val pbtns = LinearLayout(this)
        pbtns.gravity = Gravity.CENTER
        pbtns.addView(textBtn("Change photo", Pal.accent) { pickPhoto() })
        pbtns.addView(textBtn("Remove", Pal.dim) { removePhoto() })
        photoRow.addView(pbtns, LinearLayout.LayoutParams(WP, WP))
        col.addView(photoRow, LinearLayout.LayoutParams(MP, WP))
        if (simOnly) photoRow.visibility = View.GONE

        if (rawId <= 0) {
            col.addView(label("SAVE TO"))
            targetView = tv("Phone  \u25BE", 16f, Pal.text)
            targetView.background = pillBg(Pal.surface, 12)
            targetView.setPadding(dp(14), dp(12), dp(14), dp(12))
            targetView.setOnClickListener {
                ContactActions.pickTarget(this) { t ->
                    target = t
                    targetView.text = t.label + "  \u25BE"
                }
            }
            col.addView(targetView, LinearLayout.LayoutParams(MP, WP))
        }

        firstBox = field("First name")
        lastBox = field("Last name")
        col.addView(label("NAME"))
        col.addView(firstBox, LinearLayout.LayoutParams(MP, WP))
        col.addView(lastBox, LinearLayout.LayoutParams(MP, WP).apply { topMargin = dp(8) })

        col.addView(label("PHONE"))
        numBox = LinearLayout(this)
        numBox.orientation = LinearLayout.VERTICAL
        col.addView(numBox, LinearLayout.LayoutParams(MP, WP))
        if (!simOnly) col.addView(textBtn("+ Add number", Pal.accent) { addNumberRow("", Phone.TYPE_MOBILE, "") })

        // everything below is hidden for a SIM contact
        val extras = LinearLayout(this)
        extras.orientation = LinearLayout.VERTICAL
        col.addView(extras, LinearLayout.LayoutParams(MP, WP))
        if (simOnly) extras.visibility = View.GONE

        extras.addView(label("EMAIL"))
        emailBox = LinearLayout(this)
        emailBox.orientation = LinearLayout.VERTICAL
        extras.addView(emailBox, LinearLayout.LayoutParams(MP, WP))
        extras.addView(textBtn("+ Add email", Pal.accent) { addLine(emailBox, emailBoxes, "Email", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS) })

        extras.addView(label("WORK"))
        companyBox = field("Company")
        titleBox = field("Job title")
        extras.addView(companyBox, LinearLayout.LayoutParams(MP, WP))
        extras.addView(titleBox, LinearLayout.LayoutParams(MP, WP).apply { topMargin = dp(8) })

        extras.addView(label("ADDRESS"))
        addrBox = LinearLayout(this)
        addrBox.orientation = LinearLayout.VERTICAL
        extras.addView(addrBox, LinearLayout.LayoutParams(MP, WP))
        extras.addView(textBtn("+ Add address", Pal.accent) { addLine(addrBox, addrBoxes, "Address", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS or InputType.TYPE_TEXT_FLAG_MULTI_LINE) })

        extras.addView(label("BIRTHDAY"))
        birthdayBox = field("yyyy-mm-dd", InputType.TYPE_CLASS_DATETIME or InputType.TYPE_DATETIME_VARIATION_DATE)
        extras.addView(birthdayBox, LinearLayout.LayoutParams(MP, WP))

        extras.addView(label("NOTE"))
        noteBox = field("Note", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        noteBox.minLines = 3
        noteBox.gravity = Gravity.TOP
        extras.addView(noteBox, LinearLayout.LayoutParams(MP, WP))
        return root
    }

    /** A row of one text box and a small "x" to remove it. Used for emails and addresses. */
    private fun addLine(into: LinearLayout, list: ArrayList<Pair<EditText, View>>, hint: String, value: String, inputType: Int) {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val box = field(hint, inputType)
        box.setText(value)
        row.addView(box, LinearLayout.LayoutParams(0, WP, 1f))
        val x = textBtn("\u2715", Pal.dim) {}
        row.addView(x)
        val pair = Pair(box, row as View)
        list.add(pair)
        x.setOnClickListener {
            into.removeView(row)
            list.remove(pair)
        }
        into.addView(row, LinearLayout.LayoutParams(MP, WP).apply { topMargin = dp(8) })
    }

    private fun addNumberRow(value: String, type: Int, customLabel: String) {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val typeView = tv(PhoneNum("", type, customLabel).typeName(), 14f, Pal.accent, true)
        typeView.setPadding(dp(4), dp(8), dp(12), dp(8))
        val box = field("Number", InputType.TYPE_CLASS_PHONE)
        box.setText(value)
        val nr = NumRow(type, customLabel, box, typeView, row)
        typeView.setOnClickListener { pickType(nr) }
        row.addView(typeView)
        row.addView(box, LinearLayout.LayoutParams(0, WP, 1f))
        val x = textBtn("\u2715", Pal.dim) {}
        if (!simOnly) row.addView(x)
        numRows.add(nr)
        x.setOnClickListener {
            numBox.removeView(row)
            numRows.remove(nr)
        }
        numBox.addView(row, LinearLayout.LayoutParams(MP, WP).apply { topMargin = dp(8) })
    }

    /** Mobile / Home / Work / Other / a name of the owner's own. */
    private fun pickType(nr: NumRow) {
        val names = arrayOf("Mobile", "Home", "Work", "Other", "Custom...")
        val types = intArrayOf(Phone.TYPE_MOBILE, Phone.TYPE_HOME, Phone.TYPE_WORK, Phone.TYPE_OTHER, Phone.TYPE_CUSTOM)
        AlertDialog.Builder(this).setItems(names) { _, i ->
            if (types[i] != Phone.TYPE_CUSTOM) {
                nr.type = types[i]
                nr.typeView.text = names[i]
            } else {
                val e = EditText(this)
                e.hint = "Label"
                AlertDialog.Builder(this).setTitle("Custom label").setView(e)
                    .setPositiveButton("OK") { _, _ ->
                        val l = e.text.toString().trim()
                        if (l.isNotEmpty()) {
                            nr.type = Phone.TYPE_CUSTOM
                            nr.label = l
                            nr.typeView.text = l
                        }
                    }
                    .setNegativeButton("Cancel", null).show()
            }
        }.show()
    }

    // ---- filling the boxes with the loaded contact -------------------------------------------------------

    private fun fill(f: ContactStore.Full) {
        firstBox.setText(f.first)
        lastBox.setText(f.last)
        companyBox.setText(f.company)
        titleBox.setText(f.title)
        birthdayBox.setText(f.birthday)
        noteBox.setText(f.note)
        for (n in f.numbers) addNumberRow(n.value, n.type, n.label)
        if (f.numbers.isEmpty()) addNumberRow("", Phone.TYPE_MOBILE, "")
        for (e in f.emails) addLine(emailBox, emailBoxes, "Email", e, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        for (a in f.addresses) addLine(addrBox, addrBoxes, "Address", a, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS or InputType.TYPE_TEXT_FLAG_MULTI_LINE)
    }

    // ---- photo --------------------------------------------------------------------------------------------

    private fun pickPhoto() {
        try {
            val i = Intent(Intent.ACTION_GET_CONTENT)
            i.type = "image/*"
            startActivityForResult(i, 31)
        } catch (e: Exception) {
            toast("No gallery app found")
        }
    }

    private fun removePhoto() {
        full.photo = null
        full.photoChanged = true
        avatar.bind(person?.name ?: "", 0L)          // contact id 0 = no photo: shows the initials
        toast("Photo will be removed when you save")
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode != 31 || resultCode != RESULT_OK || uri == null) return
        Bg.run {
            val bytes = ContactStore.photoBytes(this, uri)
            Bg.main {
                if (bytes == null) toast("That picture could not be read") else {
                    full.photo = bytes
                    full.photoChanged = true
                    toast("Photo chosen. Save to keep it.")
                }
            }
        }
    }

    // ---- saving --------------------------------------------------------------------------------------------

    private fun save() {
        if (saving) return
        val out = ContactStore.Full()
        out.first = firstBox.text.toString().trim()
        out.last = lastBox.text.toString().trim()
        for (r in numRows) {
            val v = r.box.text.toString().trim()
            if (v.isNotEmpty()) out.numbers.add(PhoneNum(v, r.type, r.label))
        }
        if (out.first.isEmpty() && out.last.isEmpty() && out.numbers.isEmpty()) {
            toast("Add a name or a number first")
            return
        }
        if (!simOnly) {
            for ((e, _) in emailBoxes) e.text.toString().trim().let { if (it.isNotEmpty()) out.emails.add(it) }
            for ((e, _) in addrBoxes) e.text.toString().trim().let { if (it.isNotEmpty()) out.addresses.add(it) }
            out.company = companyBox.text.toString().trim()
            out.title = titleBox.text.toString().trim()
            out.note = noteBox.text.toString().trim()
            val b = birthdayBox.text.toString().trim()
            // accepted: 1990-05-23 or --05-23 (no year); anything else is refused so a wrong date is never saved silently
            if (b.isNotEmpty() && !Regex("^(\\d{4}|-)-\\d{2}-\\d{2}$").matches(b)) {
                toast("Birthday must look like 1990-05-23")
                return
            }
            out.birthday = b
            out.photo = full.photo
            out.photoChanged = full.photoChanged
        }
        saving = true
        saveBtn.alpha = 0.4f
        val id = rawId
        val t = target
        val sim = simOnly || (t != null && ContactsRepo.isSimAccount(t.type.orEmpty()))   // a SIM keeps just a name and one number
        Bg.run {
            val result = ContactStore.save(this, id, out, t, sim)
            Bg.main {
                saving = false
                saveBtn.alpha = 1f
                if (result > 0) {
                    Avatars.clear()
                    toast("Saved")
                    setResult(RESULT_OK)
                    finish()
                } else {
                    toast("Could not save. Check that Contacts permission is allowed.")
                }
            }
        }
    }
}
