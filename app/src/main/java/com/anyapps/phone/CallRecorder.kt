/*
 * File: CallRecorder.kt
 * WHAT: Automatic call recording. CallRecorder decides WHEN to record and WHAT the file is called;
 *       RecordService does the actual recording.
 * WHY:  [OWNER] "Auto call record option that can be turned on or off; recordings in a folder nested one level inside
 *       AnyApps/AnyPhone; file name yyyymmddhhmmss_callerNumber_receiverNumber.extension".
 *       - caller   = whoever STARTED the call (the owner's own SIM number for outgoing calls, the other person for incoming)
 *       - receiver = whoever RECEIVED it
 *       - extension = .m4a because the file really is MPEG-4 audio with AAC (the extension must match the content)
 *
 * [ANDROID-LIMIT] HONEST LIMIT - please read:
 *       Capturing both voices of a call needs the VOICE_CALL audio source, which needs the system-only permission
 *       CAPTURE_AUDIO_OUTPUT. A hand-installed app does not get it. So this class first TRIES VOICE_CALL (it works if the
 *       app is installed as a system app on a rooted phone / custom ROM) and otherwise falls back to the MICROPHONE.
 *       The microphone records the owner's voice, and the other person only while the speakerphone is on.
 *       On some phones the microphone is blocked during calls and the file may be empty. Empty files are deleted.
 *       This could not be tested on a real phone here.
 *
 * TAGS: [OWNER] the feature, switch, folder and file name. [PROPOSED] default OFF, speaker option, REC indicator.
 *       [COMMON] foreground service + notification (Android requires it for microphone use).
 */
package com.anyapps.phone
// USES (platform APIs, no third-party libraries): Build, Call, Context, Date, File, IBinder, Intent, Locale, Manifest, MediaRecorder, Notification, NotificationChannel, NotificationManager, PackageManager, Service, ServiceInfo, SimpleDateFormat

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.telecom.Call
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CallRecorder {
    const val CH = "call_recording"

    /** True from the moment a recording was requested until it is closed. */
    @Volatile
    var active = false

    /** True while audio is really being captured (used for the REC indicator). */
    @Volatile
    var running = false

    /** "call audio" or "microphone": what the current recording is capturing. */
    @Volatile
    var source = ""

    private var owner: Call? = null

    /** startForegroundService exists from Android 8; older versions use startService. */
    fun startSvc(ctx: Context, i: Intent) {
        if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
    }

    fun hasMic(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Called when a call becomes active. Starts recording only if the owner switched it on. */
    fun startIfWanted(ctx: Context, call: Call, info: CallStore.Info) {
        if (!Prefs.recordCalls || active || !hasMic(ctx)) return
        val number = CallStore.numberOf(call)
        val mine = Sims.ownNumber(ctx, call.details?.accountHandle)
        // [OWNER] caller = who started the call, receiver = who received it
        val caller = if (info.incoming) number else mine
        val receiver = if (info.incoming) mine else number
        val startMs = call.details?.creationTimeMillis ?: info.createdMs
        val path = uniquePath(Storage.recordingsDir(ctx), fileName(startMs, caller, receiver))
        try {
            startSvc(ctx, 
                Intent(ctx, RecordService::class.java).setAction(RecordService.ACT_START).putExtra("path", path)
            )
            active = true
            owner = call
        } catch (e: Exception) {
            // Android refused to start the recording service from the background (see README, known limits).
        }
    }

    /** Called when any call ends; stops the recording if it belonged to that call. */
    fun onCallRemoved(ctx: Context, call: Call) {
        if (call !== owner) return
        owner = null
        ctx.stopService(Intent(ctx, RecordService::class.java))
    }

    /** [OWNER] yyyyMMddHHmmss_caller_receiver.m4a - start of the call in local time, 24-hour clock. */
    fun fileName(startMs: Long, caller: String, receiver: String): String {
        val stamp = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).format(Date(startMs))
        return "${stamp}_${clean(caller)}_${clean(receiver)}.m4a"
    }

    /** Keeps only digits and one leading plus so the name is safe for any file system; "unknown" when nothing is left. */
    fun clean(n: String): String {
        val digits = n.filter { it.isDigit() }
        val r = (if (n.trim().startsWith("+")) "+" else "") + digits
        return r.ifEmpty { "unknown" }
    }

    /** [PROPOSED] two recordings in the same second get _2, _3 ... before the extension. */
    private fun uniquePath(dir: File, name: String): String {
        var f = File(dir, name)
        var i = 2
        val base = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.')
        while (f.exists()) {
            f = File(dir, "${base}_$i.$ext")
            i++
        }
        return f.path
    }
}

class RecordService : Service() {
    private var rec: MediaRecorder? = null
    private var path: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val p = intent?.getStringExtra("path")
        if (intent?.action != ACT_START || p == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        goForeground()          // must happen within a few seconds of the service start
        path = p
        begin(p)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        finish()
        super.onDestroy()
    }

    /** [COMMON] Android only allows microphone recording from a visible foreground service. */
    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(CallRecorder.CH, "Call recording", NotificationManager.IMPORTANCE_LOW))
        }
        val n = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CallRecorder.CH) else Notification.Builder(this))
            .setSmallIcon(R.drawable.ic_call)
            .setContentTitle("Recording call")
            .setContentText("Any Phone is recording this call")
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(4202, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(4202, n)
        }
    }

    /** Tries the real call-audio source first, then the microphone. */
    private fun begin(p: String) {
        File(p).parentFile?.mkdirs()
        // DECISION: try VOICE_CALL first (both voices, but Android allows it only to system apps), then MIC
        // (microphone only). Why: record whatever the phone allows instead of failing. Owner asked for this.
        // The app never changes the audio route (no automatic speaker).
        var r = attempt(MediaRecorder.AudioSource.VOICE_CALL, p)
        var src = "call audio"
        if (r == null) {
            r = attempt(MediaRecorder.AudioSource.MIC, p)
            src = "microphone"
        }
        if (r == null) {
            CallRecorder.active = false
            stopSelf()
            return
        }
        rec = r
        CallRecorder.source = src
        CallRecorder.running = true
        // The app never changes the audio route. Speaker is only ever switched by the owner.
        CallStore.changed()
    }

    private fun attempt(source: Int, p: String): MediaRecorder? {
        val r: MediaRecorder = if (Build.VERSION.SDK_INT >= 31) {
            MediaRecorder(this)
        } else {
            @Suppress("DEPRECATION")
            val m = MediaRecorder()
            m
        }
        return try {
            r.setAudioSource(source)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(44100)
            r.setAudioEncodingBitRate(96000)
            r.setOutputFile(p)
            r.prepare()
            r.start()
            r
        } catch (e: Exception) {
            try {
                r.release()
            } catch (x: Exception) {
                // already released
            }
            File(p).delete()
            null
        }
    }

    /** Closes the file safely. Tiny files (nothing was captured) are deleted. */
    private fun finish() {
        val r = rec
        rec = null
        if (r != null) {
            try {
                r.stop()
            } catch (e: Exception) {
                // stopped too early: the file is removed below if it is empty
            }
            try {
                r.release()
            } catch (e: Exception) {
                // ignore
            }
        }
        val p = path
        if (p != null) {
            val f = File(p)
            if (f.exists() && f.length() < 2000) f.delete()
        }
        CallRecorder.active = false
        CallRecorder.running = false
        CallRecorder.source = ""
        CallStore.changed()
    }

    companion object {
        const val ACT_START = "com.anyapps.phone.RECORD_START"
    }
}
