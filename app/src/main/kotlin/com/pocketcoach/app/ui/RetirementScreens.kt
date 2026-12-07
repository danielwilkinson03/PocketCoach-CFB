package com.pocketcoach.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.unit.dp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.Retirement
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.season.Yearbook
import com.pocketcoach.engine.season.plural

/**
 * Retirement controls: announce a farewell season, or retire on the spot between seasons. Shown on the Career tab,
 * the season review and the coaching carousel. Retiring asks twice, since it ends the save for good.
 */
@Composable
fun RetirementCard(vm: AppViewModel, c: Career) {
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    var confirm by rememberSaveable { mutableStateOf(0) } // 1 = farewell, 2 = retire now
    PcCard(Modifier.fillMaxWidth(), highlight = confirm != 0) {
        when {
            c.farewellSeason != 0 && c.farewellSeason > c.season ->
                Text("Your farewell season: ${c.farewellSeason}. One more year on the sideline, then you retire.", style = FoType.bodyStrong)
            Retirement.finalReview(c) ->
                Text("That was your farewell season. Retire to close the book and write your yearbook.", style = FoType.bodyStrong)
            c.farewellSeason != 0 ->
                Text("This is your farewell season. Recruits know you're leaving, and the boss won't fire you. You retire after the season review.", style = FoType.bodyStrong)
            else -> Text("Retiring ends this career for good. Your save moves to the Retired section with a full career yearbook.", style = FoType.small)
        }
        val target = Retirement.announceTarget(c)
        val canRetire = Retirement.retireProblem(c) == null
        when (confirm) {
            1 -> {
                Gap(6.dp)
                Text("Make $target your last season? You can't take it back. Your players rally around you (team chemistry up), " +
                    "but recruits shy away from a coach on his way out, and no other school will call.", style = FoType.body)
                Gap(8.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallButton("Not yet", Modifier.weight(1f)) { confirm = 0 }
                    SmallButton("Announce it", Modifier.weight(1f)) { vm.announceFarewell(); confirm = 0 }
                }
            }
            2 -> {
                Gap(6.dp)
                Text("Retire now? This career ends and can't be played again. You'll be able to read its yearbook any time from the title screen.", style = FoType.body)
                Gap(8.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallButton("Keep coaching", Modifier.weight(1f)) { confirm = 0 }
                    SmallButton("Retire", Modifier.weight(1f)) { confirm = 0; vm.retireNow() }
                }
            }
            else -> {
                if (target != 0) {
                    Gap(6.dp)
                    SmallButton(if (target == c.season) "Announce this season as my last" else "Announce $target as my last season", Modifier.fillMaxWidth()) { confirm = 1 }
                }
                if (canRetire && !Retirement.finalReview(c)) {
                    Gap(6.dp)
                    SmallButton("Retire now", Modifier.fillMaxWidth()) { confirm = 2 }
                } else if (!canRetire && c.farewellSeason == 0 && (c.phase == SeasonPhase.REGULAR || c.phase == SeasonPhase.CONF_CHAMP || c.phase == SeasonPhase.POSTSEASON)) {
                    Text("You can retire on the spot at the season review or in the offseason.", style = FoType.small.copy(color = Fo.Muted), modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
    }
}

/** Title screen: retired coaches, newest first. */
@Composable
fun RetiredSection(vm: AppViewModel) {
    if (vm.retired.isEmpty()) return
    Gap(18.dp)
    Text("RETIRED COACHES", style = FoType.label)
    Gap(6.dp)
    vm.retired.forEach { r ->
        PcCard(Modifier.fillMaxWidth().padding(vertical = 4.dp), onClick = { vm.showYearbook(r.id) }) {
            Text(r.title, style = FoType.bodyStrong)
            Text(r.detail, style = FoType.small)
            Text("Tap to open the yearbook", style = FoType.small.copy(color = Fo.Muted))
        }
    }
}

enum class YearbookTab(val label: String) { STORY("Story"), SEASONS("Seasons"), HONORS("Honors"), PLAYERS("Players"), RIVALS("Rivals"), PLAYS("Plays") }

@Composable
fun YearbookScreen(vm: AppViewModel, id: String, fresh: Boolean) {
    val yb = vm.openYearbook ?: return
    var tab by rememberSaveable { mutableStateOf(YearbookTab.STORY) }
    var replay by rememberSaveable { mutableStateOf<Long?>(null) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Coach's yearbook", onBack = { vm.toTitle() }, subtitle = "${yb.years} · ${yb.totals.record}")
        SubTabs(YearbookTab.entries.filter { it != YearbookTab.PLAYS || yb.highlights.isNotEmpty() }.map { it to it.label }, tab) { tab = it; vm.haptics.tick() }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp)) {
            when (tab) {
                YearbookTab.STORY -> StoryTab(vm, yb, id, fresh)
                YearbookTab.SEASONS -> SeasonsTab(yb)
                YearbookTab.HONORS -> HonorsTab(yb)
                YearbookTab.PLAYERS -> PlayersTab(yb)
                YearbookTab.RIVALS -> RivalsTab(yb)
                YearbookTab.PLAYS -> yb.highlights.forEach { clip ->
                    PcCard(Modifier.fillMaxWidth().padding(vertical = 4.dp), onClick = { replay = clip.id }) {
                        Text(clip.title, style = FoType.bodyStrong)
                        Text(clip.game, style = FoType.small)
                        Text("Tap to watch", style = FoType.small.copy(color = Fo.Muted))
                    }
                }
            }
            Gap(20.dp)
        }
    }
    replay?.let { cid ->
        yb.highlights.firstOrNull { it.id == cid }?.let { clip ->
            val item = ReplayItem(clip.toAnim(), clip.ballOn, yb.info(clip.offenseId), yb.info(clip.defenseId), yb.info(clip.homeId), clip.offenseIsHome,
                title = clip.title, detail = "${clip.game} · ${clip.situation}", text = clip.text)
            ReplayViewer(item, starred = null, onStar = {}, onClose = { replay = null })
        }
    }
}

@Composable
private fun StoryTab(vm: AppViewModel, yb: Yearbook, id: String, fresh: Boolean) {
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var note by rememberSaveable { mutableStateOf<String?>(null) }
    val team = yb.info(yb.finalTeamId)
    PcCard(Modifier.fillMaxWidth(), highlight = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TeamBadge(team)
            HGap()
            Column(Modifier.weight(1f)) {
                Text(if (fresh) "Thanks for the memories, Coach" else yb.title, style = FoType.title)
                Text("${yb.years} · ${plural(yb.totals.seasons, "season")} · ${plural(yb.totals.schools, "school")}", style = FoType.small)
            }
        }
        Gap(8.dp)
        yb.story.forEach { Text(it, style = FoType.body, modifier = Modifier.padding(vertical = 3.dp)) }
    }
    SectionLabel("By the numbers")
    PcCard(Modifier.fillMaxWidth()) {
        val t = yb.totals
        KeyValue("Record", "${t.record} (${Retirement.pctText(t.pct)})")
        if (t.hcSeasons > 0) KeyValue("As head coach", "${t.hcRecord} in ${plural(t.hcSeasons, "season")}")
        KeyValue("National titles", "${t.nationalTitles}")
        KeyValue("Conference titles", "${t.confTitles}")
        KeyValue("Playoff trips", "${t.playoffs}")
        KeyValue("Postseason seasons", "${t.postseasons}")
        KeyValue("10-win seasons", "${t.tenWinSeasons}")
        KeyValue("Top-10 finishes", "${t.top10Finishes}")
        KeyValue("Longest win streak", "${t.longestWinStreak}")
        KeyValue("Trophy wins", "${t.trophies}")
        KeyValue("All-Americans coached", "${t.allAmericans}")
        KeyValue("NFL draft picks", "${t.draftPicks}" + if (t.firstRounders > 0) " (${t.firstRounders} in round 1)" else "")
        KeyValue("Reputation", "${t.reputationFinal} (peak ${t.reputationPeak})")
        KeyValue("Career earnings", com.pocketcoach.engine.season.Recruiting.money(t.earningsK))
        KeyValue("Mode", "${yb.mode.label} · ${yb.difficulty.label}")
    }
    if (yb.farewellTour.isNotEmpty()) {
        SectionLabel("The farewell tour")
        PcCard(Modifier.fillMaxWidth()) { yb.farewellTour.forEach { Text(it, style = FoType.small, modifier = Modifier.padding(vertical = 3.dp)) } }
    }
    SectionLabel("Keep it")
    val pageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { uri ->
        if (uri != null) note = if (vm.exportYearbook(uri)) "Yearbook saved. Open it in any browser, or print it." else "Couldn't save it. Try another place."
    }
    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) note = if (vm.exportRetired(id, uri)) "Backup saved. Restore it from the title screen any time." else "Couldn't save the backup. Try another place."
    }
    SmallButton("Save the yearbook as a web page", Modifier.fillMaxWidth()) { pageLauncher.launch("PocketCoach-yearbook-${team.abbr}-${yb.lastSeason}.html") }
    Gap(6.dp)
    SmallButton("Back up this retired career to a file", Modifier.fillMaxWidth()) { saveLauncher.launch("PocketCoach-retired-${team.abbr}-${yb.lastSeason}.json") }
    note?.let { Text(it, style = FoType.small.copy(color = Fo.Muted), modifier = Modifier.padding(top = 4.dp)) }
    Gap(14.dp)
    if (!confirmDelete) SmallButton("Delete this yearbook", Modifier.fillMaxWidth()) { confirmDelete = true }
    else PcCard(Modifier.fillMaxWidth(), highlight = true) {
        Text("Delete this retired career and its yearbook for good? This can't be undone.", style = FoType.bodyStrong)
        Gap(8.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton("Keep it", Modifier.weight(1f)) { confirmDelete = false }
            SmallButton("Delete", Modifier.weight(1f)) { vm.deleteRetired(id) }
        }
    }
}

