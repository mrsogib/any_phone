/*
 * File: Prefs.kt
 * WHAT: Every user setting of the app in one place (theme, tab layout, SIM mode, keypad options...),
 *       plus the numeric ids used for tabs and SIM modes.
 * WHY:  One object means one list of keys, no typos scattered across screens, and the in-call
 *       service (which runs without any screen open) can read the same settings.
 * TAGS: [OWNER] items are settings the owner asked for. [COMMON] items are ordinary app plumbing.
 */
package com.anyapps.phone
// USES (platform APIs, no third-party libraries): Context, SharedPreferences

import android.content.Context
import android.content.SharedPreferences
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** [OWNER] The four ways to choose a SIM that the owner wants available in Settings. */
object SimMode {
    const val DEFAULT = 0   // call with the default SIM, long-press the call button for the other SIM
    const val ASK = 1       // ask which SIM every time
    const val LAST = 2      // remember the SIM last used for each contact
    const val TWO = 3       // two call buttons: SIM 1 and SIM 2
    val names = listOf("Default SIM (long-press Call for the other)", "Ask every time", "Last used for each contact", "Two call buttons")
}

/** [OWNER] Sub-tabs of the Recent tab. Rejected was added by the owner after the first plan. */
object RecentTab {
    const val ALL = 0
    const val DIALED = 1       // calls I made
    const val CONNECTED = 2    // calls I made that the other person answered
    const val RECEIVED = 3     // calls I received
    const val MISSED = 4
    const val REJECTED = 5     // calls I declined
    // DECISION: "Connected" was merged into "Dialed" (owner request): Dialed is every call I made, answered or not.
    val ids = listOf(ALL, DIALED, RECEIVED, MISSED, REJECTED)
    val names = mapOf(ALL to "All", DIALED to "Dialed", CONNECTED to "Connected", RECEIVED to "Received", MISSED to "Missed", REJECTED to "Rejected")
}

/** [OWNER] Sub-tabs of the Contacts tab. */
object ContactTab {
    const val CONTACTS = 0
    const val GROUPS = 1
    const val FAVOURITES = 2
    val ids = listOf(CONTACTS, GROUPS, FAVOURITES)
    val names = mapOf(CONTACTS to "Contacts", GROUPS to "Groups", FAVOURITES to "Favourites")
}

// Small property helpers so each setting below is a single readable line.
private class IntP(private val key: String, private val def: Int) : ReadWriteProperty<Any?, Int> {
    override fun getValue(thisRef: Any?, property: KProperty<*>): Int = Prefs.sp.getInt(key, def)
    override fun setValue(thisRef: Any?, property: KProperty<*>, value: Int) {
        Prefs.sp.edit().putInt(key, value).apply()
    }
}

private class BoolP(private val key: String, private val def: Boolean) : ReadWriteProperty<Any?, Boolean> {
    override fun getValue(thisRef: Any?, property: KProperty<*>): Boolean = Prefs.sp.getBoolean(key, def)
    override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) {
        Prefs.sp.edit().putBoolean(key, value).apply()
    }
}

private class StrP(private val key: String, private val def: String) : ReadWriteProperty<Any?, String> {
    override fun getValue(thisRef: Any?, property: KProperty<*>): String = Prefs.sp.getString(key, def) ?: def
    override fun setValue(thisRef: Any?, property: KProperty<*>, value: String) {
        Prefs.sp.edit().putString(key, value).apply()
    }
}

object Prefs {
    val sp: SharedPreferences by lazy { App.instance.getSharedPreferences("anyphone", Context.MODE_PRIVATE) }

    // ---- look -----------------------------------------------------------------------------
    /** [OWNER] 0 = follow phone, 1 = light, 2 = dark. */
    var theme by IntP("theme", 0)

