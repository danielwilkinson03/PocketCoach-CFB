package com.pocketcoach.app.widget

import android.content.Context
import com.pocketcoach.engine.season.WidgetStat

/** How one placed widget is set up: which career, which lines, which look. */
data class WidgetSetup(
    /** Save slot 1..5, or 0 for "whichever career I played last". */
    val slot: Int = 0,
    val stats: List<WidgetStat> = WidgetStat.DEFAULTS,
    /** True = the career's school colors; false = the black and metallic gold look. */
    val schoolColors: Boolean = false,
)

/**
 * Per-widget settings in their own SharedPreferences file, keyed by the widget's id. Widget ids are new after a
 * restore to another phone, so old entries are simply unused; [forget] clears one when its widget is removed.
 */
object WidgetPrefs {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("widget_prefs", Context.MODE_PRIVATE)

    fun load(ctx: Context, id: Int): WidgetSetup {
        val p = prefs(ctx)
        if (!p.contains("stats_$id")) return WidgetSetup()
        return WidgetSetup(
            slot = p.getInt("slot_$id", 0),
            stats = WidgetStat.parse(p.getString("stats_$id", null)),
            schoolColors = p.getBoolean("school_$id", false),
        )
    }

    fun save(ctx: Context, id: Int, s: WidgetSetup) {
        prefs(ctx).edit()
            .putInt("slot_$id", s.slot)
            .putString("stats_$id", s.stats.joinToString(",") { it.name })
            .putBoolean("school_$id", s.schoolColors)
            .apply()
    }

    fun forget(ctx: Context, id: Int) {
        prefs(ctx).edit().remove("slot_$id").remove("stats_$id").remove("school_$id").apply()
    }
}
