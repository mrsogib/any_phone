/*
 * File: CallPlacer.kt
 * WHAT: Starts an outgoing call and decides which SIM to use.
 * WHY:  [OWNER] Dual-SIM: the owner usually calls with a default SIM but sometimes needs the other, so all four
 *       ways are available in Settings and apply everywhere a call can start (keypad, swipe, menus):
 *         1. default SIM (the keypad's Call button can be long-pressed for the other SIM)
 *         2. ask every time
 *         3. remember the last SIM used for each number
 *         4. two call buttons on the keypad (SIM 1 / SIM 2)
 *       Phones with one SIM skip all of this and just call.
 * TAGS: [OWNER] SIM modes. [COMMON] placing the call itself and asking for the call permission.
 */
package com.anyapps.phone
// USES (platform APIs, no third-party libraries): Activity, AlertDialog, Bundle, Manifest, PackageManager, PhoneAccountHandle, TelecomManager, Uri

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager

object CallPlacer {

    /**
     * [forced] = a SIM chosen explicitly (two-button mode, long-press, or the "ask" dialog).
     * [onPlaced] runs after the call was handed to Android (the keypad uses it to clear its digits).
     */
    fun call(act: Activity, number: String, forced: PhoneAccountHandle? = null, onPlaced: (() -> Unit)? = null) {
        val n = number.trim()
        if (n.isEmpty()) return
        if (act.checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            act.requestPermissions(arrayOf(Manifest.permission.CALL_PHONE), 91)
            act.toast("Allow calling, then try again")
            return
        }
        if (forced != null) {
            place(act, n, forced, onPlaced)
            return
        }
        val slots = Sims.active(act)
        if (slots.size < 2) {
            place(act, n, null, onPlaced)   // one SIM: the phone's own choice
            return
        }
        when (Prefs.simMode) {
            SimMode.ASK -> ask(act, n, slots, onPlaced)
            SimMode.LAST -> {
                val last = Prefs.lastSim(matchKey(n))
                val h = slots.firstOrNull { it.key == last }?.handle ?: defaultHandle(slots)
                place(act, n, h, onPlaced)
            }
            else -> place(act, n, defaultHandle(slots), onPlaced)
        }
    }

    fun defaultHandle(slots: List<Sims.Slot>): PhoneAccountHandle =
        (slots.firstOrNull { it.index == Prefs.defaultSlot } ?: slots.first()).handle

    private fun ask(act: Activity, n: String, slots: List<Sims.Slot>, onPlaced: (() -> Unit)?) {
        val items = slots.map { s ->
            val extra = listOf(s.carrier, s.number).filter { it.isNotBlank() }.joinToString(" \u00B7 ")
            if (extra.isEmpty()) s.label else "${s.label}  ($extra)"
        }.toTypedArray()
        AlertDialog.Builder(act)
            .setTitle("Call with")
            .setItems(items) { _, i -> place(act, n, slots[i].handle, onPlaced) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun place(act: Activity, n: String, h: PhoneAccountHandle?, onPlaced: (() -> Unit)?) {
        try {
            val tm = act.getSystemService(TelecomManager::class.java)
            val extras = Bundle()
            if (h != null) extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, h)
            tm.placeCall(Uri.fromParts("tel", n, null), extras)
            if (h != null) Prefs.setLastSim(matchKey(n), Sims.keyOf(h))
            onPlaced?.invoke()
        } catch (e: SecurityException) {
            act.toast("Calling is not allowed yet. Open Settings > Setup.")
        } catch (e: Exception) {
            act.toast("Could not place the call")
        }
    }
}
