package com.pocketcoach.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.SigningDay
import com.pocketcoach.engine.season.SigningEvent
import com.pocketcoach.engine.season.SigningKind
import com.pocketcoach.engine.season.SigningShow

/** The December early signing show, opened from the week screen or the news. */
@Composable
fun SigningShowScreen(vm: AppViewModel, national: Boolean, back: Screen) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    val show = SigningDay.show(c, national)
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(if (national) "National Signing Day" else "Early Signing Day", onBack = { vm.go(back) }, subtitle = show?.dateLabel)
        if (show == null) {
            Box(Modifier.weight(1f).padding(14.dp)) { Text("The show hasn't aired yet.", style = FoType.body) }
            return@Column
        }
        SigningShowBody(vm, c, show, doneLabel = "Back to the week") { vm.go(back) }
    }
}

/** Short tag for a moment of the show. */
private fun tag(e: SigningEvent) = when (e.kind) {
    SigningKind.SIGNED -> "SIGNED"
    SigningKind.HAT -> "LIVE ANNOUNCEMENT"
    SigningKind.FLIP -> "FLIP"
    SigningKind.WAIT -> "STILL UNDECIDED"
}

/**
 * The show itself: a class ranking ticker on top, the newest moment large, earlier moments below, and buttons to
 * reveal the day one moment at a time (like draft night) or skip ahead.
 */
@Composable
fun ColumnScope.SigningShowBody(vm: AppViewModel, c: Career, show: SigningShow, doneLabel: String, onDone: () -> Unit) {
    val key = "${show.season}-${show.national}"
    val events = show.events
    // Kept in the view model, so a look at a prospect mid-show doesn't send the reveal back to the start.
    val shown = vm.signingReveal[key] ?: (if (show.watched) events.size else 0)
    val done = shown >= events.size
    val revealed = events.take(shown)
    val latest = revealed.lastOrNull()
    LaunchedEffect(done) { if (done && !show.watched) vm.update { show.watched = true } }
    fun reveal(to: Int) {
        val now = vm.signingReveal[key] ?: 0
        val target = to.coerceAtMost(events.size)
        if (target <= now) return
        val batch = events.subList(now, target)
        when {
            batch.any { it.involvesYou && (it.school == c.userTeamId) } -> vm.haptics.touchdown()
            batch.any { it.kind == SigningKind.FLIP && it.from == c.userTeamId } -> vm.haptics.turnoverAgainst()
            else -> vm.haptics.tick()
        }
        vm.signingReveal[key] = target
    }

    RankingTicker(c, latest?.top ?: show.startTop, latest?.yourRank ?: show.startRank, show.startRank)
    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
        Gap(6.dp)
        if (latest == null) {
            PcCard(Modifier.fillMaxWidth()) {
                Text(if (show.national) "National Signing Day is on the air" else "The early signing period opens today", style = FoType.title)
                Text(
                    if (show.national) "Everyone still uncommitted picks a school today. Watch for hat ceremonies and late flips."
                    else "Commits sign this morning, the top uncommitted recruits announce live, and a few commitments flip. Recruits without a clear favorite wait until February.",
                    style = FoType.small,
                )
                Gap(4.dp)
                Text("${events.size} moments to watch · ${events.count { it.involvesYou }} involve ${c.userTeam.school}", style = FoType.small.copy(color = Fo.Gold))
            }
        } else {
            MomentHero(c, latest)
        }
        Gap(6.dp)
        if (!done) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallButton("Next", Modifier.weight(1f)) { reveal(shown + 1) }
                SmallButton("Next of yours", Modifier.weight(1f)) {
                    val next = events.drop(shown).indexOfFirst { it.involvesYou }
                    reveal(if (next < 0) events.size else shown + next + 1)
                }
            }
            Gap(6.dp)
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (done) {
                item {
                    PcCard(Modifier.fillMaxWidth(), highlight = true) {
                        Text("That's a wrap", style = FoType.bodyStrong)
                        Text(SigningDay.summary(c, show), style = FoType.small)
                        val top = events.lastOrNull()?.top ?: show.startTop
                        Gap(4.dp)
                        Text("Top classes: " + top.mapIndexed { i, id -> "${i + 1}. ${c.info(id).school}" }.joinToString("  "), style = FoType.small.copy(color = Fo.Text2))
                    }
                }
            }
            items(revealed.reversed().let { if (latest != null && !done) it.drop(1) else it }, key = { it.prospectId }) { e -> MomentRow(c, e) }
        }
    }
    Box(Modifier.padding(14.dp)) {
        BigButton(if (done) doneLabel else "Skip to the end", Modifier.fillMaxWidth(), gold = done) {
            // Revealing the last moments turns this into the done button under the same finger: a quick second tap is dropped.
            if (done) onDone() else { reveal(events.size); vm.markAction() }
        }
    }
}

