package com.pocketcoach.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.HubTab
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.season.Award
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CoachGame
import com.pocketcoach.engine.season.CoachProfile
import com.pocketcoach.engine.season.Split

enum class ProfileTab(val label: String) { OVERVIEW("Overview"), SEASONS("Seasons"), OPPONENTS("Opponents"), PRODUCED("Produced") }

/** Your coach profile: career record every way it can be cut, your awards, and the players your programs produced. */
@Composable
fun CoachProfileScreen(vm: AppViewModel) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    CoachProfileContent(c, onBack = { vm.go(Screen.Hub(HubTab.CAREER)) }, onTree = { vm.go(Screen.CoachingTree(Screen.CoachProfile)) })
}

@Composable
fun CoachProfileContent(c: Career, start: ProfileTab = ProfileTab.OVERVIEW, onTree: () -> Unit = {}, onBack: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(start) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Coach profile", onBack = onBack, subtitle = "${c.role.longLabel}, ${c.userTeam.school}")
        SubTabs(ProfileTab.entries.map { it to it.label }, tab) { tab = it }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            Gap(10.dp)
            when (tab) {
                ProfileTab.OVERVIEW -> ProfileOverview(c)
                ProfileTab.SEASONS -> ProfileSeasons(c)
                ProfileTab.OPPONENTS -> ProfileOpponents(c)
                ProfileTab.PRODUCED -> ProfileProduced(c, onTree)
            }
            Gap(20.dp)
        }
    }
}

