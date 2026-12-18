/*
 * File: ContactActions.kt
 * WHAT: The dialogs behind "Copy to...", "Move to..." and "Delete" for contacts, shared by the Contacts list
 *       (select several) and the contact page (one contact).
 * WHY:  [OWNER] "Selected contacts can be copied or moved to any source from any source." Both screens need the same
 *       steps (pick a place, do the work in the background, report the result), so they live here once.
 * HOW:  ContactStore does the real work; this file only asks questions and shows the outcome.
 */
package com.anyapps.phone
// USES: AlertDialog, Manifest.permission.GET_ACCOUNTS

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager

object ContactActions {
    private const val REQ_ACCOUNTS = 77
    private var afterPermission: (() -> Unit)? = null

    /** Called by BaseActivity when the answer to the "accounts" permission question arrives. */
    fun onPermissionResult(requestCode: Int) {
        if (requestCode != REQ_ACCOUNTS) return
        val next = afterPermission
        afterPermission = null
        next?.invoke()
    }

    /**
     * The phone's account list (which holds the Google accounts) needs the "accounts" permission. It is asked for once, with a
     * plain explanation, the first time the owner copies or moves contacts; "Skip" still works with the accounts that already
     * hold contacts. [then] runs after the answer in every case.
     */
    private fun withAccountList(act: Activity, then: () -> Unit) {
        val granted = act.checkSelfPermission(Manifest.permission.GET_ACCOUNTS) == PackageManager.PERMISSION_GRANTED
        if (granted || Prefs.askedAccounts) { then(); return }
        Prefs.askedAccounts = true
        AlertDialog.Builder(act)
            .setTitle("Show Google accounts?")
            .setMessage("To offer your Google accounts as places to copy contacts to, Any Phone needs to see which accounts are on this phone. Nothing is sent anywhere.")
            .setPositiveButton("Allow") { _, _ ->
                afterPermission = then
                act.requestPermissions(arrayOf(Manifest.permission.GET_ACCOUNTS), REQ_ACCOUNTS)
            }
            .setNegativeButton("Skip") { _, _ -> then() }
            .setOnCancelListener { then() }
            .show()
    }

    /** Lists the places a contact can be saved to and calls [onPick] with the chosen one. Used by the new-contact form. */
    fun pickTarget(act: Activity, onPick: (ContactStore.Target) -> Unit) {
        withAccountList(act) {
            Bg.run {
                val targets = ContactStore.targets(act)
                Bg.main {
                    if (act.isFinishing) return@main
                    AlertDialog.Builder(act)
                        .setTitle("Save to")
                        .setItems(targets.map { it.label }.toTypedArray()) { _, i -> onPick(targets[i]) }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            }
        }
    }

    /** Asks where to put [people], then copies or moves them. [done] runs on the main thread when finished. */
    fun transfer(act: Activity, people: List<Person>, move: Boolean, done: () -> Unit) {
        if (people.isEmpty()) return
        withAccountList(act) {
            Bg.run {
                val targets = ContactStore.targets(act)
                Bg.main {
                    if (act.isFinishing) return@main
                    val verb = if (move) "Move" else "Copy"
                    val labels = targets.map { it.label }.toTypedArray()
                    AlertDialog.Builder(act)
                        .setTitle("$verb ${if (people.size == 1) people[0].name else "${people.size} contacts"} to")
                        .setItems(labels) { _, i -> run(act, people, targets[i], move, done) }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            }
        }
    }

    private fun run(act: Activity, people: List<Person>, t: ContactStore.Target, move: Boolean, done: () -> Unit) {
        act.toast(if (move) "Moving..." else "Copying...")
        Bg.run {
            val r = ContactStore.transfer(act, people, t, move)
            Bg.main {
                Avatars.clear()
                val sb = StringBuilder()
                sb.append(if (move) "Moved " else "Copied ").append(r.first)
                if (r.second > 0) sb.append(", ").append(r.second).append(" already there")
                if (r.third > 0) sb.append(", ").append(r.third).append(" failed")
                act.toast(sb.toString())
                done()
            }
        }
    }

    /** Confirms, then deletes the contacts. [OWNER] safety rule: always confirm before deleting. */
    fun delete(act: Activity, people: List<Person>, done: () -> Unit) {
        if (people.isEmpty()) return
        val what = if (people.size == 1) people[0].name else "${people.size} contacts"
        AlertDialog.Builder(act)
            .setMessage("Delete $what? This cannot be undone.")
            .setPositiveButton("Delete") { _, _ ->
                Bg.run {
                    val ok = ContactStore.delete(act, people.map { it.rawId })
                    Bg.main {
                        Avatars.clear()
                        if (!ok) act.toast("Some contacts could not be deleted")
                        done()
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
