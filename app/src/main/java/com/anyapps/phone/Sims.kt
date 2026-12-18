/*
 * File: Sims.kt
 * WHAT: Finds the SIMs that are in the phone right now (SIM 1 / SIM 2, carrier, number when the phone allows)
 *       and keeps a small memory of every SIM ever seen, so call history can still say which SIM took a call
 *       after that SIM has been removed.
 * WHY:  [OWNER] "If a SIM received a call but is later removed, show that SIM's phone number instead of
 *       SIM 1 / SIM 2; when the SIM is put back, show SIM 1 or 2 as normal. Detect the number automatically
 *       and let me type it if it is missing."
 *       The call log stores only an opaque account id per call. While a SIM is inserted we record
 *       "this id = slot N, number X". Later, if the id is no longer active, we show the saved number.
 * LIMITS: Android itself decides what the account id looks like (older versions: the SIM card serial;
 *       Android 13+: a subscription number). Some phones also hide the SIM's own phone number. That is why
 *       the owner can type the number in Settings -> SIM numbers. This could not be tested on a real device here.
 * TAGS: [OWNER] everything about removed-SIM naming. [COMMON] listing active SIMs.
 */
package com.anyapps.phone
// USES (platform APIs, no third-party libraries): Build, Context, JSONObject, PhoneAccountHandle, SubscriptionInfo, SubscriptionManager, TelecomManager, TelephonyManager

import android.content.Context
import android.os.Build
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import org.json.JSONObject

object Sims {

    /** A SIM that is in the phone right now. */
    class Slot(val handle: PhoneAccountHandle, val index: Int, val carrier: String, val number: String, val tint: Int = 0, val subId: Int = -1) {
        val label: String get() = "SIM ${index + 1}"
        val key: String get() = keyOf(handle)
    }

    fun keyOf(h: PhoneAccountHandle): String = keyOf(h.componentName.flattenToString(), h.id)
    fun keyOf(component: String, id: String): String = "$component|$id"

    /** SIMs currently usable for calls, ordered SIM 1, SIM 2. Empty if the permission is missing. */
    fun active(ctx: Context): List<Slot> {
        val tm = ctx.getSystemService(TelecomManager::class.java) ?: return emptyList()
        val handles: List<PhoneAccountHandle> = try {
            tm.callCapablePhoneAccounts
        } catch (e: SecurityException) {
            return emptyList()
        }
        val sm = ctx.getSystemService(SubscriptionManager::class.java)
        val subs: List<SubscriptionInfo> = try {
            sm?.activeSubscriptionInfoList ?: emptyList()
        } catch (e: SecurityException) {
            emptyList()
        }
        val out = ArrayList<Slot>()
        handles.forEachIndexed { i, h ->
            val sub = matchSub(ctx, h, subs)
            if (sub != null) {
                out.add(Slot(h, sub.simSlotIndex.coerceAtLeast(0), sub.carrierName?.toString().orEmpty(), numberOf(ctx, sm, sub), sub.iconTint, sub.subscriptionId))
            } else if (subs.isEmpty() && h.componentName.packageName == "com.android.phone") {
                // The phone would not tell us about subscriptions: fall back to list order.
                out.add(Slot(h, i, "", ""))
            }
        }
        return out.sortedBy { it.index }
    }

    fun slotFor(ctx: Context, handle: PhoneAccountHandle?): Slot? {
        if (handle == null) return null
        return active(ctx).firstOrNull { it.handle == handle }
    }