/** One table row: cells with weights, numbers right-aligned. */
@Composable
private fun Cells(vararg cols: Pair<String, Float>, end: Set<Int> = emptySet(), first: Boolean = false, strong: Boolean = false) {
    if (!first) Hairline(Fo.LineSoft)
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        cols.forEachIndexed { i, (text, w) ->
            val style = if (i in end) FoType.data else if (strong && i == 0) FoType.bodyStrong else FoType.body.copy(fontSize = FoType.small.fontSize)
            Text(text, style = style, modifier = Modifier.weight(w), textAlign = if (i in end) TextAlign.End else TextAlign.Start, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SplitTable(title: String, rows: List<Split>, note: String? = null) {
    if (rows.isEmpty()) return
    Panel(title) {
        TableHeader("" to 2.4f, "W-L" to 1f, "Pct" to 0.9f, end = setOf(1, 2), hPad = 12.dp)
        rows.forEachIndexed { i, s ->
            Cells((if (s.note.isNotEmpty()) "${s.label} (${s.note})" else s.label) to 2.4f, s.record to 1f, CoachProfile.pctText(s) to 0.9f, end = setOf(1, 2), first = i == 0)
        }
        if (note != null) {
            Hairline(Fo.LineSoft)
            Text(note, style = FoType.small.copy(color = Fo.Muted), modifier = Modifier.padding(12.dp))
        }
    }
    Gap(12.dp)
}

private fun gameLine(c: Career, g: CoachGame): String {
    val rank = if (g.oppRank in 1..25) "No. ${g.oppRank} " else ""
    val where = if (g.label.isNotEmpty()) " · ${g.label}" else ""
    return "${g.season} ${if (g.won) "W" else "L"} ${g.score} ${g.siteWord} $rank${CoachProfile.opponentName(c, g)}$where"
}

@Composable
private fun ProfileOverview(c: Career) {
    val total = CoachProfile.overall(c)
    val (natl, conf, playoffs) = CoachProfile.titles(c)
    val seasons = CoachProfile.seasons(c)
    Panel("Career record") {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.Bottom) {
            Text(total.record, style = FoType.bigData, modifier = Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End) {
                Text(CoachProfile.pctText(total), style = FoType.data)
                Text("${seasons.size} season${if (seasons.size == 1) "" else "s"}", style = FoType.small)
            }
        }
        Hairline(Fo.LineSoft)
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("National titles" to natl, "Conf. titles" to conf, "Playoffs" to playoffs, "Reputation" to c.reputation).forEach { (k, n) ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$n", style = FoType.data)
                    Text(k.uppercase(), style = FoType.label)
                }
            }
        }
    }
    Gap(12.dp)
    SplitTable("By role", CoachProfile.byRole(c))
    val stints = CoachProfile.stints(c)
    if (stints.isNotEmpty()) {
        Panel("By school") {
            stints.forEachIndexed { i, s ->
                val extras = listOfNotNull(
                    s.nationalTitles.takeIf { it > 0 }?.let { "$it national title${if (it > 1) "s" else ""}" },
                    s.confTitles.takeIf { it > 0 }?.let { "$it conf. title${if (it > 1) "s" else ""}" },
                    s.playoffs.takeIf { it > 0 }?.let { "$it playoff${if (it > 1) "s" else ""}" },
                    s.bowls.takeIf { it > 0 }?.let { "$it bowl${if (it > 1) "s" else ""}" },
                )
                PanelRow(
                    c.info(s.teamId).school,
                    "${s.years} · ${s.roles.joinToString("/") { it.label }}" + if (extras.isNotEmpty()) " · ${extras.joinToString(", ")}" else "",
                    status = "${s.wins}-${s.losses}", statusColor = Fo.Text, first = i == 0,
                )
            }
        }
        Gap(12.dp)
    }
    val since = c.coachLog.since
    val partial = c.history.any { it.season < since }
    val logNote = if (partial) "Game-by-game splits count from $since, when this profile started keeping every game." else null
    SplitTable("Postseason", CoachProfile.postseason(c).filter { it.games > 0 }, logNote)
    SplitTable("By situation", CoachProfile.splits(c), logNote)
    val best = CoachProfile.bestWins(c)
    if (best.isNotEmpty()) {
        Panel("Signature wins") { best.forEachIndexed { i, g -> PanelRow(gameLine(c, g), "${c.info(g.teamId).abbr} ${g.role.label}", first = i == 0) } }
        Gap(12.dp)
    }
    val worst = CoachProfile.worstLosses(c)
    if (worst.isNotEmpty()) {
        Panel("Toughest losses") { worst.forEachIndexed { i, g -> PanelRow(gameLine(c, g), "as No. ${g.ourRank} ${c.info(g.teamId).abbr}", first = i == 0) } }
        Gap(12.dp)
    }
    val awards = CoachProfile.coachAwards(c)
    Panel("Coaching honors") {
        if (awards.isEmpty()) Text("Coach of the Year awards, the Broyles Award and Rings of Honor you earn show up here.", style = FoType.small, modifier = Modifier.padding(12.dp))
        awards.forEachIndexed { i, a -> Cells(a to 1f, first = i == 0) }
    }
    Gap(12.dp)
    val trophies = com.pocketcoach.engine.season.Rivalries.state(c)
    Panel("Streaks") {
        Cells("Current" to 2f, CoachProfile.streakText(trophies.coachStreak) to 1f, end = setOf(1), first = true)
        Cells("Longest win streak" to 2f, "${trophies.coachLongest}" to 1f, end = setOf(1))
        Cells("Rivalry trophies won" to 2f, "${trophies.trophyCase.size}" to 1f, end = setOf(1))
    }
}

@Composable
private fun ProfileSeasons(c: Career) {
    val seasons = CoachProfile.seasons(c).asReversed()
    Panel("Season by season") {
        if (seasons.isEmpty()) Text("Your first season shows up here after your first game.", style = FoType.small, modifier = Modifier.padding(12.dp))
        seasons.forEachIndexed { i, s ->
            val finish = buildString {
                append(s.finish)
                if (s.confChamp && s.finish != "Conference champion") append(", conf. champ")
                if (s.rank in 1..25) append(" · No. ${s.rank}")
                if (s.grade >= 0) append(" · grade ${s.grade}")
            }
            PanelRow("${s.season}  ${c.info(s.teamId).school} · ${s.role.label}", finish, status = "${s.wins}-${s.losses}", statusColor = Fo.Text, first = i == 0)
        }
    }
    Gap(12.dp)
    val post = CoachProfile.postseasonGames(c)
    if (post.isNotEmpty()) {
        Panel("Postseason games") { post.forEachIndexed { i, g -> PanelRow(gameLine(c, g), "${c.info(g.teamId).abbr} ${g.role.label}", status = if (g.won) "W" else "L", statusColor = if (g.won) Fo.Good else Fo.Bad, first = i == 0) } }
    }
}

