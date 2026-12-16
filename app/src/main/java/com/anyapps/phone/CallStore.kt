/*
 * File: CallStore.kt
 * WHAT: The shared "what is happening on the phone right now" state: the live calls, the audio state
 *       (muted / speaker), the details of the call that just ended, and the digits typed on the in-call keypad.
 * WHY:  The call SERVICE (which Android runs even when no screen is open) and the call SCREEN need to see the
 *       same calls. This object is the meeting point; screens subscribe to it and redraw when it changes.
 * TAGS: [OWNER] DialState - digits typed during a call are kept and shown in the dial pad after the call.
 *       [COMMON] call tracking.
 */
package com.anyapps.phone
// USES (platform APIs, no third-party libraries): Call, CallAudioState

import android.telecom.Call
import android.telecom.CallAudioState

/**
 * [OWNER] "A number typed on the in-call keypad must be reserved in the dial pad after the call ends, and while
 * typing it must appear right above the keys."
 * inCallDigits = what has been typed during the current call.
 * afterCall    = the same digits handed to the main keypad once the call is over.
 */
object DialState {
    val inCallDigits = StringBuilder()
    var afterCall: String = ""
}

object CallStore {

    /** Extra facts the service tracks per call. */
    class Info(val call: Call) {
        val incoming: Boolean = call.state == Call.STATE_RINGING
        val createdMs: Long = System.currentTimeMillis()
        var wasActive = false
        var activeAt = 0L
    }

    /** What the post-call screen needs. */
    class Ended(val number: String, val name: String, val seconds: Long, val startMs: Long)

    val tracked = LinkedHashMap<Call, Info>()
    var ended: Ended? = null
    var audio: CallAudioState? = null
    var service: CallService? = null

    private val listeners = LinkedHashSet<() -> Unit>()

    fun listen(l: () -> Unit) { listeners.add(l) }
    fun unlisten(l: () -> Unit) { listeners.remove(l) }
    fun changed() { for (l in listeners.toList()) l() }

    fun numberOf(call: Call): String = call.details?.handle?.schemeSpecificPart.orEmpty()

    /** The call the screen should focus on: a ringing call first, then an active/dialing one, then anything else. */
    fun primary(): Call? {
        val cs = tracked.keys.toList()
        return cs.firstOrNull { it.state == Call.STATE_RINGING }
            ?: cs.firstOrNull {
                it.state == Call.STATE_ACTIVE || it.state == Call.STATE_DIALING || it.state == Call.STATE_CONNECTING
            }
            ?: cs.firstOrNull()
    }
}
