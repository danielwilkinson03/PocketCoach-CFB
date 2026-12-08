package com.pocketcoach.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.HubTab
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.clinic.GuideSpot
import com.pocketcoach.engine.clinic.GuideTip

/** Which first-week tip spot a (non-game) screen is. The game screen picks its own spots from the call waiting. */
fun guideSpotOf(s: Screen): GuideSpot? = when (s) {
    Screen.NewCareer -> GuideSpot.NEW_CAREER
    is Screen.Hub -> if (s.tab == HubTab.WEEK) GuideSpot.WEEK_HUB else null
    Screen.Practice -> GuideSpot.PRACTICE
    Screen.GamePlan -> GuideSpot.GAME_PLAN
    Screen.DepthChart -> GuideSpot.DEPTH_CHART
    Screen.LockerRoom -> GuideSpot.LOCKER_ROOM
    Screen.PreGame -> GuideSpot.GAME_DAY
    Screen.PostGame -> GuideSpot.POST_GAME
    Screen.OpponentFilm -> GuideSpot.OPPONENT_FILM
    is Screen.InjuryReport -> GuideSpot.INJURY_REPORT
    is Screen.CallSheet -> GuideSpot.CALL_SHEET
    is Screen.RivalryWeek -> GuideSpot.RIVALRY_WEEK
    else -> null
}

/**
 * The guided first week: when the tour is running and [spot] has a tip waiting, a card over the bottom of the
 * screen says what this screen is for. "Got it" closes it, "Skip tour" ends the whole tour. The screen behind is
 * dimmed and can't be tapped until the card is closed (on game day the clocks are stopped meanwhile).
 * Standalone games (exhibitions, scenarios, Historic Moments) never show tips.
 */
@Composable
fun GuideOverlay(vm: AppViewModel, spot: GuideSpot?) {
    val tip = guideTipAt(vm, spot) ?: return
    CompositionLocalProvider(LocalStudio provides true) {
        Box(
            Modifier.fillMaxSize().background(Color(0x99000000))
                // Swallow taps on the dimmed screen behind the card.
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { },
            contentAlignment = Alignment.BottomCenter,
        ) {
            PcCard(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp), highlight = true) {
                Text("FIRST WEEK TOUR", style = FoType.label.copy(color = Fo.Gold))
                Gap(4.dp)
                Text(tip.title, style = FoType.title)
                Gap(6.dp)
                tip.lines.forEach { Text(it, style = FoType.body, modifier = Modifier.padding(bottom = 6.dp)) }
                Gap(4.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!tip.last) SmallButton("Skip tour", Modifier.weight(1f)) { vm.guide.finish() }
                    BigButton(if (tip.last) "Finish tour" else "Got it", Modifier.weight(1f), gold = true) {
                        vm.haptics.tick()
                        vm.guide.close(tip)
                    }
                }
            }
        }
    }
}

/** The first-week tip waiting at [spot], or null (tour off, already seen, or a standalone game). */
fun guideTipAt(vm: AppViewModel, spot: GuideSpot?): GuideTip? {
    if (spot == null) return null
    if (vm.exhibition != null && spot in GAME_SPOTS) return null
    if (spot != GuideSpot.NEW_CAREER && vm.career == null) return null
    return vm.guide.tipAt(spot)
}

private val GAME_SPOTS = setOf(
    GuideSpot.GAME_DAY, GuideSpot.OFFENSE_CALL, GuideSpot.DEFENSE_CALL, GuideSpot.AFTER_FIRST_SNAP, GuideSpot.POST_GAME, GuideSpot.HALFTIME,
)
