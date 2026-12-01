package com.example.pulsetransit

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.example.pulsetransit.data.HolidayIcon
import com.example.pulsetransit.data.SettingsRepository
import com.example.pulsetransit.data.journey.JourneyStore
import org.koin.core.context.GlobalContext

/**
 * Shows the flag icon on Norway's national day ([HolidayIcon]) by enabling one of the manifest's
 * two launcher aliases and disabling the other, which is the only way Android lets an app change its
 * icon.
 *
 * Nothing checks in the background: the icon follows the day when the app is used. Android closes a
 * task whose launcher entry is disabled, so the swap is made as [AppActivity] stops, not while it is
 * on screen, and not while a journey is followed. The flag therefore appears once the app has been
 * opened and left on the day, and goes the first time it is used afterwards.
 */
object LauncherIcon {
    private const val EVERYDAY = "com.example.pulsetransit.MainActivity"
    private const val HOLIDAY = "com.example.pulsetransit.HolidayLauncher"

    /** Puts up the icon today calls for. Call when the app leaves the screen. */
    fun update(context: Context) {
        val koin = GlobalContext.get()
        if (koin.get<JourneyStore>().active.value != null) return
        val holiday = HolidayIcon.isDue(koin.get<SettingsRepository>(), System.currentTimeMillis())
        // The new entry first, so the launcher never sees the app without one.
        if (holiday) {
            setEnabled(context, HOLIDAY, enabled = true, byDefault = false)
            setEnabled(context, EVERYDAY, enabled = false, byDefault = true)
        } else {
            setEnabled(context, EVERYDAY, enabled = true, byDefault = true)
            setEnabled(context, HOLIDAY, enabled = false, byDefault = false)
        }
    }

    /** Changes nothing when the entry is already as wanted: every change makes launchers reload the app. */
    private fun setEnabled(
        context: Context,
        className: String,
        enabled: Boolean,
        byDefault: Boolean,
    ) {
        val component = ComponentName(context, className)
        val packageManager = context.packageManager
        val isEnabled =
            when (packageManager.getComponentEnabledSetting(component)) {
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> byDefault
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                else -> false
            }
        if (isEnabled == enabled) return
        packageManager.setComponentEnabledSetting(
            component,
            if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
    }
}
