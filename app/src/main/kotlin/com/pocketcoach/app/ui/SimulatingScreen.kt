package com.pocketcoach.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * Full-screen "Simulating..." panel, drawn instead of every other screen while a slow simulation runs in the
 * background (see AppViewModel.busyLabel). It has no buttons, so nothing can be tapped until the work is done.
 */
@Composable
fun SimulatingScreen(label: String) {
    Box(Modifier.fillMaxSize().background(Fo.Navy).padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.fillMaxWidth().clip(PanelShape).background(Fo.Card).border(1.dp, Fo.Line, PanelShape).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CircularProgressIndicator(modifier = Modifier.size(40.dp), color = Fo.Accent, strokeWidth = 3.dp)
            Gap(16.dp)
            Text("SIMULATING", style = FoType.label)
            Gap(4.dp)
            Text(label, style = FoType.title, textAlign = TextAlign.Center)
            Gap(8.dp)
            Text("One moment, coach. The staff are working through it.", style = FoType.small.copy(color = Fo.Muted), textAlign = TextAlign.Center)
        }
    }
}
