/*
 * File: KeypadPanel.kt
 * WHAT: The dial pad that slides over the lists when the floating keypad button is pressed.
 * WHY:  Everything the owner asked for the keypad lives here:
 *       - [OWNER] NO hide / close button: the phone's Back button closes it (MainActivity handles Back).
 *       - [OWNER] backspace sits at the right end of the number row (long-press clears everything).
 *       - [OWNER] paste a copied number (clipboard icon at the left of the number row).
 *       - [OWNER] the typed number is formatted as you type (can be switched off in Settings).
 *       - [OWNER] T9: typing letters' keys lists matching contacts above the keys.
 *       - [OWNER] "Add to contacts" for a typed number that is not saved yet.
 *       - [OWNER] key press sound and vibration, each switchable in Settings.
 *       - [OWNER] dual-SIM calling: one Call button (long-press = other SIM) or two SIM buttons, per Settings.
 * TAGS: [OWNER] as listed. [COMMON] digit entry, backspace, call button.
 */
package com.anyapps.phone
// USES (platform APIs, no third-party libraries): Activity, AudioManager, ClipboardManager, ContactsContract, Context, Gravity, HapticFeedbackConstants, ImageView, Intent, LinearLayout, ListView, PhoneAccountHandle, TextView, ToneGenerator, View

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.provider.ContactsContract
import android.telecom.PhoneAccountHandle
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView

class KeypadPanel(private val act: Activity, private val actions: RowActions) : LinearLayout(act) {

    /** What has been typed so far. */
    var digits: String = ""
        private set

    private val display = android.widget.EditText(act)
    private var guard = false            // true while the code itself changes the text, so the text watcher ignores it
    private val EXACT_COLOR = 0xFF455A64.toInt()   // the exact-call button: a colour no SIM uses
    private val addBtn = act.textBtn("Add to contacts", Pal.accent) { addToContacts() }
    private val results = ListView(act)
    private val callRow = LinearLayout(act)
    private val hint = act.tv("", 12f, Pal.dim)
    private var tone: ToneGenerator? = null
    // The number of the top suggestion, used by the SIM 1 and SIM 2 call buttons.
    private var topNumber: String? = null

    private val adapter = ItemsAdapter(
        1, { 0 }, { PersonRow(act, actions) }, { v, item -> (v as PersonRow).bind(item as Person) }
    )

    init {
        orientation = VERTICAL
        setBackgroundColor(Pal.bg)
        visibility = GONE
        isClickable = true                   // swallow touches so the list underneath does not scroll

        // matches from T9 / number search
        results.divider = android.graphics.drawable.ColorDrawable(Pal.line)
        results.dividerHeight = 1
        results.adapter = adapter
        addView(results, LinearLayout.LayoutParams(MP, 0, 1f))

        addView(addBtn, LinearLayout.LayoutParams(WP, WP).apply { gravity = Gravity.CENTER_HORIZONTAL })

        // number row: [paste] [ number ] [backspace]
        val numRow = LinearLayout(act)
        numRow.orientation = HORIZONTAL
        numRow.gravity = Gravity.CENTER_VERTICAL
        numRow.setPadding(act.dp(8), act.dp(4), act.dp(8), act.dp(4))
        numRow.addView(iconBtn(Ic.PASTE) { paste() }, LinearLayout.LayoutParams(act.dp(48), act.dp(48)))
        setupDisplay()
        numRow.addView(display, LinearLayout.LayoutParams(0, WP, 1f))
        val back = iconBtn(Ic.BACKSPACE) { backspace() }
        back.setOnLongClickListener { digits = ""; render(0); true }   // hold = clear everything
        numRow.addView(back, LinearLayout.LayoutParams(act.dp(48), act.dp(48)))
        addView(numRow, LinearLayout.LayoutParams(MP, WP))

        // the keys
        addView(act.keyGrid(62) { v, k -> press(v, k) }, LinearLayout.LayoutParams(MP, WP))

        // call button(s)
        callRow.orientation = HORIZONTAL
        callRow.gravity = Gravity.CENTER
        addView(callRow, LinearLayout.LayoutParams(MP, WP).apply { topMargin = act.dp(6) })
        hint.gravity = Gravity.CENTER
        addView(hint, LinearLayout.LayoutParams(MP, WP).apply { bottomMargin = act.dp(8) })
    }

