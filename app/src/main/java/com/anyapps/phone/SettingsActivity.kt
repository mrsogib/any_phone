/*
 * File: SettingsActivity.kt
 * WHAT: The Settings screen: one scrolling list of rows, each showing its current value.
 * WHY:  Every choice the owner asked for lives here, so nothing is hidden in code:
 *       - [OWNER] theme: follow phone / light / dark
 *       - [OWNER] which tab the app opens on (last used, or a fixed one)
 *       - [OWNER] each sub-tab on/off and in which order (Recent and Contacts)
 *       - [OWNER] dual-SIM calling mode and the default SIM
 *       - [OWNER] banner or full screen for incoming calls while the phone is unlocked
 *       - [OWNER] keypad: key sound, key vibration, format number as typed
 *       - [OWNER] which contact sources show; SIM numbers for removed-SIM history
 *       - [OWNER] automatic call recording on/off (+ speaker option, indicator)
 *       - incoming-call vibration pattern; blocked numbers (switches and a list); SIM colours
 * TAGS: [OWNER] for all of the above. [COMMON] the screen itself.
 */
package com.anyapps.phone
// USES (platform APIs, no third-party libraries): Bundle, Intent, LinearLayout, Manifest, ScrollView, Switch, TextView, View

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

class SettingsActivity : BaseActivity() {

