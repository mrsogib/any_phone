/*
 * File: ContactsRepo.kt
 * WHAT: Reads every contact from the phone's contact database into Person objects, works out where each
 *       one comes from (Google, Phone, SIM 1, WhatsApp...), hides the sources the owner switched off,
 *       and finds the contact that belongs to a phone number.
 * WHY:  - [OWNER] contacts of social apps (WhatsApp, Telegram, imo, Viber...) are stored by those apps in the
 *         same database; the owner wants them listed with their source and wants to choose which sources show.
 *       - [OWNER] SIM contacts often have only a "display name" and no first/last name. The previous version
 *         showed such contacts as bare numbers; this one falls back to the display name.
 *       - [OWNER] entries are never merged, so the list shows exactly what is stored.
 *       - [COMMON] everything loads on a background thread and is cached in memory so typing in the search
 *         box is instant.
 * TAGS: [OWNER] and [COMMON] as marked inline.
 */
package com.anyapps.phone
// USES (platform APIs, no third-party libraries): ContentUris, ContentValues, Context, Data, Phone, RawContacts, StructuredName

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts

object ContactsRepo {

    class Source(val type: String, val label: String, val count: Int)

    @Volatile
    var all: List<Person> = emptyList()
        private set

    // visible-contacts cache: rebuilt when the contact list or the hidden-sources choice changes
    private var cacheAll: List<Person>? = null
    private var cacheHidden: Set<String>? = null
    private var cacheList: List<Person> = emptyList()
    private var cacheIndex: Map<String, Person> = emptyMap()

    /** Loads contacts in the background, then calls [done] on the main thread. */
    fun reload(ctx: Context, done: () -> Unit) {
        val app = ctx.applicationContext
        Bg.run {
            val list = try {
                read(app)
            } catch (e: Exception) {
                emptyList()   // no permission yet, or the database is busy: show an empty list instead of crashing
            }
            all = list
            Bg.main(done)
        }
    }

    /** [OWNER] contacts from sources the owner has not hidden, sorted by first name. */
    @Synchronized
    fun visible(): List<Person> {
        ensureCache()
        return cacheList
    }

    /** The contact that owns [number], or null. Uses visible contacts only. */
    @Synchronized
    fun personFor(number: String): Person? {
        if (number.isBlank()) return null
        ensureCache()
        return cacheIndex[matchKey(number)]
    }

    private fun ensureCache() {
        val hidden = Prefs.hiddenSources
        if (cacheAll === all && cacheHidden == hidden) return
        val list = all.filter { sourceKey(it.account, it.accountName) !in hidden }
        val idx = HashMap<String, Person>()
        for (p in list) {
            for (n in p.numbers) {
                val k = matchKey(n.value)
                if (k.isNotEmpty() && !idx.containsKey(k)) idx[k] = p
            }
        }
        cacheAll = all
        cacheHidden = hidden
        cacheList = list
        cacheIndex = idx
    }

    /** [OWNER] distinct sources with how many contacts each has - feeds the "show contacts from" dialog. */
    // DECISION: sources are listed one per ACCOUNT (owner request): each Gmail address on its own, each SIM by its name,
    // the phone's own storage once, and each messaging app once. This phone registers its own storage under two internal
    // type names ("Phone" and "Phone Account"). Both are the same place to the owner, so they are merged into "Phone".
    // Sources with no contacts yet are listed too (shown as 0), so one can be switched on or off before its first contact.
    private val COMMON_SOURCES = listOf(
        "com.android.local", "com.whatsapp", "org.telegram.messenger", "com.imo.android.imoim", "com.viber.voip"
    )

    private fun isSim(type: String): Boolean {
        val l = type.lowercase()
        return simPattern.containsMatchIn(l) || l.contains("sim account") || l.contains("usim")
    }

    private fun isPhone(type: String): Boolean {
        val l = type.lowercase()
        return l.isEmpty() || l == "com.android.local" || l.contains("contact.phone") || l.startsWith("phone")
    }

    /** The key one source is stored under in the hidden list: it tells accounts of the same kind apart. */
    fun sourceKey(type: String, name: String): String = when {
        isSim(type) -> "sim|$name"
        isPhone(type) -> "phone"
        sourceLabel(type) == "Google" -> "google|$name"
        else -> sourceLabel(type).lowercase()
    }

    /**
     * DECISION: the tag on the right of a contact row: SIM 1, SIM 2, Phone, Gmail, WhatsApp, ... A SIM contact is tagged
     * by the slot number in its account name ("SIM1" becomes "SIM 1"). A name that is not a slot (such as "USIM5") is
     * shown as the phone gives it, because guessing the slot would be wrong.
     */
    fun tagFor(type: String, name: String): String {
        if (isSim(type)) {
            val slot = Regex("\\d+").find(name)?.value?.toIntOrNull()
            return if (slot != null && slot in 1..2) "SIM $slot" else name.ifBlank { "SIM" }
        }
        if (isPhone(type)) return "Phone"
        val label = sourceLabel(type)
        return if (label == "Google") "Gmail" else label
    }

    /** The name in the "Show contacts from" list. It also tells several accounts of one kind apart. */
    private fun dialogLabel(type: String, name: String): String {
        val tag = tagFor(type, name)
        return when {
            isSim(type) -> if (tag.startsWith("SIM ")) tag else "SIM card $tag"
            tag == "Gmail" && name.isNotBlank() -> "Gmail ($name)"
            else -> tag
        }
    }