@Composable
private fun SeasonsTab(yb: Yearbook) {
    SectionLabel("Coaching stops")
    PcCard(Modifier.fillMaxWidth()) {
        yb.stops.forEach { s ->
            val extra = listOfNotNull(
                if (s.nationalTitles > 0) plural(s.nationalTitles, "national title") else null,
                if (s.confTitles > 0) plural(s.confTitles, "conference title") else null,
            ).joinToString(", ")
            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TeamBadge(yb.info(s.teamId), size = 28.dp)
                HGap(8.dp)
                Column(Modifier.weight(1f)) {
                    Text("${yb.info(s.teamId).school} · ${s.role.label}", style = FoType.bodyStrong)
                    Text(s.years + (if (extra.isNotEmpty()) " · $extra" else ""), style = FoType.small)
                }
                Text(s.record, style = FoType.bodyStrong)
            }
        }
    }
    SectionLabel("Season by season")
    PcCard(Modifier.fillMaxWidth()) {
        yb.seasons.forEach { s ->
            Column(Modifier.padding(vertical = 4.dp)) {
                Row {
                    Text("${s.season} ${yb.info(s.teamId).abbr} (${s.role.label})" + if (s.farewell) " · farewell" else "", style = FoType.bodyStrong, modifier = Modifier.weight(1f))
                    Text(s.record, style = FoType.bodyStrong)
                }
                Text(listOfNotNull(if (s.rank in 1..25) "No. ${s.rank}" else null, s.finish, if (s.grade >= 0) "grade ${s.grade}" else null).joinToString(" · "), style = FoType.small)
                if (s.awards.isNotEmpty()) Text(s.awards.joinToString(", "), style = FoType.small.copy(color = Fo.Gold))
            }
        }
    }
}

