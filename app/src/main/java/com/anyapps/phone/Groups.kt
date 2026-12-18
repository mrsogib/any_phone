// File: Groups.kt
// WHAT: Groups of contacts, kept only inside AnyPhone (not in Android's contact groups).
// WHY:  Owner decision: groups are made and managed in Settings, shown as a tag on Contacts rows and on detail pages.
// USES: JSONObject, JSONArray
package com.anyapps.phone

import org.json.JSONArray
import org.json.JSONObject

/**
 * DECISION: a group is a name and a list of contact ids, stored as one JSON object in the app's settings. Because the
 * groups never touch Android's own contact groups, they cannot clash with Google or SIM contacts, and a restore from a
 * backup cannot change them.
 */
object Groups {
    // PERFORMANCE: every contact row asks which groups it is in while it is drawn. Parsing the saved text again for each row
    // made scrolling heavy, so the parsed result is kept until the saved text changes.
    private var cachedRaw: String? = null
    private var cachedObj = JSONObject()

    private fun load(): JSONObject {
        val raw = Prefs.groupsRaw
        if (raw != cachedRaw) {
            cachedObj = try { JSONObject(raw) } catch (e: Exception) { JSONObject() }
            cachedRaw = raw
        }
        return cachedObj
    }

    private fun save(o: JSONObject) {
        Prefs.groupsRaw = o.toString()
    }

    fun names(): List<String> {
        val out = ArrayList<String>()
        val it = load().keys()
        while (it.hasNext()) out.add(it.next())
        return out.sortedBy { it.lowercase() }
    }

    /** Creates a group. False when the name is blank or already used. */
    fun add(name: String): Boolean {
        val n = name.trim()
        val o = load()
        if (n.isEmpty() || o.has(n)) return false
        o.put(n, JSONArray())
        save(o)
        return true
    }

    fun rename(old: String, new: String): Boolean {
        val n = new.trim()
        val o = load()
        if (n.isEmpty() || !o.has(old) || (n != old && o.has(n))) return false
        val members = o.optJSONArray(old) ?: JSONArray()
        o.remove(old)
        o.put(n, members)
        save(o)
        return true
    }

    fun delete(name: String) {
        val o = load()
        o.remove(name)
        save(o)
    }

    fun members(name: String): Set<Long> {
        val a = load().optJSONArray(name) ?: return emptySet()
        val out = HashSet<Long>()
        for (i in 0 until a.length()) out.add(a.optLong(i))
        return out
    }

    fun setMembers(name: String, ids: Set<Long>) {
        val o = load()
        if (!o.has(name)) return
        val a = JSONArray()
        for (id in ids) a.put(id)
        o.put(name, a)
        save(o)
    }

    /** The names of every group a contact is in. */
    fun namesFor(contactId: Long): List<String> {
        val o = load()
        val out = ArrayList<String>()
        val it = o.keys()
        while (it.hasNext()) {
            val n = it.next()
            val a = o.optJSONArray(n) ?: continue
            for (i in 0 until a.length()) if (a.optLong(i) == contactId) { out.add(n); break }
        }
        return out.sortedBy { it.lowercase() }
    }

    /** The text of the Groups sub-tab: each group with its number of members. */
    fun summary(): String {
        val ns = names()
        if (ns.isEmpty()) return "No groups yet.\nMake one in Settings > Groups."
        return ns.joinToString("\n") { "$it  (${members(it).size})" } + "\n\nManage groups in Settings > Groups."
    }
}