    fun sources(): List<Source> {
        val out = LinkedHashMap<String, Source>()
        for ((key, list) in all.groupBy { sourceKey(it.account, it.accountName) }) {
            val p = list.first()
            out[key] = Source(key, dialogLabel(p.account, p.accountName), list.size)
        }
        for (t in syncedAccountTypes() + COMMON_SOURCES) {
            val key = sourceKey(t, "")
            if (key.endsWith("|") || key in out) continue       // a SIM or Gmail account is listed by its real name
            out[key] = Source(key, dialogLabel(t, ""), 0)
        }
        return out.values.sortedBy { it.label }
    }

    /** Account types the phone lists for contact sync, even when they have no contacts. */
    private fun syncedAccountTypes(): Set<String> {
        val out = HashSet<String>()
        try {
            App.instance.contentResolver.query(
                android.provider.ContactsContract.Settings.CONTENT_URI,
                arrayOf(android.provider.ContactsContract.Settings.ACCOUNT_TYPE), null, null, null
            )?.use { c ->
                while (c.moveToNext()) c.getString(0)?.let { out.add(it) }
            }
        } catch (e: Exception) {
            // no access: the other two sources of names still apply
        }
        return out
    }

    private val simPattern = Regex("(^|[._])sim(\\d?)$")

    /**
     * [OWNER] Turns an internal account type into a name a person recognises.
     * Unknown apps fall back to the last part of their package name, so a new messenger still shows up
     * with a readable name instead of being hidden.
     */
    fun sourceLabel(type: String): String {
        val l = type.lowercase()
        val sim = simPattern.find(l)
        if (sim != null) {
            val d = sim.groupValues[2]
            return if (d.isNotEmpty()) "SIM $d" else "SIM"
        }
        return when {
            l.isEmpty() || l == "com.android.local" || l.contains("contact.phone") -> "Phone"
            l == "com.google" -> "Google"
            l.startsWith("com.whatsapp") -> "WhatsApp"
            l.contains("telegram") -> "Telegram"
            l.startsWith("com.imo") -> "imo"
            l.startsWith("com.viber") -> "Viber"
            l.contains("thoughtcrime") || l.contains("signal") -> "Signal"
            l.contains("facebook") -> "Facebook"
            l.contains("outlook") -> "Outlook"
            else -> type.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }
    }

    private class Acc(
        val rawId: Long, val contactId: Long, val account: String, val accountName: String, val starred: Boolean
    ) {
        var first = ""
        var last = ""
        var display = ""
        val numbers = ArrayList<PhoneNum>()
    }

    /**
     * WHAT: two queries - one for the contact entries, one for their names and numbers - joined in memory.
     * WHY:  asking the database only for name and phone rows (not every kind of data) keeps this fast.
     */
    private fun read(ctx: Context): List<Person> {
        val cr = ctx.contentResolver
        val map = LinkedHashMap<Long, Acc>()

        cr.query(
            RawContacts.CONTENT_URI,
            arrayOf(RawContacts._ID, RawContacts.CONTACT_ID, RawContacts.ACCOUNT_TYPE, RawContacts.ACCOUNT_NAME, RawContacts.STARRED),
            "${RawContacts.DELETED}=0", null, null
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                map[id] = Acc(id, c.getLong(1), c.getString(2).orEmpty(), c.getString(3).orEmpty(), c.getInt(4) == 1)
            }
        }

        cr.query(
            Data.CONTENT_URI,
            arrayOf(Data.RAW_CONTACT_ID, Data.MIMETYPE, Data.DATA1, Data.DATA2, Data.DATA3),
            "${Data.MIMETYPE} IN (?,?)",
            arrayOf(StructuredName.CONTENT_ITEM_TYPE, Phone.CONTENT_ITEM_TYPE),
            null
        )?.use { c ->
            while (c.moveToNext()) {
                val a = map[c.getLong(0)] ?: continue
                if (c.getString(1) == Phone.CONTENT_ITEM_TYPE) {
                    val v = c.getString(2).orEmpty()
                    if (v.isNotBlank()) a.numbers.add(PhoneNum(v, c.getInt(3), c.getString(4).orEmpty()))
                } else {
                    // StructuredName: DATA1 = display name, DATA2 = given name, DATA3 = family name
                    if (a.display.isEmpty()) a.display = c.getString(2).orEmpty()
                    if (a.first.isEmpty()) a.first = c.getString(3).orEmpty()
                    if (a.last.isEmpty()) a.last = c.getString(4).orEmpty()
                }
            }
        }

        return map.values
            .filter { it.numbers.isNotEmpty() }           // this is a phone app: entries without a number are not shown
            .map { Person(it.rawId, it.contactId, it.first, it.last, it.display, it.numbers, it.account, it.accountName, it.starred) }
            .sortedBy { it.sortKey }
    }

    /** [COMMON] Add or remove a contact entry from favourites. */
    fun setStarred(ctx: Context, rawId: Long, on: Boolean): Boolean {
        return try {
            val v = ContentValues()
            v.put(RawContacts.STARRED, if (on) 1 else 0)
            ctx.contentResolver.update(ContentUris.withAppendedId(RawContacts.CONTENT_URI, rawId), v, null, null) > 0
        } catch (e: Exception) {
            false
        }
    }
}