    // ---- which tab the app opens on ------------------------------------------------------
    /** [OWNER] 0 = open on the tab used last time, 1 = always open on a fixed tab chosen in Settings. */
    var startMode by IntP("start_mode", 0)
    var lastMain by IntP("last_main", 0)         // 0 = Recent, 1 = Contacts
    var lastRecent by IntP("last_recent", 0)
    var lastContact by IntP("last_contact", 0)
    var fixedMain by IntP("fixed_main", 0)
    var fixedRecent by IntP("fixed_recent", 0)
    var fixedContact by IntP("fixed_contact", 0)

    // ---- sub-tab on/off and order ---------------------------------------------------------
    // Stored as "id:enabled,id:enabled" in display order, e.g. "0:1,1:1,4:0".
    var recentTabsRaw by StrP("recent_tabs", "")
    var contactTabsRaw by StrP("contact_tabs", "")

    /** [OWNER] Every sub-tab can be switched off and re-ordered. At least one always stays on. */
    fun recentTabs(): List<Pair<Int, Boolean>> = parseTabs(recentTabsRaw, RecentTab.ids)
    fun contactTabs(): List<Pair<Int, Boolean>> = parseTabs(contactTabsRaw, ContactTab.ids)
    fun saveRecentTabs(l: List<Pair<Int, Boolean>>) { recentTabsRaw = encodeTabs(l) }
    fun saveContactTabs(l: List<Pair<Int, Boolean>>) { contactTabsRaw = encodeTabs(l) }

    private fun encodeTabs(l: List<Pair<Int, Boolean>>) = l.joinToString(",") { "${it.first}:${if (it.second) 1 else 0}" }

    /** Reads the stored layout, repairs it if tabs were added in a newer version, keeps at least one tab on. */
    private fun parseTabs(raw: String, ids: List<Int>): List<Pair<Int, Boolean>> {
        val parsed = raw.split(",").mapNotNull { s ->
            val p = s.split(":")
            val id = p.getOrNull(0)?.toIntOrNull()
            if (id != null && id in ids) id to (p.getOrNull(1) != "0") else null
        }.distinctBy { it.first }
        val seen = parsed.map { it.first }.toSet()
        val all = parsed + ids.filter { it !in seen }.map { it to true }
        return if (all.any { it.second }) all else all.mapIndexed { i, p -> if (i == 0) p.first to true else p }
    }

    // ---- calling ------------------------------------------------------------------------------
    /** [OWNER] One of SimMode. */
    // DECISION: the "SIM for calls" setting was removed (owner request). The dial pad now has a button per SIM, so
    // calls from lists always use the default SIM, and Default SIM in Settings is the one choice that is left.
    val simMode: Int get() = SimMode.DEFAULT
    /** [OWNER] 0 = SIM 1, 1 = SIM 2 - the "default SIM" for SimMode.DEFAULT. */
    var defaultSlot by IntP("default_slot", 0)
    // DECISION: each SIM's colour, as an index into SimColors.palette. Defaults: SIM 1 green, SIM 2 blue.
    var simColor0 by IntP("sim_color_v2_0", -1)     // -1 = use the colour the phone gives this SIM
    var simColor1 by IntP("sim_color_v2_1", -1)
    // DECISION: incoming-call vibration pattern (index into Vibes.names). 0 = the phone's own vibration, the app adds none.
    var ringVibe by IntP("ring_vibe", 0)
    // DECISION: blocking. Listed numbers are on by default. Calls are rejected at once and shown in Recent with a mark.
    var blockOn by BoolP("block_on", true)
    var blockPrivate by BoolP("block_private", false)      // hidden / private numbers
    var blockUnknown by BoolP("block_unknown", false)      // numbers that are not in the contacts
    var blockShowRecent by BoolP("block_show_recent", true)
    // DECISION: groups live only inside AnyPhone (owner request): a JSON object of group name -> contact ids.
    var groupsRaw by StrP("groups_json", "")
    // DECISION: SIMs the owner was already asked about (a new or swapped SIM is asked about once, never nagged).
    var simAsked by StrP("sim_asked", "")
    var blockedRaw by StrP("blocked_numbers", "")          // one number per line, as typed
    /** [OWNER] When the phone is unlocked: false = banner only, true = full call screen (needs "display over other apps"). */
    var incomingFull by BoolP("incoming_full", false)

