package com.pocketcoach.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pocketcoach.engine.season.Atmosphere
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.ScheduledGame

/**
 * Big-game banner for your game this week: the pregame show on campus, prime time, a blackout (or other color-out)
 * and homecoming, with what each one does. A head coach can move the school's color-out to a home game once a season.
 * [update] is null where nothing may change (screenshots).
 */
@Composable
internal fun BigGameBanner(c: Career, game: ScheduledGame, version: Int, update: (((Career) -> Unit) -> Unit)?) {
    val big = remember(c.season, c.week, version) { Atmosphere.forGame(c, game) }
    val neutralShow = remember(c.season, c.week, version) { Atmosphere.showAtNeutralSite(c, game) }
    val moveWhy = remember(c.season, c.week, version) { Atmosphere.canMoveColorOut(c, game) }
    var msg by remember { mutableStateOf<String?>(null) }
    val userHome = game.homeId == c.userTeamId && !game.neutral
    val canMove = update != null && moveWhy == null && userHome
    if (!big.any && !neutralShow && !canMove && msg == null) return
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        if (big.any || neutralShow) {
            Text("BIG GAME", style = FoType.label.copy(color = Fo.Gold))
            val crowd = if (userHome) "your crowd" else "their crowd"
            if (big.showOnCampus) Text("Saturday Countdown is live on campus before kickoff: a national TV audience and a crowd that shows up early (louder crowd; official visits this week land harder).", style = FoType.small)
            if (neutralShow) Text("Saturday Countdown is broadcasting from this game: the whole country is watching.", style = FoType.small)
            if (big.primeTime) Text("Moved to prime time: a night kickoff under the lights.", style = FoType.small)
            if (big.colorOut.isNotBlank()) Text("${big.colorOut}: every seat one color, and $crowd gets louder.", style = FoType.small)
            if (big.homecoming) Text("Homecoming: the alumni are back.${if (userHome) " Win and they give to the facilities fund; lose and they grumble." else " Spoil it for them."}", style = FoType.small)
        }
        if (canMove && update != null) {
            val name = Atmosphere.colorOutName(c, c.userTeamId)
            val current = Atmosphere.colorOutWeek(c, c.userTeamId)
            Text("Your $name is set for ${if (current != null) "Week $current" else "no game yet"}. You can move it once a season.", style = FoType.small.copy(color = Fo.Text2))
            SmallButton("Make this our $name", Modifier.fillMaxWidth().padding(top = 4.dp)) { update { msg = Atmosphere.moveColorOut(it, game) } }
        }
        msg?.let { Text(it, style = FoType.small.copy(color = Fo.Gold)) }
    }
}

/** Short tag for a schedule row: "Homecoming", "Blackout", "Countdown on campus". */
internal fun bigGameTag(c: Career, g: ScheduledGame): String = Atmosphere.forGame(c, g).labels().joinToString(" · ")
