/*
 * File: SetupActivity.kt
 * WHAT: A checklist screen that shows each permission / role the app needs, whether it is done, and a button
 *       to do it. Also holds `Setup`, the small object that answers "is everything needed granted?".
 * WHY:  [OWNER] The app is installed locally (not from a store), so the owner has to grant several special
 *       permissions by hand: default phone app, full-screen alerts, display over other apps, all-files access.
 *       One checklist that opens the right Android settings page for each step removes the guesswork.
 *       Steps marked "optional" never block the app.
 * TAGS: [OWNER] local-install permission help. [COMMON] runtime permissions and default-phone-app request.
 */
package com.anyapps.phone
// USES (platform APIs, no third-party libraries): Build, Bundle, Context, Environment, Intent, LinearLayout, Manifest, NotificationManager, PackageManager, RoleManager, ScrollView, Settings, TextView, Uri, View

import android.Manifest
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

object Setup {

    /** Runtime permissions the app asks for in one go. */
    fun runtimePermissions(): List<String> {
        val l = arrayListOf(
            Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS,
            Manifest.permission.CALL_PHONE, Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG,
            Manifest.permission.READ_PHONE_STATE
        )
        if (Build.VERSION.SDK_INT >= 33) {
            l.add(Manifest.permission.POST_NOTIFICATIONS)
            l.add(Manifest.permission.READ_PHONE_NUMBERS)
        }
        return l
    }

    fun permsOk(ctx: Context): Boolean =
        runtimePermissions().all { ctx.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    fun isDefaultDialer(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = ctx.getSystemService(RoleManager::class.java) ?: return false
            return rm.isRoleHeld(RoleManager.ROLE_DIALER)
        }
        val tm = ctx.getSystemService(android.telecom.TelecomManager::class.java) ?: return false
        return tm.defaultDialerPackage == ctx.packageName
    }

    // DECISION: Android 10+ uses the role system (RoleManager); Android 6-9 use the older dialer setting
    // (ACTION_CHANGE_DEFAULT_DIALER). Why: one app that works on every supported version.
    /** Opens the default phone app choice. Android 10+ uses roles; Android 6-9 use the older dialer setting. */
    fun requestDefaultDialer(act: android.app.Activity) {
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = act.getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_DIALER)) {
                act.startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_DIALER), 7)
                return
            }
        } else {
            val i = android.content.Intent(android.telecom.TelecomManager.ACTION_CHANGE_DEFAULT_DIALER)
                .putExtra(android.telecom.TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, act.packageName)
            act.startActivityForResult(i, 7)
            return
        }
        // The role request is not offered here: open the system "Default apps" page instead, so the user can still choose.
        android.widget.Toast.makeText(act, "If blocked: Settings > Apps > Any Phone > ⋮ > Allow restricted settings, then try again", android.widget.Toast.LENGTH_LONG).show()
        act.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
    }

    fun fullScreenOk(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 34) return true
        return ctx.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() == true
    }

    fun overlayOk(ctx: Context): Boolean = Settings.canDrawOverlays(ctx)

    fun filesOk(): Boolean = Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager()

    /** The essentials: permissions plus being the default phone app. */
    fun coreOk(ctx: Context): Boolean = permsOk(ctx) && isDefaultDialer(ctx)
}

class SetupActivity : BaseActivity() {

    private class Step(val title: String, val why: String, val optional: Boolean, val done: () -> Boolean, val act: () -> Unit)