    private fun iconBtn(kind: Ic, onClick: () -> Unit): ImageView {
        val v = ImageView(act)
        v.setImageDrawable(IconDrawable(kind, Pal.dim))
        v.setPadding(act.dp(11), act.dp(11), act.dp(11), act.dp(11))
        v.background = pressBg()
        v.setOnClickListener { onClick() }
        return v
    }

    fun isOpen(): Boolean = visibility == VISIBLE

    /** [prefill] is used when another app asks to dial a number, or to restore digits typed during a call. */
    fun open(prefill: String?) {
        if (prefill != null) digits = prefill
        buildCallRow()
        visibility = VISIBLE
        refresh()
        display.requestFocus()
    }

    fun close() {
        visibility = GONE
        tone?.release()
        tone = null
    }

    // ---- the number box: cursor, selection, copy / cut / paste ------------------------------------
    // DECISION: `digits` always holds the raw keys (digits, +, *, #). The box shows them formatted, so every edit
    // maps the cursor from the formatted text back to a raw position (rawIndex) and forward again (formattedIndex).
    // Why: formatting adds spaces, and without this mapping the cursor and the backspace would land in the wrong place.

    private fun isKeyChar(c: Char) = c.isDigit() || c == '+' || c == '*' || c == '#'

    /** Number of keypad characters before [pos] in the shown text. */
    private fun rawIndex(shown: String, pos: Int): Int =
        shown.take(pos.coerceIn(0, shown.length)).count { isKeyChar(it) }

    /** Position in the shown text that sits just after the [raw]-th keypad character. */
    private fun formattedIndex(shown: String, raw: Int): Int {
        var seen = 0
        for (i in shown.indices) {
            if (seen == raw) return i
            if (isKeyChar(shown[i])) seen++
        }
        return shown.length
    }

    /** The selection as raw positions [start, end]. With no cursor yet it is the end of the number. */
    private fun selection(): IntArray {
        val shown = display.text.toString()
        val a = display.selectionStart
        val b = display.selectionEnd
        if (a < 0 || b < 0) return intArrayOf(digits.length, digits.length)
        return intArrayOf(rawIndex(shown, minOf(a, b)), rawIndex(shown, maxOf(a, b)))
    }

