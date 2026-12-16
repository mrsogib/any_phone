/*
 * File: Storage.kt
 * WHAT: Finds (and creates) the folders the app writes to: AnyApps/AnyPhone and the Recordings folder inside it.
 * WHY:  [OWNER] The owner has a family of apps called AnyApps; each app has one child folder. The location is FIXED:
 *       the app never asks where to save, and the owner copies files by hand if a copy is wanted elsewhere.
 *       Writing there needs "All files access", which only works for hand-installed apps (that is fine here).
 *       If that permission is missing, recordings fall back to the app's own folder so a call is never lost,
 *       and the README / Settings tell the owner where they went.
 * TAGS: [OWNER] fixed shared folder. [COMMON] fallback to app-private storage.
 */
package com.anyapps.phone
// USES (platform APIs, no third-party libraries): Build, Context, Environment, File

import android.content.Context
import android.os.Build
import android.os.Environment
import java.io.File

object Storage {
    const val ROOT = "AnyApps/AnyPhone"

    /** The shared folder (or a sub-folder of it), created when needed; null when the phone does not allow it. */
    @Suppress("DEPRECATION")
    fun shared(sub: String? = null): File? {
        if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) return null
        return try {
            val base = File(Environment.getExternalStorageDirectory(), ROOT)
            val d = if (sub == null) base else File(base, sub)
            if (d.isDirectory || d.mkdirs()) d else null
        } catch (e: Exception) {
            null
        }
    }

    /** AnyApps/AnyPhone/Calls, or the app's own external folder if the shared one is not allowed. */
    // DECISION: recordings go to AnyApps/AnyPhone/Calls (owner choice). If the all-files permission is missing,
    // the app's own external folder is used, so recording still works without that permission.
    fun recordingsDir(ctx: Context): File {
        val shared = shared("Calls")
        if (shared != null) return shared
        val own = ctx.getExternalFilesDir("Calls")
        if (own != null) return own
        val last = File(ctx.filesDir, "Calls")
        last.mkdirs()
        return last
    }
}
