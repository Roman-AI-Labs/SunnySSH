package com.sunnyssh.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.sunnyssh.app.data.SettingsStore

/** Starts the foreground API service after boot when the user enabled Start on boot. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val settings = SettingsStore(context).value
        if (settings.startOnBoot) {
            SunnySshService.start(context)
        }
    }
}
