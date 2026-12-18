/*
 * File: Suggest.kt
 * WHAT: The candidates the dial pad offers while you type: saved contacts AND numbers that are only in the call history
 *       (unknown callers, numbers dialled once and never saved).
 * WHY:  [OWNER] "The search must go through contacts as well as the unknown numbers from the call history", and "the very
 *       recent number is not showing up". Before, the dial pad searched saved contacts only, so an unknown number never
 *       appeared. Now the call history is read into a list of distinct numbers (newest first), and that list is refreshed
 *       - every time the main screen loads its data, and
 *       - 1.5 s and 5 s after every call ends (the phone writes the call into its log a moment later, see CallService).
 * HOW:  a number that is already a saved contact is skipped (the contact is offered instead, with its name). Each remaining
 *       number becomes a "pretend" Person flagged `unsaved` (shown with the number as its name, never written anywhere), so
 *       the same list row shows both kinds.
 * TAGS: [OWNER] search includes unknown numbers; list refreshed after each call. [COMMON] the rest.
 */
package com.anyapps.phone
// USES (platform APIs, no third-party libraries): Context, Handler, Looper, Phone

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract.CommonDataKinds.Phone

object Suggest {
    /** Distinct numbers of the call history, newest first (at most [MAX_NUMBERS]). */
    @Volatile
    private var numbers: List<String> = emptyList()
    private val made = HashMap<String, Person>()      // one pretend Person per number, reused between key presses
    private const val MAX_NUMBERS = 400

    /** Rebuilds the number list from already-read call-log rows (used by the main screen, which has them). */
    fun setCalls(raws: List<CallLogRepo.Raw>) {
        val seen = LinkedHashSet<String>()
        for (r in raws) {
            if (r.number.isBlank()) continue              // private / hidden numbers cannot be dialled back
            seen.add(r.number)
            if (seen.size >= MAX_NUMBERS) break
        }
        numbers = seen.toList()
    }

    /** Reads the call log again in the background, then runs [done] on the main thread. */
    fun refresh(ctx: Context, done: () -> Unit = {}) {
        val app = ctx.applicationContext
        Bg.run {
            val raws = CallLogRepo.read(app)
            setCalls(raws)
            Bg.main { done() }
        }
    }

    /**
     * [OWNER] The phone writes a finished call into the call log slightly AFTER the call ends, so one read right at the end can
     * miss it. Two more reads follow. [done] runs after each one.
     */
    fun refreshAfterCall(ctx: Context, done: () -> Unit = {}) {
        val h = Handler(Looper.getMainLooper())
        h.postDelayed({ refresh(ctx, done) }, 1500)
        h.postDelayed({ refresh(ctx, done) }, 5000)
    }

    private fun pretend(number: String): Person = made.getOrPut(number) {
        Person(-1L, 0L, "", "", number, listOf(PhoneNum(number, Phone.TYPE_OTHER, "")), "", "", false, true)
    }

    /**
     * The matches for what is typed: saved contacts first (as before), then call-history numbers that are not saved.
     * Room is kept for up to 10 unknown numbers, so a long list of contacts can never hide the number just called.
     */
    fun find(typed: String): List<Person> {
        if (typed.isEmpty()) return emptyList()
        val contacts = T9.find(ContactsRepo.visible(), typed)
        val unknown = ArrayList<Person>()
        for (n in numbers) {
            val clean = n.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
            if (!clean.contains(typed)) continue
            if (ContactsRepo.personFor(n) != null) continue     // it is a saved contact: offered above, with its name
            unknown.add(pretend(n))
            if (unknown.size >= 10) break
        }
        return contacts.take(40 - unknown.size) + unknown
    }
}
