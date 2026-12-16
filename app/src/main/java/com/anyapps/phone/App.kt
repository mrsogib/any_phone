/*
 * File: App.kt
 * WHAT: The Application class. Runs once when the app process starts.
 * WHY:  - Gives every other file a safe, always-valid Context (App.instance), so storage and
 *         call code never needs to pass a Context around just to read a setting.
 *       - Creates the notification channels once, early, because the very first incoming call
 *         can arrive before any screen of the app has ever been opened.
 * TAGS: [COMMON] standard Android plumbing, nothing owner-specific.
 */
package com.anyapps.phone
// USES (platform APIs, no third-party libraries): Application

import android.app.Application

class App : Application() {

    override fun onCreate() {
        super.onCreate()
        instance = this
        // [COMMON] channels must exist before the first notification is posted.
        CallNotifier.createChannels(this)
    }

    companion object {
        lateinit var instance: App
            private set
    }
}