    private lateinit var box: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scroll = ScrollView(this)
        scroll.setBackgroundColor(Pal.bg)
        box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(0, dp(16), 0, dp(24))
        scroll.addView(box)
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        render()
    }

    // ---- row builders -----------------------------------------------------------------------

    private fun section(title: String) {
        val t = tv(title, 13f, Pal.accent, true)
        t.setPadding(dp(20), dp(20), dp(20), dp(6))
        box.addView(t)
    }

    private fun row(title: String, value: String, onClick: () -> Unit) {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.VERTICAL
        r.setPadding(dp(20), dp(12), dp(20), dp(12))
        r.background = pressBg()
        r.addView(tv(title, 17f, Pal.text))
        if (value.isNotEmpty()) r.addView(tv(value, 13f, Pal.dim))
        r.setOnClickListener { onClick() }
        box.addView(r, LinearLayout.LayoutParams(MP, WP))
    }

    /** A row whose value text is updated in place, so the page never reloads or jumps back to the top. */
    private fun valueRow(title: String, value: String, onClick: (TextView) -> Unit) {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.VERTICAL
        r.setPadding(dp(20), dp(12), dp(20), dp(12))
        r.background = pressBg()
        r.addView(tv(title, 17f, Pal.text))
        val v = tv(value, 13f, Pal.dim)
        r.addView(v)
        r.setOnClickListener { onClick(v) }
        box.addView(r, LinearLayout.LayoutParams(MP, WP))
    }

    /** A SIM colour row: a menu with "Phone's colour" first, then the six colours. */
    private fun colourRow(title: String, slot: Int) {
        fun current(): String {
            val i = if (slot == 0) Prefs.simColor0 else Prefs.simColor1
            return if (i in SimColors.names.indices) SimColors.names[i] else "Phone's colour"
        }
        valueRow(title, current()) { v ->
            val items = (listOf("Phone's colour") + SimColors.names).toTypedArray()
            android.app.AlertDialog.Builder(this)
                .setTitle(title)
                .setItems(items) { _, which ->
                    val choice = which - 1                       // -1 = the colour the phone gives this SIM
                    if (slot == 0) Prefs.simColor0 = choice else Prefs.simColor1 = choice
                    v.text = current()
                }
                .show()
        }
    }

    /** The vibration pattern row: a menu that vibrates a preview of each pattern as it is picked. */
    private fun vibeRow() {
        fun current() = Vibes.names[Prefs.ringVibe.coerceIn(0, Vibes.names.size - 1)]
        valueRow("Vibration pattern", current()) { v ->
            android.app.AlertDialog.Builder(this)
                .setTitle("Incoming call vibration")
                .setSingleChoiceItems(Vibes.names.toTypedArray(), Prefs.ringVibe) { _, which ->
                    Prefs.ringVibe = which
                    v.text = current()
                    Vibes.preview(this, which)
                }
                .setPositiveButton("Done") { _, _ -> Vibes.stop(this) }
                .setOnCancelListener { Vibes.stop(this) }
                .show()
        }
    }

    private fun switchRow(title: String, desc: String, get: () -> Boolean, set: (Boolean) -> Unit) {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = android.view.Gravity.CENTER_VERTICAL
        r.setPadding(dp(20), dp(12), dp(20), dp(12))
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.addView(tv(title, 17f, Pal.text))
        if (desc.isNotEmpty()) col.addView(tv(desc, 13f, Pal.dim))
        r.addView(col, LinearLayout.LayoutParams(0, WP, 1f))
        val sw = Switch(this)
        sw.isChecked = get()
        sw.setOnCheckedChangeListener { _, v -> set(v) }
        r.addView(sw, LinearLayout.LayoutParams(WP, WP))
        r.setOnClickListener { sw.toggle() }
        box.addView(r, LinearLayout.LayoutParams(MP, WP))
    }

    // ---- the screen ---------------------------------------------------------------------------

    private val startNames: List<String>
        get() {
            val l = ArrayList<String>()
            l.add("Last used tab")
            for (id in RecentTab.ids) l.add("Recent \u00B7 ${RecentTab.names[id]}")
            for (id in ContactTab.ids) l.add("Contacts \u00B7 ${ContactTab.names[id]}")
            return l
        }

    private fun startValue(): String {
        if (Prefs.startMode == 0) return "Last used tab"
        return if (Prefs.fixedMain == 0) "Recent \u00B7 ${RecentTab.names[Prefs.fixedRecent]}"
        else "Contacts \u00B7 ${ContactTab.names[Prefs.fixedContact]}"
    }

    private fun render() {
        box.removeAllViews()
        box.addView(tv("Settings", 28f, Pal.text, true).apply { setPadding(dp(20), 0, dp(20), dp(4)) })

        section("GENERAL")
        row("Setup & permissions", if (Setup.coreOk(this)) "Everything essential is on" else "Something is still off") {
            startActivity(Intent(this, SetupActivity::class.java))
        }
        row("Theme", listOf("Follow phone", "Light", "Dark")[Prefs.theme.coerceIn(0, 2)]) {
            Dialogs.choose(this, "Theme", listOf("Follow phone", "Light", "Dark"), Prefs.theme.coerceIn(0, 2)) {
                Prefs.theme = it
                recreate()
            }
        }
        row("Open the app on", startValue()) {
            val cur = if (Prefs.startMode == 0) 0 else if (Prefs.fixedMain == 0) 1 + RecentTab.ids.indexOf(Prefs.fixedRecent)
            else 1 + RecentTab.ids.size + ContactTab.ids.indexOf(Prefs.fixedContact)
            Dialogs.choose(this, "Open the app on", startNames, cur) { i ->
                if (i == 0) {
                    Prefs.startMode = 0
                } else {
                    Prefs.startMode = 1
                    if (i <= RecentTab.ids.size) {
                        Prefs.fixedMain = 0
                        Prefs.fixedRecent = RecentTab.ids[i - 1]
                    } else {
                        Prefs.fixedMain = 1
                        Prefs.fixedContact = ContactTab.ids[i - 1 - RecentTab.ids.size]
                    }
                }
                render()
            }
        }
        row("Recent sub-tabs", "Switch on/off and change the order") {
            Dialogs.orderEditor(this, "Recent sub-tabs", RecentTab.names, Prefs.recentTabs()) {
                Prefs.saveRecentTabs(it)
                render()
            }
        }
        row("Contacts sub-tabs", "Switch on/off and change the order") {
            Dialogs.orderEditor(this, "Contacts sub-tabs", ContactTab.names, Prefs.contactTabs()) {
                Prefs.saveContactTabs(it)
                render()
            }
        }

        section("CALLING")
        row("Default SIM", "SIM ${Prefs.defaultSlot + 1}") {
            Dialogs.choose(this, "Default SIM", listOf("SIM 1", "SIM 2"), Prefs.defaultSlot.coerceIn(0, 1)) {
                Prefs.defaultSlot = it
                render()
            }
        }
        row(
            "Incoming call while the phone is unlocked",
            if (Prefs.incomingFull) "Full screen (needs \"Display over other apps\")" else "Banner"
        ) {
            Dialogs.choose(
                this, "Incoming call while unlocked",
                listOf("Banner", "Full screen (needs \"Display over other apps\")"), if (Prefs.incomingFull) 1 else 0
            ) {
                Prefs.incomingFull = it == 1
                render()
            }
        }
        row("SIM numbers", "Type a SIM's number so removed SIMs can be named in Recent") {
            Dialogs.simNumbers(this)
        }

        section("KEYPAD")
        switchRow("Key sound", "Beep while typing", { Prefs.keySound }, { Prefs.keySound = it })
        switchRow("Key vibration", "Short buzz on each key", { Prefs.keyVibrate }, { Prefs.keyVibrate = it })
        switchRow("Format number as I type", "Groups digits the way your country does", { Prefs.formatTyping }, { Prefs.formatTyping = it })

        section("CONTACTS")
        row("Groups", "Make groups and choose who is in them") {
            startActivity(Intent(this, GroupsActivity::class.java))
        }
        row("Contact sources", "Choose which sources show their contacts") {
            Dialogs.sources(this) { }
        }

        // DECISION: SIM colours have their own section (they are not a recording setting). The default is the colour the
        // phone gives each SIM; tapping a row opens a menu, and the page stays where it is.
        section("SIM CARDS")
        colourRow("SIM 1 colour", 0)
        colourRow("SIM 2 colour", 1)

        section("CALL RECORDING")
        switchRow(
            "Record calls automatically",
            "Saved in AnyApps/AnyPhone/Calls",
            { Prefs.recordCalls },
            { on ->
                Prefs.recordCalls = on
                if (on && !CallRecorder.hasMic(this)) {
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 21)
                    toast("Allow the microphone so recording can work")
                }
            }
        )
        val note: TextView = tv(
            "Android does not let a hand-installed app capture the call line itself. Without special system " +
                "access, only your own voice is recorded, and the other person only when the speaker is on. " +
                "Laws about recording calls differ by country: use this lawfully.",
            12f, Pal.dim
        )
        note.setPadding(dp(20), dp(2), dp(20), dp(8))
        box.addView(note)

        section("INCOMING CALL VIBRATION")
        vibeRow()

        section("BLOCKED NUMBERS")
        switchRow("Block listed numbers", "Rejected at once: no ring, no screen", { Prefs.blockOn }, { Prefs.blockOn = it })
        switchRow("Block private numbers", "Calls that hide their number", { Prefs.blockPrivate }, { Prefs.blockPrivate = it })
        switchRow("Block numbers not in my contacts", "Also blocks short codes and service numbers", { Prefs.blockUnknown }, { Prefs.blockUnknown = it })
        switchRow("Show blocked calls in Recent", "Marked in red as Blocked", { Prefs.blockShowRecent }, { Prefs.blockShowRecent = it })
        row("Manage blocked numbers", "01XXXXXXXXX and +8801XXXXXXXXX count as the same number") {
            startActivity(Intent(this, BlockedActivity::class.java))
        }

        section("BACKUP AND RESTORE")
        // DECISION: four separate actions (owner request): contacts and call history are each backed up and restored on
        // their own. Files go straight into AnyApps/AnyPhone; restore only adds what is missing.
        row("Back up contacts", "Saves contacts.vcf (every source) in AnyApps/AnyPhone") {
            toast("Backing up contacts...")
            Thread { val msg = Backup.backupContacts(this@SettingsActivity); runOnUiThread { toast(msg) } }.start()
        }
        row("Back up call history", "Saves calls.json in AnyApps/AnyPhone") {
            toast("Backing up call history...")
            Thread { val msg = Backup.backupCalls(this@SettingsActivity); runOnUiThread { toast(msg) } }.start()
        }
        row("Restore contacts", "Adds the contacts that are missing. Nothing is removed or overwritten") {
            toast("Restoring contacts...")
            Thread { val msg = Backup.restoreContactsFile(this@SettingsActivity); runOnUiThread { toast(msg) } }.start()
        }
        row("Restore call history", "Adds the calls that are missing. Nothing is removed or overwritten") {
            toast("Restoring call history...")
            Thread { val msg = Backup.restoreCallsFile(this@SettingsActivity); runOnUiThread { toast(msg) } }.start()
        }

        section("ABOUT")
        val about = tv(
            "Any Phone ${versionName()}\n[OWNER] = decided by the owner, [COMMON] = normal phone-app behaviour.\n" +
                "Run tools/list-tags.sh in the project to list every tagged item.",
            13f, Pal.dim
        )
        about.setPadding(dp(20), dp(2), dp(20), dp(8))
        box.addView(about)
    }

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    } catch (e: Exception) {
        ""
    }
}