    // ---- call recording ---------------------------------------------------------------------
    /** [OWNER] "Auto call record" on/off. Off by default [PROPOSED]. */
    // DECISION: recording is OFF by default. Why: recording calls without the owner choosing it is a privacy
    // risk and may be illegal without consent. Owner switches it on in Settings.
    var recordCalls by BoolP("record_calls", false)

    fun lastSim(numberKey: String): String? = sp.getString("last_sim_$numberKey", null)
    fun setLastSim(numberKey: String, simKey: String) { sp.edit().putString("last_sim_$numberKey", simKey).apply() }

    // ---- keypad -------------------------------------------------------------------------------
    /** [OWNER] key press sound on/off */
    var keySound by BoolP("key_sound", true)
    /** [OWNER] key press vibration on/off */
    var keyVibrate by BoolP("key_vibrate", true)
    /** [OWNER] format the typed number as you type */
    var formatTyping by BoolP("format_typing", true)

    // ---- contacts ------------------------------------------------------------------------------
    /** [OWNER] Account types (Google, SIM, WhatsApp...) whose contacts the owner chose to hide. */
    var hiddenSources: Set<String>
        get() = (sp.getStringSet("hidden_sources", emptySet()) ?: emptySet()).toSet()
        set(v) { sp.edit().putStringSet("hidden_sources", v.toSet()).apply() }

    // ---- misc -------------------------------------------------------------------------------------
    var setupSkipped by BoolP("setup_skipped", false)
    /** True once the owner was asked about the "accounts" permission (so the question is asked only once). */
    var askedAccounts by BoolP("asked_accounts", false)
    /** JSON: remembers which SIM was which slot / number, so removed SIMs can still be named in history. */
    var simRegistry by StrP("sim_registry", "{}")
    /** JSON: call notes. See CallNotes.kt. */
    var notesJson by StrP("call_notes", "[]")
}

/**
 * DECISION: SIM colours. By default each SIM uses the colour the phone itself gives it (Android Settings > SIM,
 * read from SubscriptionInfo.iconTint). The owner can override either SIM from the six colours below.
 * Why: the phone's own colour is already what the owner knows, and the override covers phones that give no colour.
 */
object SimColors {
    val palette = intArrayOf(
        0xFF2E9E5B.toInt(),   // green
        0xFF2F6FED.toInt(),   // blue
        0xFFF0A202.toInt(),   // amber
        0xFFD64545.toInt(),   // red
        0xFF8E44AD.toInt(),   // purple
        0xFF16A085.toInt()    // teal
    )
    val names = listOf("Green", "Blue", "Amber", "Red", "Purple", "Teal")

    private var cacheAt = 0L
    private var cache = IntArray(2)

    /** The phone's own colour for a slot, refreshed at most every few seconds. 0 when the phone gives none. */
    private fun phoneTint(slot: Int): Int {
        val now = System.currentTimeMillis()
        if (now - cacheAt > 5000) {
            val fresh = IntArray(2)
            for (s in Sims.active(App.instance)) if (s.index in 0..1) fresh[s.index] = s.tint
            cache = fresh
            cacheAt = now
        }
        return cache.getOrElse(slot) { 0 }
    }

    /** The colour for a SIM slot (0 = first SIM, 1 = second SIM): the owner's choice, else the phone's, else a default. */
    fun forSlot(slot: Int): Int {
        val chosen = if (slot == 0) Prefs.simColor0 else Prefs.simColor1
        if (chosen in palette.indices) return palette[chosen]
        val tint = phoneTint(slot)
        return if (tint != 0) tint else palette[slot.coerceIn(0, palette.size - 1)]
    }
}