    private lateinit var box: LinearLayout
    private lateinit var steps: List<Step>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        steps = listOf(
            Step("Default phone app", "Lets Any Phone show incoming and ongoing calls. If Android blocks it, see the note above.", false,
                { Setup.isDefaultDialer(this) }) {
                Setup.requestDefaultDialer(this)
            },
            Step("Permissions", "Contacts, call history, calling, SIM info and notifications.", false,
                { Setup.permsOk(this) }) {
                val missing = Setup.runtimePermissions().filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
                if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 5)
            },
            Step("Full-screen call alert", "Shows the call screen over the lock screen.", true,
                { Setup.fullScreenOk(this) }) {
                if (Build.VERSION.SDK_INT >= 34) {
                    openSettings(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT)
                }
            },
            Step("Display over other apps", "Lets the call screen pop up directly while you use the phone. If Android blocks it, see the note above.", true,
                { Setup.overlayOk(this) }) {
                toast("If blocked: Settings > Apps > Any Phone > ⋮ > Allow restricted settings, then try again")
                openSettings(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
            },
            Step("Microphone (call recording)", "Needed only if you switch on automatic call recording.", true,
                { checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED }) {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 6)
            },
            Step("All files access", "Needed for backups in AnyApps/AnyPhone (used from Stage 2).", true,
                { Setup.filesOk() }) {
                if (Build.VERSION.SDK_INT >= 30) openSettings(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
            }
        )
        buildUi()
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        // The user closed the phone-app dialog without choosing AnyPhone: say so, so the step does not look broken.
        if (requestCode == 7 && !Setup.isDefaultDialer(this)) {
            toast("Any Phone is not the default phone app yet. Choose Any Phone in the list.")
        }
        render()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        render()
    }

    private fun openSettings(action: String) {
        try {
            startActivity(Intent(action, Uri.parse("package:$packageName")))
        } catch (e: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            } catch (e2: Exception) {
                toast("Open the app's settings page manually")
            }
        }
    }

    private fun buildUi() {
        val scroll = ScrollView(this)
        scroll.setBackgroundColor(Pal.bg)
        box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(24), dp(20), dp(24))
        scroll.addView(box)
        setContentView(scroll)
    }

    private fun render() {
        box.removeAllViews()
        box.addView(tv("Setup", 28f, Pal.text, true))
        val sub = tv("Because Any Phone is installed from a file, a few things must be switched on by hand.\n\n" +
            "If Android says \"App was denied access\" or \"Restricted setting\": open Settings > Apps > Any Phone, " +
            "tap the 3-dot menu (top right), choose \"Allow restricted settings\" and confirm. " +
            "Then come back here and tap Turn on again. This applies to the Default phone app and Display over other apps steps.", 14f, Pal.dim)
        box.addView(sub, LinearLayout.LayoutParams(MP, WP).apply { topMargin = dp(6); bottomMargin = dp(16) })

        for (s in steps) {
            val ok = s.done()
            val card = LinearLayout(this)
            card.orientation = LinearLayout.VERTICAL
            card.background = pillBg(Pal.surface, 14)
            card.setPadding(dp(16), dp(14), dp(16), dp(14))
            val head = tv((if (ok) "\u2713  " else "\u25CB  ") + s.title + (if (s.optional) "  (optional)" else ""), 17f, if (ok) Pal.green else Pal.text, true)
            card.addView(head)
            card.addView(tv(s.why, 13f, Pal.dim), LinearLayout.LayoutParams(MP, WP).apply { topMargin = dp(4) })
            if (!ok) {
                val b = textBtn("Turn on", Pal.accent) { s.act() }
                card.addView(b, LinearLayout.LayoutParams(WP, WP).apply { topMargin = dp(6) })
            }
            box.addView(card, LinearLayout.LayoutParams(MP, WP).apply { bottomMargin = dp(12) })
        }

        val done: TextView = textBtn(if (Setup.coreOk(this)) "Done" else "Skip for now", Pal.accent) {
            if (!Setup.coreOk(this)) Prefs.setupSkipped = true
            finish()
        }
        done.gravity = android.view.Gravity.CENTER
        box.addView(done, LinearLayout.LayoutParams(MP, WP).apply { topMargin = dp(8) })
        val note: View = tv("Skipping is fine: you can return here from Settings at any time.", 12f, Pal.dim)
        box.addView(note)
    }
}
