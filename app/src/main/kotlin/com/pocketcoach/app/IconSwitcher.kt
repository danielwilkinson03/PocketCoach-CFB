package com.pocketcoach.app

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.pocketcoach.engine.model.DataPack
import com.pocketcoach.engine.model.TeamTheme

/**
 * Switches the home-screen icon between the coach-headset colorways. Android has no API to change an
 * app's icon directly, so the manifest declares one launcher "activity-alias" per color pair (generated
 * by TeamThemeTest) and exactly one is enabled at a time.
 *
 * Limits, as Android works: the launcher can take a few seconds to redraw, and some launchers move or
 * drop the home-screen shortcut when the icon changes (the app drawer always has it).
 */
object IconSwitcher {
    private const val PREFIX = "com.pocketcoach.app.icon."
    const val DEFAULT = "Default"

    /** The alias name for a team, or [DEFAULT] for no team. */
    fun keyFor(pack: DataPack, teamId: String?): String =
        pack.teams.firstOrNull { it.id == teamId }?.let { TeamTheme.of(it).iconKey } ?: DEFAULT

    fun apply(context: Context, pack: DataPack, teamId: String?) {
        val pm = context.packageManager
        val wanted = keyFor(pack, teamId)
        val all = listOf(DEFAULT) + pack.teams.map { TeamTheme.of(it).iconKey }.distinct()
        // Turn the new icon on before turning the others off, so the app is never left without a launcher icon.
        val shown = when {
            set(pm, context, wanted, true) -> wanted
            set(pm, context, DEFAULT, true) -> DEFAULT
            else -> return
        }
        disableAllBut(pm, context, all, shown)
    }

    private fun disableAllBut(pm: PackageManager, context: Context, all: List<String>, keep: String) {
        all.filter { it != keep }.forEach { set(pm, context, it, false) }
    }

    /** Returns false if that alias doesn't exist (icons not regenerated after a data-pack change). */
    private fun set(pm: PackageManager, context: Context, key: String, enabled: Boolean): Boolean = runCatching {
        val cn = ComponentName(context, PREFIX + key)
        val current = pm.getComponentEnabledSetting(cn)
        val isOn = when (current) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> key == DEFAULT
            else -> false
        }
        if (isOn != enabled) {
            pm.setComponentEnabledSetting(
                cn,
                if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
        true
    }.getOrDefault(false)
}
