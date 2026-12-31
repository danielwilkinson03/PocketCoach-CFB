package com.pocketcoach.app.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import com.pocketcoach.app.AppPrefs
import com.pocketcoach.app.ui.AppTheme
import com.pocketcoach.app.ui.Fo
import com.pocketcoach.app.ui.LocalAccent
import com.pocketcoach.app.ui.LocalStudio
import com.pocketcoach.app.ui.PocketCoachTheme
import com.pocketcoach.app.ui.WidgetSetupEditor
import com.pocketcoach.engine.model.TeamTheme

/**
 * Opens when a widget is placed, and again from the widget's pencil/Customize button (Android 12+):
 * pick the career save, the lines and the look. Backing out of a brand-new widget cancels placing it.
 */
class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // White clock and battery icons always: the app's bars are dark even when the phone is in light mode.
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        super.onCreate(savedInstanceState)
        val id = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        // Until Save is tapped, leaving means "don't place it".
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        AppPrefs(this).load()
        val initial = WidgetPrefs.load(this, id)
        setContent {
            PocketCoachTheme {
                AppTheme.use(TeamTheme.DEFAULT_MENU.colors)
                CompositionLocalProvider(LocalStudio provides true, LocalAccent provides Fo.Accent) {
                    BackHandler { finish() }
                    Box(Modifier.fillMaxSize().background(Fo.Navy).safeDrawingPadding()) {
                        WidgetSetupEditor(
                            ctx = this@WidgetConfigActivity,
                            initial = initial,
                            onSave = { setup ->
                                WidgetPrefs.save(this@WidgetConfigActivity, id, setup)
                                HomeWidgetProvider.update(this@WidgetConfigActivity, id)
                                setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                                finish()
                            },
                            onCancel = { finish() },
                        )
                    }
                }
            }
        }
    }
}
