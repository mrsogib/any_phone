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
    class Slot(val handle: PhoneAccountHandle, val index: Int, val carrier: String, val number: String, val tint: Int = 0) {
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
                out.add(Slot(h, sub.simSlotIndex.coerceAtLeast(0), sub.carrierName?.toString().orEmpty(), numberOf(sm, sub), sub.iconTint))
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

    private fun numberOf(sm: SubscriptionManager?, sub: SubscriptionInfo): String {
        return try {
            if (Build.VERSION.SDK_INT >= 33) {
                sm?.getPhoneNumber(sub.subscriptionId).orEmpty()
            } else {
                @Suppress("DEPRECATION")
                val n = sub.number
                n.orEmpty()
            }
        } catch (e: Exception) {
            ""
        }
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
