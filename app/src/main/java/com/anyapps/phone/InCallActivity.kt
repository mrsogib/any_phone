/*
 * File: InCallActivity.kt
 * WHAT: The call screen. One screen for three moments: an incoming call (Answer / Decline), a live call
 *       (mute, speaker, keypad, note, end) and the moment just after a call (call back, add contact, note, close).
 * WHY:  - [OWNER] it appears over the lock screen and wakes the display (manifest: showWhenLocked + turnScreenOn).
 *       - [OWNER] in-call buttons: mute, speaker, keypad, notes. There is NO hold button (owner: not needed).
 *       - [OWNER] the in-call keypad shows the typed digits right above the keys, and those digits are kept
 *         for the main dial pad after the call (see DialState).
 *       - [OWNER] the SIM that carries the call is named next to the timer (SIM 1 / SIM 2).
 *       - [OWNER] the volume keys silence a ringing call. (The power key cannot be read by apps; Android's own
 *         "press power to silence" does that, if the phone offers it.)
 *       - [OWNER] post-call screen: call back, add contact, note.
 *       - [COMMON] screen turns off near the ear (proximity), ticking call timer.
 * TAGS: [OWNER] and [COMMON] as marked inline.
 */
package com.anyapps.phone
// USES (platform APIs, no third-party libraries): AlertDialog, Bundle, Call, CallAudioState, ContactsContract, Context, Gravity, Handler, Intent, KeyEvent, LinearLayout, Looper, PowerManager, TelecomManager, TextView, VideoProfile, View, WindowManager

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.ContactsContract
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

class InCallActivity : BaseActivity() {

    private val h = Handler(Looper.getMainLooper())
    private lateinit var avatar: AvatarView
    private lateinit var nameTv: TextView
    private lateinit var numTv: TextView
    private lateinit var statusTv: TextView
    private lateinit var digitsTv: TextView
    private lateinit var keypadBox: LinearLayout
    private lateinit var ringRow: LinearLayout
    private lateinit var lockHint: TextView        // shown under Answer / Decline while the phone is locked
    private lateinit var actionRow: LinearLayout
    private lateinit var postRow: LinearLayout
    private lateinit var btnMute: RoundBtn
    private lateinit var btnSpeaker: RoundBtn
    private lateinit var btnKeypad: RoundBtn
    private lateinit var btnNote: RoundBtn
    private lateinit var endBtn: RoundBtn
    private lateinit var btnCallBack: RoundBtn
    private lateinit var btnAdd: RoundBtn

    private var keypadOn = false
    private var prox: PowerManager.WakeLock? = null
    private var simFor: Any? = null
    private var simLabel = ""

