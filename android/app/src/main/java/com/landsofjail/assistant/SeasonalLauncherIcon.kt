package com.landsofjail.assistant

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import java.util.Calendar

/**
 * Selects the launcher artwork from the real calendar seasons in the
 * Northern Hemisphere (meteorological seasons). No network or permissions.
 */
internal object SeasonalLauncherIcon {
    private val aliases = listOf(
        "MainActivityWinter",
        "MainActivitySpring",
        "MainActivitySummer",
        "MainActivityAutumn"
    )

    fun refresh(context: Context) {
        val month = Calendar.getInstance().get(Calendar.MONTH) + 1
        val activeAlias = when (month) {
            12, 1, 2 -> "MainActivityWinter"
            3, 4, 5 -> "MainActivitySpring"
            6, 7, 8 -> "MainActivitySummer"
            else -> "MainActivityAutumn"
        }
        val packageManager = context.packageManager
        val activeComponent = ComponentName(context, "${context.packageName}.$activeAlias")
        packageManager.setComponentEnabledSetting(
            activeComponent,
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP
        )
        aliases.filterNot { it == activeAlias }.forEach { alias ->
            packageManager.setComponentEnabledSetting(
                ComponentName(context, "${context.packageName}.$alias"),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP
            )
        }
    }
}
