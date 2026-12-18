/*
 * File: Theme.kt
 * WHAT: The colour palette (light and dark) and BaseActivity, the parent of every screen.
 * WHY:  - [OWNER] Settings offers "Light / Dark / Follow phone". Without any UI library the
 *         simplest reliable way is: every screen paints itself from this one palette.
 *       - BaseActivity applies the chosen theme before the screen is built and rebuilds the
 *         screen if the theme was changed while it was in the background.
 * TAGS: [OWNER] theme choice. [COMMON] colours and status-bar styling.
 */
package com.anyapps.phone
// USES (platform APIs, no third-party libraries): Activity, Bundle, Configuration, Context, View

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.view.View

object Pal {
    /** True when the dark palette is active. Refreshed on every screen start. */
    var dark = false

    val bg: Int get() = if (dark) 0xFF0E1013.toInt() else 0xFFFFFFFF.toInt()
    val surface: Int get() = if (dark) 0xFF1A1D22.toInt() else 0xFFF3F4F7.toInt()
    val chip: Int get() = if (dark) 0xFF262A31.toInt() else 0xFFE8EAEF.toInt()
    val sel: Int get() = if (dark) 0xFF1E2A44.toInt() else 0xFFE3ECFF.toInt()
    val text: Int get() = if (dark) 0xFFF1F3F6.toInt() else 0xFF14161A.toInt()
    val dim: Int get() = if (dark) 0xFF9AA1AD.toInt() else 0xFF6B7280.toInt()
    val line: Int get() = if (dark) 0xFF2A2E35.toInt() else 0xFFE5E7EB.toInt()
    val accent = 0xFF2F6FED.toInt()
    val green = 0xFF2E9E5B.toInt()
    val red = 0xFFD64545.toInt()

    /** [OWNER] 0 follow phone, 1 light, 2 dark (see Prefs.theme). */
    fun refresh(ctx: Context) {
        dark = when (Prefs.theme) {
            1 -> false
            2 -> true
            else -> (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        }
    }

    /** A number that changes whenever the visible theme changes; used to detect "rebuild the screen". */
    fun signature(): Int = Prefs.theme * 2 + (if (dark) 1 else 0)

    fun styleRes(): Int = when (Prefs.theme) {
        1 -> R.style.Theme_AnyPhone_Light
        2 -> R.style.Theme_AnyPhone_Dark
        else -> R.style.Theme_AnyPhone_Follow
    }
}

abstract class BaseActivity : Activity() {
    private var themeSig = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(Pal.styleRes())
        Pal.refresh(this)
        themeSig = Pal.signature()
        super.onCreate(savedInstanceState)
        styleBars()
    }

    /** Every screen forwards permission answers to ContactActions (the Google-accounts question can be asked from any of them). */
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        ContactActions.onPermissionResult(requestCode)
    }

    override fun onResume() {
        super.onResume()
        Pal.refresh(this)
        // [OWNER] theme changed in Settings (or the phone switched day/night while in "follow phone" mode).
        if (Pal.signature() != themeSig) recreate()
    }

    /** [COMMON] status and navigation bars take the screen colour, icons turn dark on a light screen. */
    @Suppress("DEPRECATION")
    private fun styleBars() {
        window.statusBarColor = Pal.bg
        window.navigationBarColor = Pal.bg
        val light = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        val flags = window.decorView.systemUiVisibility
        window.decorView.systemUiVisibility = if (Pal.dark) flags and light.inv() else flags or light
    }
}