    /**
     * DECISION: the number box is a real text field (owner request). Tap to place the cursor, long-press to select,
     * and copy, cut and paste work from the system menu. The on-screen keys are the only keyboard, so the phone's
     * own keyboard never opens (setShowSoftInputOnFocus(false)).
     */
    private fun setupDisplay() {
        display.gravity = Gravity.CENTER
        display.setSingleLine(true)
        display.background = null
        display.setTextColor(Pal.text)
        display.textSize = 30f
        display.inputType = android.text.InputType.TYPE_CLASS_PHONE
        display.setShowSoftInputOnFocus(false)
        display.isCursorVisible = true
        display.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                if (guard) return
                // The text changed through the system menu (paste, cut): keep only keypad characters and re-format.
                val shown = s?.toString().orEmpty()
                val cursor = rawIndex(shown, display.selectionStart)
                digits = shown.filter { isKeyChar(it) }
                render(cursor.coerceAtMost(digits.length))
            }
        })
    }

    private fun press(v: View, k: String) {
        feedback(v, k)
        val sel = selection()
        digits = digits.substring(0, sel[0]) + k + digits.substring(sel[1])   // replaces a selection, else inserts at the cursor
        render(sel[0] + k.length)
    }

    /** Deletes the selection, or the character before the cursor. Hold the button to clear all. */
    private fun backspace() {
        val sel = selection()
        var start = sel[0]
        val end = sel[1]
        if (start == end) {
            if (start == 0) return
            start -= 1
        }
        digits = digits.removeRange(start, end)
        render(start)
    }

    /** [OWNER] paste a copied number; anything that is not a digit, +, * or # is dropped. */
    private fun paste() {
        val cm = act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString().orEmpty()
        val clean = text.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        if (clean.isEmpty()) act.toast("Nothing to paste") else {
            val sel = selection()
            digits = digits.substring(0, sel[0]) + clean + digits.substring(sel[1])
            render(sel[0] + clean.length)
        }
    }

    /** [OWNER] create a contact, or add the number to an existing contact - the phone's contact screen offers both. */
    private fun addToContacts() {
        try {
            val i = Intent(Intent.ACTION_INSERT_OR_EDIT)
            i.type = ContactsContract.Contacts.CONTENT_ITEM_TYPE
            i.putExtra(ContactsContract.Intents.Insert.PHONE, digits)
            act.startActivity(i)
        } catch (e: Exception) {
            act.toast("No contacts app found")
        }
    }

    private fun refresh() = render(digits.length)

    /** Shows [digits] formatted, puts the cursor after the [cursorRaw]-th key, then updates matches and buttons. */
    private fun render(cursorRaw: Int) {
        guard = true
        val shown = Fmt.typed(digits)
        if (display.text.toString() != shown) display.setText(shown)
        display.setSelection(formattedIndex(shown, cursorRaw.coerceIn(0, digits.length)))
        guard = false
        display.textSize = when {
            digits.length > 16 -> 20f
            digits.length > 12 -> 24f
            else -> 30f
        }
        val found = if (digits.isEmpty()) emptyList() else T9.find(ContactsRepo.visible(), digits)
        adapter.set(found)
        topNumber = found.firstOrNull()?.let { p -> (p.numbers.firstOrNull { it.value.contains(digits) } ?: p.numbers.firstOrNull())?.value }
        buildCallRow()
        addBtn.visibility = if (digits.length >= 3 && ContactsRepo.personFor(digits) == null) VISIBLE else GONE
    }

    /** [OWNER] Settings decide whether keys beep and vibrate. */
    private fun feedback(v: View, k: String) {
        if (Prefs.keyVibrate) {
            @Suppress("DEPRECATION")
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING)
        }
        if (Prefs.keySound) {
            try {
                if (tone == null) tone = ToneGenerator(AudioManager.STREAM_DTMF, 70)
                val t = when (k) {
                    "*" -> ToneGenerator.TONE_DTMF_S
                    "#" -> ToneGenerator.TONE_DTMF_P
                    "+" -> ToneGenerator.TONE_DTMF_0
                    else -> ToneGenerator.TONE_DTMF_0 + (k[0] - '0')
                }
                tone?.startTone(t, 110)
            } catch (e: RuntimeException) {
                // some phones cannot create the tone generator: keys simply stay silent
            }
        }
    }

    /**
     * DECISION (owner layout): with two SIMs the call row always shows three round buttons with a wide gap:
     *   left   - the non-default SIM, a bit smaller: calls the top match (or what is typed) through that SIM
     *   middle - the default SIM, the biggest:       calls the top match (or what is typed) through that SIM
     *   right  - exact call, same size as the left one, its own colour: calls exactly what is typed through the
     *            default SIM; hold it to use the other SIM
     * With one SIM only the single call button is shown.
     */
    private fun buildCallRow() {
        callRow.removeAllViews()
        val slots = Sims.active(act)
        hint.text = ""
        if (slots.size < 2) {
            val only = RoundBtn(act, Ic.PHONE, "", Pal.green, 68)
            only.setOnClickListener { place(null) }
            callRow.addView(only, LinearLayout.LayoutParams(WP, WP))
            return
        }
        val def = slots.firstOrNull { it.index == Prefs.defaultSlot } ?: slots[0]
        val notDef = slots.firstOrNull { it.handle != def.handle } ?: slots[1]
        val gap = act.dp(22)

        val left = simButton(notDef.index + 1, SimColors.forSlot(notDef.index), 56)
        left.setOnClickListener { placeSuggested(notDef.handle) }
        callRow.addView(left, LinearLayout.LayoutParams(act.dp(56), act.dp(56)).apply { leftMargin = gap; rightMargin = gap })

        val middle = simButton(def.index + 1, SimColors.forSlot(def.index), 72)
        middle.setOnClickListener { placeSuggested(def.handle) }
        callRow.addView(middle, LinearLayout.LayoutParams(act.dp(72), act.dp(72)).apply { leftMargin = gap; rightMargin = gap })

        val exact = RoundBtn(act, Ic.PHONE, "", EXACT_COLOR, 56)
        exact.setOnClickListener { place(null) }
        exact.setOnLongClickListener { place(notDef.handle); true }
        callRow.addView(exact, LinearLayout.LayoutParams(WP, WP).apply { leftMargin = gap; rightMargin = gap })

        hint.text = "Left and middle: top match via that SIM. Right: exact number (hold: other SIM)"
    }

    /** Calls the top match through [h], or what is typed when nothing matches. An empty box fills in the last number. */
    private fun placeSuggested(h: PhoneAccountHandle?) {
        if (digits.isEmpty()) { place(null); return }
        placeNumber(topNumber ?: digits, h)
    }

    // DECISION: a SIM call button is the app icon, small, with the SIM number (1 or 2) above it. Both sit inside
    // the button's own circle, filled with the SIM's colour from Settings. The number is sized to the icon's width.
    private fun simButton(num: Int, color: Int, sizeDp: Int): View {
        val size = act.dp(sizeDp)
        val box = android.widget.FrameLayout(act)
        box.background = android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.OVAL
            setColor(color)
        }
        val iconPx = act.dp(sizeDp / 2)
        val icon = android.widget.ImageView(act)
        icon.setImageResource(R.drawable.ic_launcher_foreground)
        box.addView(icon, android.widget.FrameLayout.LayoutParams(iconPx, iconPx, android.view.Gravity.CENTER))
        val label = act.tv("$num", (sizeDp / 5).toFloat(), android.graphics.Color.WHITE, true)
        label.gravity = android.view.Gravity.CENTER
        box.addView(label, android.widget.FrameLayout.LayoutParams(iconPx, android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            android.view.Gravity.CENTER_HORIZONTAL or android.view.Gravity.TOP).apply { topMargin = act.dp(2) })
        return box.also { it.layoutParams = LinearLayout.LayoutParams(size, size) }
    }

    /** Empty box: fills in the most recent dialled number. Otherwise calls the number in the box. */
    private fun place(h: PhoneAccountHandle?) {
        if (digits.isEmpty()) {
            digits = lastNumber()
            refresh()
            if (digits.isEmpty()) act.toast("No recent number")
            return
        }
        placeNumber(digits, h)
    }

    private fun placeNumber(number: String, h: PhoneAccountHandle?) {
        if (number.isEmpty()) return
        CallPlacer.call(act, number, h) {
            digits = ""
            refresh()
        }
    }

    // DECISION: reads the call log directly (READ_CALL_LOG, granted in Setup). If the permission is missing
    // the result is "" and the user sees "No recent number" instead of a crash.
    /** The newest dialled or received number in the call log, or "" if there is none. */
    private fun lastNumber(): String = try {
        act.contentResolver.query(
            android.provider.CallLog.Calls.CONTENT_URI,
            arrayOf(android.provider.CallLog.Calls.NUMBER), null, null,
            "${android.provider.CallLog.Calls.DATE} DESC"
        )?.use { c -> if (c.moveToFirst()) c.getString(0).orEmpty() else "" } ?: ""
    } catch (e: SecurityException) {
        ""
    }
}
