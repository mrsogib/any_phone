/*
 * File: Util.kt
 * WHAT: Small shared helpers: background/main-thread runner, number and date formatting,
 *       keypad letter search (T9), dp conversion, toast.
 * WHY:  Reading contacts and the call log can take a moment on big phones, so it must never run
 *       on the main thread (the screen would freeze). Everything else here is repeated logic
 *       that would otherwise be copied into several screens.
 * TAGS: [OWNER] number formatting while typing, T9 letter search, day headings.
 *       [COMMON] threading, dp, toast.
 */
package com.anyapps.phone
// USES (platform APIs, no third-party libraries): Calendar, Context, Date, Executors, Handler, Locale, Looper, PhoneNumberUtils, SimpleDateFormat, TelephonyManager, Toast, View

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import android.view.View
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/** [COMMON] Run slow work off the main thread, then hop back to update the screen. */
object Bg {
    private val pool = Executors.newFixedThreadPool(3)
    private val ui = Handler(Looper.getMainLooper())

    fun run(job: () -> Unit) {
        pool.execute {
            try {
                job()
            } catch (e: Exception) {
                // A failed background read must never crash the app; the screen simply stays as it was.
            }
        }
    }

    fun main(job: () -> Unit) {
        ui.post { job() }
    }
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
fun View.dp(v: Int): Int = context.dp(v)
fun Context.toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

/**
 * WHAT: a short key used to match a phone number with a contact.
 * WHY:  the same person can appear as 017xxxxxxxx, +88017xxxxxxxx or 017-xxx-xxxx. Comparing only the
 *       last 8 digits makes all of those match without a heavy phone-number library.
 */
fun matchKey(number: String): String {
    val d = number.filter { it.isDigit() }
    return if (d.length > 8) d.takeLast(8) else d
}

fun digitsAndPlus(s: String): String = s.filter { it.isDigit() || it == '+' }

object Fmt {
    /**
     * [OWNER] "Format the number as you type": groups the digits the way the phone's own country does.
     * Uses the platform formatter (no library). Codes with * or # (such as *123#) are left untouched.
     */
    fun typed(raw: String): String {
        if (!Prefs.formatTyping || raw.isEmpty()) return raw
        if (raw.any { it == '*' || it == '#' }) return raw
        return try {
            PhoneNumberUtils.formatNumber(raw, country()) ?: raw
        } catch (e: Exception) {
            raw
        }
    }

    private fun country(): String {
        val tm = App.instance.getSystemService(TelephonyManager::class.java)
        val iso = (tm?.networkCountryIso ?: "").uppercase(Locale.ROOT)
        return iso.ifBlank { Locale.getDefault().country.ifBlank { "US" } }
    }

    fun time(ms: Long): String = android.text.format.DateFormat.getTimeFormat(App.instance).format(Date(ms))

    /** [OWNER] Heading used to separate Recent entries of different days: Today, Yesterday, then a date. */
    fun day(ms: Long): String {
        val d = dayStart(ms)
        val today = dayStart(System.currentTimeMillis())
        val yest = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }.timeInMillis
        return when (d) {
            today -> "Today"
            dayStart(yest) -> "Yesterday"
            else -> SimpleDateFormat("EEE, d MMM yyyy", Locale.getDefault()).format(Date(ms))
        }
    }

    fun dayStart(ms: Long): Long {
        val c = Calendar.getInstance()
        c.timeInMillis = ms
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    fun duration(sec: Long): String {
        val s = if (sec < 0) 0 else sec
        val h = s / 3600
        val m = (s % 3600) / 60
        val r = s % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, r) else String.format(Locale.US, "%02d:%02d", m, r)
    }
}

/**
 * [OWNER] T9 letter search on the keypad: typing 5-2-5 finds "Jak..." because J, A, K sit on keys 5, 2, 5.
 * WHY: lets the owner find a contact from the keypad without switching to the Contacts tab.
 */
object T9 {
    // letters a..z mapped to their phone key
    private const val MAP = "22233344455566677778889999"

    /**
     * DECISION: Bangla letters sit on the keys the way a traditional feature-phone Bangla keypad has them
     * (read from the owner's photo): 2 অ-ঋ, 3 এ-ঔ, 4 ক-ঙ, 5 চ-ঞ, 6 ট-ণ, 7 ত-ন, 8 প-ম, 9 য-স, 0 হ-ৎ, 1 ং ঃ ঁ.
     * Each range is the Bangla alphabet in its usual order. Vowel signs (া ি ী ু ূ ৃ ে ৈ ো ৌ) and the hasanta (্)
     * are skipped, so a name is matched on its base letters, the way a feature phone types them.
     */
    val BANGLA_KEYS = mapOf(
        '2' to "অআইঈউঊঋ",
        '3' to "এঐওঔ",
        '4' to "কখগঘঙ",
        '5' to "চছজঝঞ",
        '6' to "টঠডঢণ",
        '7' to "তথদধন",
        '8' to "পফবভম",
        '9' to "যরলশষস",
        '0' to "হ\u09DC\u09DD\u09DF\u09CE",       // হ ড় ঢ় য় ৎ
        '1' to "\u0982\u0983\u0981"                // ং ঃ ঁ
    )

    private val bnIndex: Map<Char, Char> by lazy {
        val m = HashMap<Char, Char>()
        for ((key, letters) in BANGLA_KEYS) for (c in letters) m[c] = key
        m
    }

    /** The key sequence a name is typed with: English and Bangla letters become keys, digits stay as they are. */
    fun digits(s: String): String {
        val sb = StringBuilder()
        for (ch in s.lowercase()) {
            when {
                ch in 'a'..'z' -> sb.append(MAP[ch - 'a'])
                ch.isDigit() -> sb.append(ch.digitToInt())      // also turns Bangla digits into 0-9
                else -> bnIndex[ch]?.let { sb.append(it) }
            }
        }
        return sb.toString()
    }

    /** True when the typed digits match the start of the whole name or the start of any word in it. */
    fun nameMatches(name: String, typed: String): Boolean {
        if (typed.isEmpty()) return false
        if (digits(name).startsWith(typed)) return true
        return name.split(" ", "-", ".").any { digits(it).startsWith(typed) }
    }

    // DECISION: typed letters (English or Bangla) match a name by the start of the name or of any word in it.
    // Bangla letters are not on the dial pad keys, so Bangla search works through the contacts search bar.
    fun textMatches(name: String, typed: String): Boolean {
        val t = typed.trim().lowercase()
        if (t.isEmpty()) return false
        val n = name.lowercase()
        return n.startsWith(t) || n.split(" ", "-", ".").any { it.startsWith(t) }
    }

    // DECISION: * and # count as search characters, so a typed * or # matches numbers that contain them
    // (for example stored USSD codes). Name matching still uses digits only, because letters map to keys there.
    fun find(list: List<Person>, typed: String): List<Person> {
        val plain = typed.all { it.isDigit() }
        return list.filter { p ->
            p.numbers.any { n -> n.value.filter { c -> c.isDigit() || c == '+' || c == '*' || c == '#' }.contains(typed) } ||
                (plain && nameMatches(p.name, typed)) || (!plain && textMatches(p.name, typed))
        }.take(40)
    }
}