@Composable
private fun ProfileOpponents(c: Career) {
    val opps = CoachProfile.opponents(c)
    Panel("Record vs every opponent") {
        TableHeader("Opponent" to 1.7f, "Last" to 1.3f, "Streak" to 0.9f, "W-L" to 0.7f, end = setOf(3), hPad = 12.dp)
        if (opps.isEmpty()) Text("Every team you play is listed here.", style = FoType.small, modifier = Modifier.padding(12.dp))
        opps.forEachIndexed { i, o ->
            val last = o.last?.let { "${it.season} ${if (it.won) "W" else "L"} ${it.score}" } ?: ""
            Cells(o.name to 1.7f, last to 1.3f, CoachProfile.streakText(o.streak) to 0.9f, "${o.wins}-${o.losses}" to 0.7f, end = setOf(3), first = i == 0)
        }
    }
}

@Composable
private fun ProfileProduced(c: Career, onTree: () -> Unit) {
    val p = CoachProfile.produced(c)
    val tree = com.pocketcoach.engine.season.CoachingTree.summary(c)
    Panel("Coaches produced", trailing = "Coaching tree", onTrailing = onTree) {
        Cells("Coaches in your tree" to 2f, "${tree.coaches}" to 1f, end = setOf(1), first = true)
        Cells("Became head coaches" to 2f, "${tree.headCoaches}" to 1f, end = setOf(1))
        Cells("Head coaches right now" to 2f, "${tree.activeHeadCoaches}" to 1f, end = setOf(1))
        Cells("Their record as head coaches" to 2f, "${tree.hcWins}-${tree.hcLosses}" to 1f, end = setOf(1))
        Cells("Their conference / national titles" to 2f, "${tree.confTitles} / ${tree.natTitles}" to 1f, end = setOf(1))
    }
    Gap(12.dp)
    Panel("College honors") {
        Cells("${Award.HEISMAN.short} winners" to 2f, "${p.heismans.size}" to 1f, end = setOf(1), first = true)
        Cells("National award winners" to 2f, "${p.nationalAwards.size + p.heismans.size}" to 1f, end = setOf(1))
        Cells("First-team All-Americans" to 2f, "${p.allAmericaFirst}" to 1f, end = setOf(1))
        Cells("All-Americans (any team)" to 2f, "${p.allAmerica}" to 1f, end = setOf(1))
        (p.heismans + p.nationalAwards).take(12).forEach { Cells(it to 1f) }
    }
    Gap(12.dp)
    Panel("In the NFL") {
        Cells("Players drafted" to 2f, "${p.drafted}" to 1f, end = setOf(1), first = true)
        Cells("First-round picks" to 2f, "${p.firstRounders}" to 1f, end = setOf(1))
        Cells("Active NFL players" to 2f, "${p.activePros}" to 1f, end = setOf(1))
        Cells("Pro Bowls" to 2f, "${p.proBowls}" to 1f, end = setOf(1))
        Cells("First-team All-Pros" to 2f, "${p.allPros}" to 1f, end = setOf(1))
        Cells("Super Bowl rings" to 2f, "${p.superBowlRings}" to 1f, end = setOf(1))
        Cells("Pro Football Hall of Fame" to 2f, "${p.proHallOfFame}" to 1f, end = setOf(1))
    }
    if (p.topPicks.isNotEmpty()) {
        Gap(12.dp)
        Panel("Highest draft picks") { p.topPicks.forEachIndexed { i, s -> Cells(s to 1f, first = i == 0) } }
    }
    Gap(8.dp)
    Text("Counts players who played for you. Honors count the school you coached that season.", style = FoType.small.copy(color = Fo.Muted))
}
