/*
 * File: CallService.kt
 * WHAT: The InCallService - Android hands every incoming, outgoing and ongoing call to this class once
 *       AnyPhone is the default phone app. It also contains CallUi, the small helper that opens the call screen.
 * WHY:  Being the default phone app means AnyPhone is responsible for showing calls. This service is where
 *       a call first becomes visible to the app; from here it updates CallStore, the notification and the screen.
 * TAGS: [OWNER] full-screen incoming call when locked / banner when unlocked, optional "display over other
 *             apps" path, call screen after an answered or dialed call, held call resumes when the other ends.
 *       [COMMON] tracking calls, audio route, bringing the call screen to the front.
 */
package com.anyapps.phone
// USES (platform APIs, no third-party libraries): Call, CallAudioState, Context, InCallService, Intent, KeyguardManager, Settings

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService

/** Opens the call screen. If Android refuses (background start rules) the notification is the fallback. */
object CallUi {
    fun intent(ctx: Context): Intent =
        Intent(ctx, InCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    fun open(ctx: Context) {
        try {
            ctx.startActivity(intent(ctx))
        } catch (e: Exception) {
            // Blocked from the background: the heads-up / ongoing-call notification lets the user open it.
        }
    }
}

class CallService : InCallService() {

    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            if (state != Call.STATE_RINGING) Vibes.stop(this@CallService)   // answered, declined or missed: stop vibrating
            val info = CallStore.tracked[call]
            if (info != null && state == Call.STATE_ACTIVE && !info.wasActive) {
                info.wasActive = true
                info.activeAt = System.currentTimeMillis()
                CallRecorder.startIfWanted(this@CallService, call, info)   // [OWNER] auto call record
                // Answered from the notification banner: bring the call screen up.
                if (info.incoming) CallUi.open(this@CallService)
            }
            CallNotifier.refresh(this@CallService)
            CallStore.changed()
        }

        override fun onDetailsChanged(call: Call, details: Call.Details) {
            CallStore.changed()
        }
    }

    override fun onCreate() {
        super.onCreate()
        CallStore.service = this
    }

    override fun onDestroy() {
        CallStore.service = null
        super.onDestroy()
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        if (CallStore.tracked.isEmpty()) DialState.inCallDigits.setLength(0)
        CallStore.ended = null                       // a new call replaces any post-call screen
        val info = CallStore.Info(call)
        // DECISION: a blocked caller is rejected at once: no ring, no call screen, no notification. The phone logs
        // the call as rejected, and Recent shows it with a red "Blocked" mark (or hides it, if Settings says so).
        if (info.incoming && call.state == Call.STATE_RINGING &&
            Blocklist.isBlocked(call.details?.handle?.schemeSpecificPart.orEmpty())
        ) {
            call.reject(false, null)
            return
        }
        if (call.state == Call.STATE_ACTIVE) {
            info.wasActive = true
            info.activeAt = System.currentTimeMillis()
        }
        CallStore.tracked[call] = info
        call.registerCallback(callback)
        if (info.wasActive) CallRecorder.startIfWanted(this, call, info)   // [OWNER] auto call record
        Sims.record(this)                            // [OWNER] remember which SIM is which slot / number
        CallNotifier.refresh(this)                   // banner (unlocked) or full-screen intent (locked)
        if (info.incoming) showIncoming() else CallUi.open(this)
        // DECISION: the chosen vibration pattern repeats while the call rings (pattern 0 adds nothing).
        if (info.incoming && call.state == Call.STATE_RINGING) Vibes.start(this)
        CallStore.changed()
    }

    /**
     * [OWNER] Incoming call:
     *  - locked phone  -> full-screen call screen (the notification's full-screen intent does this; if
     *    "display over other apps" is granted we also open the screen directly as a second, stronger path)
     *  - unlocked phone -> banner by default; full screen only if the owner chose that in Settings AND
     *    "display over other apps" is granted.
     */
    private fun showIncoming() {
        val km = getSystemService(KeyguardManager::class.java)
        val locked = km?.isKeyguardLocked == true
        val overlay = Settings.canDrawOverlays(this)
        if (overlay && (locked || Prefs.incomingFull)) CallUi.open(this)
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        Vibes.stop(this)
        val info = CallStore.tracked.remove(call)
        call.unregisterCallback(callback)
        CallRecorder.onCallRemoved(this, call)       // [OWNER] stop and close the recording file

        // [OWNER] Post-call screen only for calls that were dialed or answered. A ringing call that was never
        // answered is a missed call: no screen, the call history shows it.
        if (info != null && (info.wasActive || !info.incoming)) {
            val number = CallStore.numberOf(call)
            val name = ContactsRepo.personFor(number)?.name ?: number.ifBlank { "Unknown" }
            val secs = if (info.wasActive) (System.currentTimeMillis() - info.activeAt) / 1000 else 0L
            val start = call.details?.creationTimeMillis ?: info.createdMs
            CallStore.ended = CallStore.Ended(number, name, secs, start)
        }

        if (CallStore.tracked.isEmpty()) {
            // [OWNER] keep digits typed during the call for the main keypad
            DialState.afterCall = DialState.inCallDigits.toString()
            DialState.inCallDigits.setLength(0)
        } else {
            // A call on hold continues when the other call ends (hold has no button, so it must resume itself).
            val busy = CallStore.tracked.keys.any {
                it.state == Call.STATE_ACTIVE || it.state == Call.STATE_DIALING || it.state == Call.STATE_RINGING
            }
            if (!busy) CallStore.tracked.keys.firstOrNull { it.state == Call.STATE_HOLDING }?.unhold()
        }

        Suggest.refreshAfterCall(this)               // [OWNER] the dial pad search must know the call that just ended
        CallNotifier.refresh(this)
        CallStore.changed()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onCallAudioStateChanged(audioState: CallAudioState?) {
        CallStore.audio = audioState
        CallStore.changed()
    }

    /** [COMMON] Android asks the dialer to come forward (for example when the user taps the call in system UI). */
    override fun onBringToForeground(showDialpad: Boolean) {
        CallUi.open(this)
    }
}