/** The class rankings crawl across the top, like a TV ticker. */
@Composable
private fun RankingTicker(c: Career, top: List<String>, yourRank: Int, startRank: Int) {
    val move = startRank - yourRank
    val arrow = when { move > 0 -> " ▲$move"; move < 0 -> " ▼${-move}"; else -> "" }
    val text = "CLASS RANKINGS   " + top.mapIndexed { i, id -> "${i + 1}. ${c.info(id).abbr}" }.joinToString("   ") +
        "   ·   ${c.userTeam.abbr}: No. $yourRank$arrow   ·   "
    Row(Modifier.fillMaxWidth().background(Fo.Bar).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.padding(start = 10.dp).background(Fo.Gold, PanelShape).padding(horizontal = 6.dp, vertical = 2.dp)) {
            Text("No. $yourRank", style = FoType.label.copy(color = Fo.NavyDark, fontSize = 12.sp, fontWeight = FontWeight.Bold))
        }
        HGap(8.dp)
        Text(
            text, maxLines = 1,
            style = FoType.data.copy(color = androidx.compose.ui.graphics.Color.White, fontSize = 12.sp),
            modifier = Modifier.weight(1f).basicMarquee(iterations = Int.MAX_VALUE),
        )
    }
}

/** The newest moment, big and in the school's colors, with the hats on the table. */
@Composable
private fun MomentHero(c: Career, e: SigningEvent) {
    val school = e.school?.let { c.info(it) }
    val color = teamColor(school?.primaryColor ?: "#2A2F36")
    val on = onColor(color)
    Column(Modifier.fillMaxWidth().background(color, PanelShape).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tag(e), style = FoType.label.copy(color = on, fontSize = 12.sp, fontWeight = FontWeight.Bold), modifier = Modifier.weight(1f))
            Text(SigningDay.clock(e.minute), style = FoType.small.copy(color = on))
        }
        Gap(4.dp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (school != null) { TeamBadge(school, 40.dp); HGap(8.dp) }
            Column(Modifier.weight(1f)) {
                Text("${e.position.label} ${e.name}", style = FoType.title.copy(color = on))
                Text("${"★".repeat(e.stars)} · No. ${e.rank} nationally · ${e.homeState}", style = FoType.small.copy(color = on))
            }
        }
        if (e.hats.isNotEmpty()) {
            Gap(6.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                e.hats.forEach { id ->
                    val picked = id == e.school
                    Box(
                        Modifier.weight(1f).background(if (picked) on.copy(alpha = 0.22f) else androidx.compose.ui.graphics.Color.Transparent, PanelShape)
                            .border(BorderStroke(if (picked) 2.dp else 1.dp, on.copy(alpha = if (picked) 1f else 0.4f)), PanelShape).padding(6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            TeamBadge(c.info(id), 28.dp)
                            Text(c.info(id).abbr, style = FoType.small.copy(color = on, fontSize = 11.sp), maxLines = 1)
                        }
                    }
                }
            }
        }
        Gap(6.dp)
        Text(SigningDay.headline(c, e), style = FoType.bodyStrong.copy(color = on))
        Text(SigningDay.take(c, e), style = FoType.small.copy(color = on.copy(alpha = 0.85f)))
    }
}

@Composable
private fun MomentRow(c: Career, e: SigningEvent) {
    PcCard(Modifier.fillMaxWidth(), highlight = e.involvesYou) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(SigningDay.clock(e.minute).removeSuffix(" ET"), style = FoType.data.copy(fontSize = 11.sp, color = Fo.Muted), modifier = Modifier.width(62.dp))
            val sch = e.school?.let { c.info(it) }
            if (sch != null) TeamBadge(sch, 24.dp) else HGap(24.dp)
            HGap(8.dp)
            Column(Modifier.weight(1f)) {
                Text("${e.stars}★ ${e.position.label} ${e.name}", style = FoType.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val line = when (e.kind) {
                    SigningKind.FLIP -> "Flipped from ${c.info(e.from!!).school} to ${sch!!.school}"
                    SigningKind.WAIT -> "Waiting until February"
                    SigningKind.HAT -> "Announced live: ${sch!!.school}" + if (e.surprise) " (surprise)" else ""
                    SigningKind.SIGNED -> "Signed with ${sch!!.school}"
                }
                Text(line, style = FoType.small.copy(color = if (e.kind == SigningKind.FLIP) (if (e.from == c.userTeamId) Fo.Bad else Fo.Gold) else Fo.Text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
