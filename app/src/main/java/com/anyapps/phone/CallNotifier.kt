/*
 * File: CallNotifier.kt
 * WHAT: Builds the incoming-call banner (with Answer / Decline), the ongoing-call notification (with Hang up),
 *       and the receiver that carries out those buttons.
 * WHY:  - [OWNER] "Full screen when locked, banner when unlocked": one high-priority notification that carries a
 *         full-screen intent does exactly this. Android shows the full screen on a locked or sleeping phone and a
 *         heads-up banner when the phone is in use.
 *       - The notification stays silent on purpose: the system plays the ringtone and vibration itself
 *         (custom ringing/vibration choices come in Stage 2).
 *       - Using only plain notification buttons (no special call style) keeps it working on every Android 10+ phone.
 * TAGS: [OWNER] banner/full-screen behaviour. [COMMON] ongoing-call notification and hang-up button.
 */
package com.anyapps.phone
// USES (platform APIs, no third-party libraries): BroadcastReceiver, Call, Context, Icon, Intent, Notification, NotificationChannel, NotificationManager, PendingIntent, VideoProfile

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.telecom.Call
import android.telecom.VideoProfile

object CallNotifier {
    const val CH_INCOMING = "incoming_calls"
    const val CH_ONGOING = "ongoing_call"
    const val NOTIF_ID = 4201
    const val ACT_ANSWER = "com.anyapps.phone.ACTION_ANSWER"
    const val ACT_DECLINE = "com.anyapps.phone.ACTION_DECLINE"
    const val ACT_HANGUP = "com.anyapps.phone.ACTION_HANGUP"

    // DECISION: notification channels are created only on Android 8 and newer. Why: channels do not exist before
    // Android 8, and older versions show notifications without them.
    fun createChannels(ctx: Context) {
        if (android.os.Build.VERSION.SDK_INT < 26) return   // channels start at Android 8
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val incoming = NotificationChannel(CH_INCOMING, "Incoming calls", NotificationManager.IMPORTANCE_HIGH)
        incoming.setSound(null, null)               // the system rings; the banner itself stays quiet
        incoming.enableVibration(false)
        incoming.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        incoming.description = "Banner and full-screen alert for incoming calls"
        nm.createNotificationChannel(incoming)

        val ongoing = NotificationChannel(CH_ONGOING, "Ongoing call", NotificationManager.IMPORTANCE_LOW)
        ongoing.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        ongoing.description = "Shown while a call is in progress"
        nm.createNotificationChannel(ongoing)
    }

    /** Shows the right notification for the current call, or removes it when no call is left. */
    fun refresh(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val call = CallStore.primary()
        if (call == null) {
            nm.cancel(NOTIF_ID)
            return
        }
        val ringing = call.state == Call.STATE_RINGING
        val number = CallStore.numberOf(call)
        val name = ContactsRepo.personFor(number)?.name ?: number.ifBlank { "Unknown" }
        val sim = Sims.slotFor(ctx, call.details?.accountHandle)?.label
        val simPart = if (sim.isNullOrEmpty()) "" else " \u00B7 $sim"

        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(ctx, 10, CallUi.intent(ctx), flags)

        val b = if (android.os.Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(ctx, if (ringing) CH_INCOMING else CH_ONGOING)
        } else {
            Notification.Builder(ctx)
        }
            .setSmallIcon(R.drawable.ic_call)
            .setContentTitle(name)
            .setContentText((if (ringing) "Incoming call" else "Ongoing call") + simPart)
            .setCategory(Notification.CATEGORY_CALL)
            .setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(open)

        if (ringing) {
            b.setFullScreenIntent(open, true)
            b.addAction(action(ctx, "Decline", ACT_DECLINE, 11))
            b.addAction(action(ctx, "Answer", ACT_ANSWER, 12))
        } else {
            b.addAction(action(ctx, "Hang up", ACT_HANGUP, 13))
            val since = call.details?.connectTimeMillis ?: 0L
            if (call.state == Call.STATE_ACTIVE && since > 0) {
                b.setUsesChronometer(true).setWhen(since).setShowWhen(true)
            }
        }
        nm.notify(NOTIF_ID, b.build())
    }

    private fun action(ctx: Context, title: String, act: String, req: Int): Notification.Action {
        val pi = PendingIntent.getBroadcast(
            ctx, req, Intent(ctx, CallActionReceiver::class.java).setAction(act),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Action.Builder(Icon.createWithResource(ctx, R.drawable.ic_call), title, pi).build()
    }
}

/** Carries out the Answer / Decline / Hang up buttons of the notification. [COMMON] */
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val call = CallStore.primary() ?: return
        when (intent.action) {
            CallNotifier.ACT_ANSWER -> call.answer(VideoProfile.STATE_AUDIO_ONLY)
            CallNotifier.ACT_DECLINE -> call.reject(false, null)
            CallNotifier.ACT_HANGUP -> call.disconnect()
        }
    }
}