    private val listener: () -> Unit = { render() }
    private val tick = object : Runnable {
        override fun run() {
            render()
            h.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // [OWNER] show over the lock screen and light up the display
        // DECISION: show over the lock screen. Android 8.1+ uses the new calls; Android 6-8 use window flags.
        if (android.os.Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildUi()
        CallStore.listen(listener)
        render()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        render()
    }

    override fun onResume() {
        super.onResume()
        h.removeCallbacks(tick)
        h.post(tick)
    }

    override fun onPause() {
        super.onPause()
        h.removeCallbacks(tick)
    }

    override fun onDestroy() {
        h.removeCallbacks(closeJob)
        CallStore.unlisten(listener)
        releaseProx()
        super.onDestroy()
    }

    /** [OWNER] volume keys silence the ringer while a call is ringing. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val c = CallStore.primary()
        if (c != null && c.state == Call.STATE_RINGING &&
            (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)
        ) {
            try {
                getSystemService(TelecomManager::class.java)?.silenceRinger()
            } catch (e: SecurityException) {
                // not allowed on this phone: the system's own volume-key handling still applies
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    // ================================================================================================
    // Layout
    // ================================================================================================

    private fun buildUi() {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Pal.bg)
        root.setPadding(dp(24), dp(40), dp(24), dp(28))

        // who is calling
        val top = LinearLayout(this)
        top.orientation = LinearLayout.VERTICAL
        top.gravity = Gravity.CENTER_HORIZONTAL
        avatar = AvatarView(this, 104)
        top.addView(avatar, LinearLayout.LayoutParams(dp(104), dp(104)))
        nameTv = tv("", 28f, Pal.text, true)
        nameTv.gravity = Gravity.CENTER
        top.addView(nameTv, LinearLayout.LayoutParams(MP, WP).apply { topMargin = dp(16) })
        numTv = tv("", 16f, Pal.dim)
        numTv.gravity = Gravity.CENTER
        top.addView(numTv, LinearLayout.LayoutParams(MP, WP))
        statusTv = tv("", 16f, Pal.dim)
        statusTv.gravity = Gravity.CENTER
        top.addView(statusTv, LinearLayout.LayoutParams(MP, WP).apply { topMargin = dp(8) })
        root.addView(top, LinearLayout.LayoutParams(MP, 0, 1f))

        // [OWNER] in-call keypad: typed digits sit right above the keys
        keypadBox = LinearLayout(this)
        keypadBox.orientation = LinearLayout.VERTICAL
        keypadBox.visibility = View.GONE
        digitsTv = tv("", 28f, Pal.text)
        digitsTv.gravity = Gravity.CENTER
        digitsTv.maxLines = 1
        keypadBox.addView(digitsTv, LinearLayout.LayoutParams(MP, WP))
        keypadBox.addView(keyGrid(58) { _, k -> sendDigit(k) }, LinearLayout.LayoutParams(MP, WP))
        root.addView(keypadBox, LinearLayout.LayoutParams(MP, WP))

        // incoming: decline / answer
        ringRow = LinearLayout(this)
        ringRow.orientation = LinearLayout.HORIZONTAL
        ringRow.gravity = Gravity.CENTER
        val decline = RoundBtn(this, Ic.PHONE, "Decline", Pal.red, 72, 135f)
        armSwipe(decline) { CallStore.primary()?.reject(false, null) }
        val answer = RoundBtn(this, Ic.PHONE, "Answer", Pal.green, 72)
        armSwipe(answer) { CallStore.primary()?.answer(VideoProfile.STATE_AUDIO_ONLY) }
        ringRow.addView(decline, LinearLayout.LayoutParams(WP, WP).apply { rightMargin = dp(56) })
        ringRow.addView(answer, LinearLayout.LayoutParams(WP, WP).apply { leftMargin = dp(56) })
        root.addView(ringRow, LinearLayout.LayoutParams(MP, WP))
        lockHint = tv("Swipe a button up to answer or decline", 13f, Pal.dim)
        lockHint.gravity = Gravity.CENTER
        root.addView(lockHint, LinearLayout.LayoutParams(MP, WP).apply { topMargin = dp(14) })

        // live call: mute / speaker / keypad / note + end
        actionRow = LinearLayout(this)
        actionRow.orientation = LinearLayout.VERTICAL
        actionRow.gravity = Gravity.CENTER_HORIZONTAL
        val toggles = LinearLayout(this)
        toggles.orientation = LinearLayout.HORIZONTAL
        toggles.gravity = Gravity.CENTER
        btnMute = RoundBtn(this, Ic.MIC, "Mute", Pal.chip, 60)
        btnMute.setOnClickListener {
            val muted = CallStore.audio?.isMuted == true
            CallStore.service?.setMuted(!muted)
        }
        btnSpeaker = RoundBtn(this, Ic.SPEAKER, "Speaker", Pal.chip, 60)
        btnSpeaker.setOnClickListener {
            val on = CallStore.audio?.route == CallAudioState.ROUTE_SPEAKER
            CallStore.service?.setAudioRoute(if (on) CallAudioState.ROUTE_WIRED_OR_EARPIECE else CallAudioState.ROUTE_SPEAKER)
        }
        btnKeypad = RoundBtn(this, Ic.KEYPAD, "Keypad", Pal.chip, 60)
        btnKeypad.setOnClickListener {
            keypadOn = !keypadOn
            render()
        }
        btnNote = RoundBtn(this, Ic.NOTE, "Note", Pal.chip, 60)
        btnNote.setOnClickListener { editNoteForCurrent() }
        for (b in listOf(btnMute, btnSpeaker, btnKeypad, btnNote)) {
            toggles.addView(b, LinearLayout.LayoutParams(0, WP, 1f))
        }
        actionRow.addView(toggles, LinearLayout.LayoutParams(MP, WP))
        endBtn = RoundBtn(this, Ic.PHONE, "", Pal.red, 72, 135f)
        endBtn.setOnClickListener { CallStore.primary()?.disconnect() }
        actionRow.addView(endBtn, LinearLayout.LayoutParams(WP, WP).apply { topMargin = dp(24) })
        root.addView(actionRow, LinearLayout.LayoutParams(MP, WP))

        // [OWNER] after the call: call back, add contact, note, close
        postRow = LinearLayout(this)
        postRow.orientation = LinearLayout.HORIZONTAL
        postRow.gravity = Gravity.CENTER
        postRow.visibility = View.GONE
        btnCallBack = RoundBtn(this, Ic.PHONE, "Call back", Pal.green, 60)
        btnCallBack.setOnClickListener {
            val e = CallStore.ended ?: return@setOnClickListener
            CallPlacer.call(this, e.number)
        }
        btnAdd = RoundBtn(this, Ic.ADD_PERSON, "Add contact", Pal.chip, 60)
        btnAdd.setOnClickListener {
            val e = CallStore.ended ?: return@setOnClickListener
            addContact(e.number)
        }
        val btnPostNote = RoundBtn(this, Ic.NOTE, "Note", Pal.chip, 60)
        btnPostNote.setOnClickListener {
            val e = CallStore.ended ?: return@setOnClickListener
            Dialogs.note(this, e.number, e.startMs)
        }
        val btnClose = RoundBtn(this, Ic.CLOSE, "Close", Pal.chip, 60)
        btnClose.setOnClickListener {
            CallStore.ended = null
            finish()
        }
        for (b in listOf(btnCallBack, btnAdd, btnPostNote, btnClose)) {
            postRow.addView(b, LinearLayout.LayoutParams(0, WP, 1f))
        }
        root.addView(postRow, LinearLayout.LayoutParams(MP, WP))

        setContentView(root)
    }

    // ================================================================================================
    // Drawing the current state
    // ================================================================================================

    private fun render() {
        val call = CallStore.primary()
        if (call == null) {
            val e = CallStore.ended
            if (e == null) {
                finish()
            } else {
                renderEnded(e)
            }
            return
        }
        h.removeCallbacks(closeJob)        // a live call is on screen: cancel any pending auto-close of the previous call
        closeScheduled = false
        val number = CallStore.numberOf(call)
        val person = ContactsRepo.personFor(number)
        avatar.bind(person?.name ?: number, person?.contactId ?: 0L)
        nameTv.text = person?.name ?: number.ifBlank { "Unknown" }
        numTv.text = if (person != null) number else ""

        // SIM label is looked up once per SIM, not every second
        val handle = call.details?.accountHandle
        if (handle != simFor) {
            simFor = handle
            val snap = Sims.snapshot(this)
            simLabel = if (handle == null) "" else snap.label(handle.id, handle.componentName.flattenToString())
        }

        val state = call.state
        val text = when (state) {
            Call.STATE_RINGING -> "Incoming call"
            Call.STATE_DIALING, Call.STATE_CONNECTING -> "Calling\u2026"
            Call.STATE_ACTIVE -> {
                val info = CallStore.tracked[call]
                val since = call.details?.connectTimeMillis?.takeIf { it > 0 } ?: info?.activeAt ?: System.currentTimeMillis()
                Fmt.duration((System.currentTimeMillis() - since) / 1000)
            }
            Call.STATE_HOLDING -> "On hold"
            else -> "Ending\u2026"
        }
        val base = if (simLabel.isEmpty()) text else "$text \u00B7 $simLabel"
        // [PROPOSED] clear recording indicator while a recording is running
        statusTv.text = if (CallRecorder.running) "$base \u00B7 \u25CF REC" else base

        val ringing = state == Call.STATE_RINGING
        ringRow.visibility = if (ringing) View.VISIBLE else View.GONE
        lockHint.visibility = if (ringing && isLocked()) View.VISIBLE else View.GONE
        actionRow.visibility = if (ringing) View.GONE else View.VISIBLE
        postRow.visibility = View.GONE
        keypadBox.visibility = if (keypadOn && !ringing) View.VISIBLE else View.GONE
        digitsTv.text = DialState.inCallDigits.toString()

        val audio = CallStore.audio
        btnMute.on = audio?.isMuted == true
        btnMute.slash = audio?.isMuted == true
        btnSpeaker.on = audio?.route == CallAudioState.ROUTE_SPEAKER
        btnKeypad.on = keypadOn
        updateProx(state, audio)
    }

    private fun isLocked(): Boolean =
        (getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager).isKeyguardLocked

    /**
     * [OWNER] STRICT RULE: while the phone is LOCKED, Answer and Decline do nothing on a plain touch (a pocket or a wet screen must
     * not answer a call). The button must be dragged UP by at least 110 dp and released; if it is let go earlier it slides back.
     * When the phone is unlocked a normal tap works as before.
     */
    private fun armSwipe(btn: View, action: () -> Unit) {
        var startY = 0f
        var moved = false
        btn.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { startY = e.rawY; moved = false; true }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val dy = e.rawY - startY
                    if (kotlin.math.abs(dy) > dp(8)) moved = true
                    if (isLocked()) v.translationY = dy.coerceIn(-dp(160).toFloat(), 0f)
                    true
                }
                android.view.MotionEvent.ACTION_UP -> {
                    val up = startY - e.rawY
                    if (isLocked()) {
                        if (up > dp(110)) action() else v.animate().translationY(0f).setDuration(150).start()
                    } else if (!moved) {
                        action()
                    }
                    true
                }
                android.view.MotionEvent.ACTION_CANCEL -> { v.animate().translationY(0f).setDuration(150).start(); true }
                else -> true
            }
        }
    }

    // [OWNER] STRICT RULE: the "Call ended" screen closes by itself 2 seconds after the call ends, whether or not the call was
    // answered and without pressing Close. Do not lengthen this or make it depend on anything.
    private var closeScheduled = false
    private val closeJob = Runnable {
        if (CallStore.primary() == null) finish()          // a new call may have started meanwhile: then stay
    }

    private fun renderEnded(e: CallStore.Ended) {
        releaseProx()
        if (!closeScheduled) {
            closeScheduled = true
            h.postDelayed(closeJob, 2000)
        }
        val person = ContactsRepo.personFor(e.number)
        avatar.bind(person?.name ?: e.number, person?.contactId ?: 0L)
        nameTv.text = e.name
        numTv.text = if (person != null) e.number else ""
        statusTv.text = if (e.seconds > 0) "Call ended \u00B7 ${Fmt.duration(e.seconds)}" else "Call ended"
        ringRow.visibility = View.GONE
        lockHint.visibility = View.GONE
        actionRow.visibility = View.GONE
        keypadBox.visibility = View.GONE
        postRow.visibility = View.VISIBLE
        btnAdd.visibility = if (person == null && e.number.isNotBlank()) View.VISIBLE else View.GONE
        h.removeCallbacks(tick)
    }

    // ================================================================================================
    // Actions
    // ================================================================================================

    /** [OWNER] digit typed on the in-call keypad: send it down the line and remember it for the dial pad. */
    private fun sendDigit(k: String) {
        DialState.inCallDigits.append(k)
        digitsTv.text = DialState.inCallDigits.toString()
        val c = CallStore.primary() ?: return
        if (c.state == Call.STATE_ACTIVE && k.isNotEmpty() && k != "+") {
            c.playDtmfTone(k[0])
            h.postDelayed({ c.stopDtmfTone() }, 150)
        }
    }

    private fun editNoteForCurrent() {
        val c = CallStore.primary() ?: return
        val number = CallStore.numberOf(c)
        val start = c.details?.creationTimeMillis ?: System.currentTimeMillis()
        Dialogs.note(this, number, start)
    }

    /** Opens Any Phone's own editor with this number filled in. */
    private fun addContact(number: String) {
        startActivity(Intent(this, ContactEditActivity::class.java).putExtra("number", number))
    }

    // ================================================================================================
    // Proximity sensor: screen off near the ear   [COMMON] / [OWNER] chosen
    // ================================================================================================

    @Suppress("DEPRECATION")
    private fun updateProx(state: Int, audio: CallAudioState?) {
        val onEar = (state == Call.STATE_ACTIVE || state == Call.STATE_DIALING || state == Call.STATE_CONNECTING) &&
            audio?.route != CallAudioState.ROUTE_SPEAKER && audio?.route != CallAudioState.ROUTE_BLUETOOTH
        if (onEar) {
            if (prox == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                if (pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
                    prox = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "anyphone:proximity")
                }
            }
            val w = prox
            if (w != null && !w.isHeld) w.acquire()
        } else {
            releaseProx()
        }
    }

    private fun releaseProx() {
        val w = prox
        if (w != null && w.isHeld) w.release()
    }
}
