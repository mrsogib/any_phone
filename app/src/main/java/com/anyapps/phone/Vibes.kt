// File: Vibes.kt
// WHAT: Incoming-call vibration patterns, with a preview and a stop.
// WHY:  Owner request: several vibration patterns to choose from (heartbeat, sequential repeats, continuous, ...).
// USES: Vibrator, VibrationEffect
package com.anyapps.phone

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator

/**
 * DECISION: pattern 0 means "the phone's own vibration": the app adds none, so nothing vibrates twice.
 * The other patterns are lists of milliseconds: wait, buzz, pause, buzz, ... and repeat from the start while the
 * phone rings. Each starts with a 0 ms wait so it begins at once.
 */
object Vibes {
    val names = listOf(
        "Phone's own vibration (app adds none)",
        "Heartbeat",
        "Double tap",
        "Sequential repeats (rising)",
        "Continuous",
        "Long pulses",
        "SOS"
    )

    private val patterns: List<LongArray?> = listOf(
        null,
        longArrayOf(0, 120, 100, 120, 900),                                        // heartbeat: thump-thump, rest
        longArrayOf(0, 200, 150, 200, 1000),                                       // double tap
        longArrayOf(0, 100, 100, 200, 100, 300, 100, 400, 900),                    // buzzes that grow longer
        longArrayOf(0, 2000, 50),                                                  // nearly unbroken
        longArrayOf(0, 900, 600),                                                  // long buzz, short rest
        longArrayOf(0, 150, 100, 150, 100, 150, 300, 400, 100, 400, 100, 400, 300, 150, 100, 150, 100, 150, 1000)
    )

    private fun vibrator(ctx: Context): Vibrator? = ctx.getSystemService(Vibrator::class.java)

    /** Starts the chosen pattern and repeats it until [stop]. Does nothing for pattern 0. */
    fun start(ctx: Context) {
        val p = patterns.getOrNull(Prefs.ringVibe) ?: return
        play(ctx, p, 0)
    }

    /** One run of a pattern, so the owner can feel it in Settings. */
    fun preview(ctx: Context, id: Int) {
        stop(ctx)
        val p = patterns.getOrNull(id) ?: return
        play(ctx, p, -1)
    }

    fun stop(ctx: Context) {
        vibrator(ctx)?.cancel()
    }

    private fun play(ctx: Context, pattern: LongArray, repeat: Int) {
        val v = vibrator(ctx) ?: return
        if (Build.VERSION.SDK_INT >= 26) {
            v.vibrate(VibrationEffect.createWaveform(pattern, repeat))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(pattern, repeat)
        }
    }
}