@Composable
private fun HonorsTab(yb: Yearbook) {
    SectionLabel("Your accolades")
    PcCard(Modifier.fillMaxWidth()) {
        yb.accolades.forEach { a ->
            Column(Modifier.padding(vertical = 4.dp)) {
                Text(a.title, style = FoType.bodyStrong)
                if (a.detail.isNotEmpty()) Text(a.detail, style = FoType.small)
            }
        }
    }
    if (yb.trophies.isNotEmpty()) {
        SectionLabel("Trophy case")
        PcCard(Modifier.fillMaxWidth()) {
            yb.trophies.forEach { t ->
                Column(Modifier.padding(vertical = 4.dp)) {
                    Text("${t.title} · ${yb.info(t.teamId).abbr}", style = FoType.bodyStrong)
                    Text(t.detail, style = FoType.small)
                }
            }
        }
    }
    SectionLabel("Records set on your watch")
    PcCard(Modifier.fillMaxWidth()) {
        if (yb.records.isEmpty()) Text("No records fell while you coached.", style = FoType.small)
        yb.records.forEach { r ->
            Column(Modifier.padding(vertical = 4.dp)) {
                Text(r.title, style = FoType.bodyStrong)
                Text(r.detail, style = FoType.small)
            }
        }
    }
}

@Composable
private fun PlayersTab(yb: Yearbook) {
    SectionLabel("Players you coached")
    PcCard(Modifier.fillMaxWidth()) {
        if (yb.players.isEmpty()) Text("No honored players or NFL draft picks.", style = FoType.small)
        yb.players.forEach { p ->
            Column(Modifier.padding(vertical = 4.dp)) {
                Text("${p.name} · ${p.pos}, ${yb.info(p.teamId).abbr}" + if (p.hallOfFame) " · Hall of Fame" else "", style = FoType.bodyStrong)
                Text(p.years, style = FoType.small.copy(color = Fo.Muted))
                if (p.honors.isNotEmpty()) Text(p.honors, style = FoType.small)
                if (p.nfl.isNotEmpty()) Text("NFL: ${p.nfl}", style = FoType.small)
            }
        }
    }
}

@Composable
private fun RivalsTab(yb: Yearbook) {
    SectionLabel("Head to head (most played)")
    PcCard(Modifier.fillMaxWidth()) {
        if (yb.rivals.isEmpty()) Text("No games on record.", style = FoType.small)
        yb.rivals.forEach { r -> KeyValue("vs ${yb.info(r.teamId).school}", "${r.wins}-${r.losses}") }
    }
}
