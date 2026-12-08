package com.pocketcoach.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.View
import android.widget.RemoteViews
import com.pocketcoach.app.ExhibitionStore
import com.pocketcoach.app.MainActivity
import com.pocketcoach.app.R
import com.pocketcoach.app.SaveStore
import com.pocketcoach.engine.season.HomeWidget
import com.pocketcoach.engine.season.WidgetLine
import com.pocketcoach.engine.season.WidgetStat
import java.util.concurrent.Executors

/**
 * The home screen widget: a small card with the lines the player picked (see [WidgetStat]) for one career save
 * (or the last one played) plus the Historic Moment lines. Each save writes a small summary next to the slot
 * ([SaveStore.widgetCareer]), so drawing the widget never runs the game. It redraws after saves (at most every
 * couple of seconds, see [refreshAll]) and every 30 minutes, so the Daily Moment turns over after midnight.
 */
class HomeWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val done = goAsync()
        val app = context.applicationContext
        worker.execute {
            try {
                for (id in ids) runCatching { manager.updateAppWidget(id, build(app, id)) }
            } finally {
                done.finish()
            }
        }
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        for (id in ids) WidgetPrefs.forget(context, id)
    }

    companion object {
        private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "widget").apply { isDaemon = true } }
        private val main = Handler(Looper.getMainLooper())
        private val TOKEN = Any()

        private const val GOLD = 0xFFD4AF37.toInt()
        private val ROWS = listOf(
            Triple(R.id.w_row1, R.id.w_label1, R.id.w_value1),
            Triple(R.id.w_row2, R.id.w_label2, R.id.w_value2),
            Triple(R.id.w_row3, R.id.w_label3, R.id.w_value3),
            Triple(R.id.w_row4, R.id.w_label4, R.id.w_value4),
            Triple(R.id.w_row5, R.id.w_label5, R.id.w_value5),
        )

        /**
         * Ask every placed widget to redraw. Saves come in bursts (every snap of a game), so requests within
         * 1.5 seconds of each other are folded into one.
         */
        fun refreshAll(context: Context) {
            val app = context.applicationContext
            main.removeCallbacksAndMessages(TOKEN)
            main.postAtTime({ sendUpdate(app) }, TOKEN, SystemClock.uptimeMillis() + 1_500)
        }

        private fun sendUpdate(app: Context) {
            val manager = AppWidgetManager.getInstance(app) ?: return
            val ids = runCatching { manager.getAppWidgetIds(ComponentName(app, HomeWidgetProvider::class.java)) }.getOrNull()
            if (ids == null || ids.isEmpty()) return
            app.sendBroadcast(
                Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
                    .setClass(app, HomeWidgetProvider::class.java)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids),
            )
        }

        /** Redraw one widget now (after its settings change). */
        fun update(context: Context, id: Int) {
            val app = context.applicationContext
            worker.execute { runCatching { AppWidgetManager.getInstance(app).updateAppWidget(id, build(app, id)) } }
        }

        /** The widget's picture for [id], from its settings and the saved files. Runs off the main thread. */
        fun build(ctx: Context, id: Int): RemoteViews {
            val setup = WidgetPrefs.load(ctx, id)
            val store = SaveStore(ctx)
            val slot = if (setup.slot in 1..SaveStore.SLOTS) setup.slot else store.lastSlot
            val career = store.widgetCareer(slot)
            val needsCareer = setup.stats.any { it.career }
            val standalone = if (setup.stats.any { !it.career }) {
                HomeWidget.standalone(ExhibitionStore(ctx).load(), java.time.LocalDate.now().toEpochDay())
            } else emptyMap()

            val v = RemoteViews(ctx.packageName, R.layout.widget_home)
            val school = setup.schoolColors && career != null
            val bar = if (school) 0xFF000000.toInt() or career!!.bar else Color.BLACK
            val accent = if (school) 0xFF000000.toInt() or career!!.accent else GOLD
            v.setInt(R.id.w_header, "setBackgroundColor", bar)
            if (school) {
                v.setImageViewResource(R.id.w_stripe, R.drawable.widget_flat_stripe)
                v.setInt(R.id.w_stripe, "setColorFilter", accent)
            } else {
                v.setImageViewResource(R.id.w_stripe, R.drawable.widget_gold_stripe)
            }
            when {
                career != null -> {
                    v.setTextViewText(R.id.w_title, "${career.school} ${career.nickname}".uppercase())
                    v.setTextViewText(R.id.w_sub, "${career.role} · ${career.season}")
                }
                else -> {
                    v.setTextViewText(R.id.w_title, "POCKETCOACH CFB")
                    v.setTextViewText(R.id.w_sub, if (needsCareer) "Slot $slot empty" else "")
                }
            }
            // On a school's own bar the subtitle stays white; on black it wears the gold.
            v.setTextColor(R.id.w_sub, if (school) Color.WHITE else GOLD)

            val lines: List<WidgetLine> = setup.stats.mapNotNull { s ->
                if (s.career) career?.lines?.get(s.name) else standalone[s.name]
            }
            val empty = lines.isEmpty()
            v.setViewVisibility(R.id.w_empty, if (empty) View.VISIBLE else View.GONE)
            if (empty) {
                v.setTextViewText(
                    R.id.w_empty,
                    if (needsCareer) "No career in slot $slot yet. Tap to open PocketCoach." else "Tap and hold to pick what this widget shows.",
                )
            }
            ROWS.forEachIndexed { i, (row, label, value) ->
                val line = lines.getOrNull(i)
                v.setViewVisibility(row, if (line == null) View.GONE else View.VISIBLE)
                if (line != null) {
                    v.setTextViewText(label, line.label.uppercase())
                    v.setTextColor(label, accent)
                    v.setTextViewText(value, valueText(line))
                }
            }

            val open = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val pi = PendingIntent.getActivity(ctx, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            v.setOnClickPendingIntent(R.id.w_root, pi)
            return v
        }

        /** "at Michigan" in bold, then " · Sat Nov 28" in grey. */
        private fun valueText(line: WidgetLine): CharSequence {
            val b = SpannableStringBuilder(line.value)
            b.setSpan(StyleSpan(android.graphics.Typeface.BOLD), 0, b.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (line.hint.isNotBlank()) {
                val start = b.length
                b.append("  ").append(line.hint)
                b.setSpan(ForegroundColorSpan(0xFF9AA0AA.toInt()), start, b.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            return b
        }
    }
}