    private fun matchSub(ctx: Context, h: PhoneAccountHandle, subs: List<SubscriptionInfo>): SubscriptionInfo? {
        val asInt = h.id.toIntOrNull()
        if (asInt != null) {
            val m = subs.firstOrNull { it.subscriptionId == asInt }
            if (m != null) return m
        }
        val byIcc = subs.firstOrNull { s ->
            val icc = s.iccId.orEmpty()
            icc.length >= 10 && h.id.contains(icc.take(15))
        }
        if (byIcc != null) return byIcc
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                val t = ctx.getSystemService(TelephonyManager::class.java)?.createForPhoneAccountHandle(h)
                val sid = t?.subscriptionId
                if (sid != null) {
                    val m = subs.firstOrNull { it.subscriptionId == sid }
                    if (m != null) return m
                }
            } catch (e: Exception) {
                // ignore: fall through to "not found"
            }
        }
        return null
    }

    /**
     * WHAT: asks the phone for this SIM's own phone number, trying every way Android offers, one after the other.
     * WHY:  [OWNER] "can the app collect SIM numbers automatically, or does it depend on the user?" It tries by itself first:
     *       1. Android 13+: SubscriptionManager.getPhoneNumber (needs READ_PHONE_NUMBERS, which Setup asks for)
     *       2. the number stored on the subscription record (older phones)
     *       3. TelephonyManager.getLine1Number for that exact SIM
     *       [ANDROID-LIMIT] A SIM only knows its own number if the mobile operator wrote it onto the card; many operators
     *       do not, so all three can come back empty. Only then does the app ask the owner (once per SIM, see Dialogs).
     */
    private fun numberOf(ctx: Context, sm: SubscriptionManager?, sub: SubscriptionInfo): String {
        var found = ""
        try {
            if (Build.VERSION.SDK_INT >= 33) found = sm?.getPhoneNumber(sub.subscriptionId).orEmpty()
        } catch (e: Exception) {
            // permission missing or not supported: try the next way
        }
        if (found.isBlank()) {
            try {
                @Suppress("DEPRECATION")
                found = sub.number.orEmpty()
            } catch (e: Exception) {
                // try the next way
            }
        }
        if (found.isBlank() && Build.VERSION.SDK_INT >= 24) {      // createForSubscriptionId needs Android 7
            try {
                @Suppress("DEPRECATION")
                found = ctx.getSystemService(TelephonyManager::class.java)?.createForSubscriptionId(sub.subscriptionId)?.line1Number.orEmpty()
            } catch (e: Exception) {
                // try nothing more: the owner will be asked
            }
        }
        return found.trim()
    }

    /**
     * [OWNER] The owner's own phone number for the SIM that carries a call: the number typed in Settings wins,
     * then the number the phone revealed, else "". Used for the caller/receiver parts of recording file names.
     */
    fun ownNumber(ctx: Context, handle: PhoneAccountHandle?): String {
        if (handle == null) return ""
        val e = loadReg().optJSONObject(keyOf(handle))
        val typed = e?.optString("user").orEmpty()
        if (typed.isNotBlank()) return typed
        val live = active(ctx).firstOrNull { it.handle == handle }
        if (live != null && live.number.isNotBlank()) return live.number
        return e?.optString("auto").orEmpty()
    }

    // ---- registry of every SIM ever seen ----------------------------------------------------

    private fun loadReg(): JSONObject = try {
        JSONObject(Prefs.simRegistry)
    } catch (e: Exception) {
        JSONObject()
    }

    /** Remember the SIMs that are in the phone now. Called whenever a call starts and when the app opens. */
    fun record(ctx: Context) {
        val act = active(ctx)
        if (act.isEmpty()) return
        val reg = loadReg()
        for (s in act) {
            val o = reg.optJSONObject(s.key) ?: JSONObject()
            o.put("slot", s.index + 1)
            if (s.subId >= 0) o.put("sub", s.subId)          // the subscription number: contacts of a SIM name it too ("USIM5")
            if (s.number.isNotBlank()) o.put("auto", s.number)
            if (!o.has("user")) o.put("user", "")
            reg.put(s.key, o)
        }
        Prefs.simRegistry = reg.toString()
    }

    class Entry(val key: String, val slot: Int, val auto: String, val user: String, val active: Boolean) {
        val number: String get() = user.ifBlank { auto }
    }

    /** For Settings -> SIM numbers. */
    fun entries(ctx: Context): List<Entry> {
        val reg = loadReg()
        val activeKeys = active(ctx).map { it.key }.toSet()
        val out = ArrayList<Entry>()
        val keyIt = reg.keys()
        while (keyIt.hasNext()) {
            val k = keyIt.next()
            val o = reg.optJSONObject(k) ?: continue
            out.add(Entry(k, o.optInt("slot", 0), o.optString("auto"), o.optString("user"), k in activeKeys))
        }
        return out.sortedBy { it.slot }
    }

    /** [OWNER] The owner types the number of a SIM when the phone does not reveal it. */
    fun setUserNumber(key: String, number: String) {
        val reg = loadReg()
        val o = reg.optJSONObject(key) ?: return
        o.put("user", number.trim())
        reg.put(key, o)
        Prefs.simRegistry = reg.toString()
    }

    /**
     * DECISION: a SIM that is new in the phone (a swap or a change) and whose own number could not be read is asked about
     * once. Reading the number from the phone is always tried first; this list only holds the SIMs where that failed.
     */
    fun needNumber(ctx: Context): List<Entry> {
        record(ctx)
        val asked = Prefs.simAsked.split(",").toSet()
        return entries(ctx).filter { it.active && it.number.isBlank() && it.key !in asked }
    }

    fun markAsked(keys: List<String>) {
        Prefs.simAsked = (Prefs.simAsked.split(",").filter { it.isNotBlank() } + keys).distinct().joinToString(",")
    }

    // ---- contacts that live on a SIM card -----------------------------------------------------
    // [OWNER] A SIM contact's account is named by the phone: "SIM1", "SIM2", or something odd like "USIM5". The number in the
    // name is not always the slot: on many phones it is the SUBSCRIPTION number, and a SIM that has been taken out (or swapped)
    // leaves contacts behind under its old number. Showing "USIM 5" meant nothing to the owner, so the tag is worked out here.

    /** What a SIM contact account is, resolved. [slot] is 1 or 2 when the SIM is in the phone; 0 when it is not. */
    class SimTag(val slot: Int, val text: String)

    private var tagStamp = 0L
    private var tagActive: List<Slot> = emptyList()

    /** The SIMs in the phone, remembered for a few seconds, because a long contact list asks for many tags at once. */
    private fun activeCached(): List<Slot> {
        val now = System.currentTimeMillis()
        if (now - tagStamp > 5000) {
            tagActive = try { active(App.instance) } catch (e: Exception) { emptyList() }
            tagStamp = now
        }
        return tagActive
    }

    /**
     * DECISION [OWNER]: a SIM contact account is always shown as plain "SIM 1" or "SIM 2", whatever odd name the phone or the
     * SIM brand gave it ("USIM5" was the owner's new SIM 2). In this order:
     *   1. the number in the name is the subscription number of a SIM in the phone -> that SIM's slot
     *   2. the name is plainly "SIM1" / "SIM2" ("USIM2"...) -> that slot
     *   3. any other name: the odd names are paired, highest number first, with the slots (newest SIM first), no clear name claimed (so one odd name
     *      and one free slot gives that slot); if nothing is free, the first odd name is SIM 1 and the next SIM 2.
     * Why: the owner asked for exactly this ("if the brand messed up something, just name them like normal SIM 1 / SIM 2").
     */
    fun simTag(accountName: String): SimTag {
        val slot = slotFor(accountName)
        return SimTag(if (slot in activeCached().map { it.index + 1 }) slot else 0, "SIM $slot")
    }

    private fun numberIn(name: String): Int? = Regex("\\d+").find(name)?.value?.toIntOrNull()

    /** The clear cases only (steps 1 and 2); 0 when the name needs pairing. */
    private fun clearSlot(name: String, act: List<Slot>): Int {
        val n = numberIn(name) ?: return 0
        act.firstOrNull { it.subId == n }?.let { return it.index + 1 }
        if (n in 1..2 && Regex("(?i)^u?sim\\s*\\d$").matches(name.trim())) return n
        return 0
    }

    // PERFORMANCE: the pairing below looks at every SIM contact account. It is worked out once for all names and kept until the SIM list
    // or the contact list changes (before, it was repeated for every SIM contact on screen).
    private var pairKey = 0L
    private var pairMap: Map<String, Int> = emptyMap()

    private fun slotFor(name: String): Int {
        val act = activeCached()
        val key = tagStamp * 31 + System.identityHashCode(ContactsRepo.all)
        if (key != pairKey) {
            val names = ContactsRepo.all.filter { ContactsRepo.isSimAccount(it.account) }.map { it.accountName }.distinct()
            val result = HashMap<String, Int>()
            val claimed = HashSet<Int>()
            for (n in names) clearSlot(n, act).let { if (it != 0) { result[n] = it; claimed.add(it) } }
            val odd = names.filter { it !in result }.sortedByDescending { numberIn(it) ?: -1 }
            val free = (act.sortedByDescending { it.subId }.map { it.index + 1 } + listOf(1, 2)).distinct().filter { it !in claimed }
            for ((i, n) in odd.withIndex()) result[n] = free.getOrNull(i) ?: if (i == 0) 1 else 2
            pairMap = result
            pairKey = key
        }
        return pairMap[name] ?: clearSlot(name, act).takeIf { it != 0 } ?: 1
    }

    /** A frozen view used while building a long list, so SIMs are looked up once, not once per row. */
    // DECISION: while a SIM is inserted, its row shows SIM 1 or SIM 2. When it is not inserted, the row shows
    // the SIM's own number (saved when it was seen, or typed by the owner). Why: the owner asked for this, and a
    // removed SIM's number is more useful than a generic label.
    class Snapshot(private val active: List<Slot>, private val reg: JSONObject) {
        /** The owner's own number for the SIM that carried a call: typed, else read from the phone, else saved earlier. */
        fun numberFor(accountId: String, component: String): String {
            if (accountId.isBlank()) return ""
            val key = keyOf(component, accountId)
            val e = reg.optJSONObject(key)
            val typed = e?.optString("user").orEmpty()
            if (typed.isNotBlank()) return typed
            val live = active.firstOrNull { it.key == key }
            if (live != null && live.number.isNotBlank()) return live.number
            return e?.optString("auto").orEmpty()
        }

        fun label(accountId: String, component: String): String {
            if (accountId.isBlank()) return ""
            val key = keyOf(component, accountId)
            val live = active.firstOrNull { it.key == key }
            if (live != null) return live.label
            val e = reg.optJSONObject(key) ?: return ""
            val num = e.optString("user").ifBlank { e.optString("auto") }
            return if (num.isNotBlank()) num else "Removed SIM"
        }
    }

    fun snapshot(ctx: Context): Snapshot = Snapshot(active(ctx), loadReg())
}
