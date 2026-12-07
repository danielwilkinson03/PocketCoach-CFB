package com.pocketcoach.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pocketcoach.app.AppViewModel
import com.pocketcoach.app.Screen
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CoachingTree
import com.pocketcoach.engine.season.TreeCoach

/** One line for the Career tab and staff screen. */
fun coachingTreeLine(c: Career): String {
    val s = CoachingTree.summary(c)
    return when {
        s.coaches == 0 -> "No one yet. Assistants who coach a season for you join when they leave."
        else -> "${s.coaches} coach${if (s.coaches == 1) "" else "es"}, ${s.activeHeadCoaches} head coach${if (s.activeHeadCoaches == 1) "" else "es"} right now"
    }
}

/** Your coaching tree: mentors above you, then everyone who coached under you and their own branches. */
@Composable
fun CoachingTreeScreen(vm: AppViewModel, back: Screen) {
    val c = vm.career ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    CoachingTreeContent(c) { vm.go(back) }
}

@Composable
fun CoachingTreeContent(c: Career, onBack: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(-1) }
    val s = CoachingTree.summary(c)
    val all = c.tree.coaches
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Coaching tree", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp)) {
            PcCard(Modifier.fillMaxWidth()) {
                KeyValue("Coaches in your tree", "${s.coaches}")
                KeyValue("Became head coaches", "${s.headCoaches} (${s.activeHeadCoaches} now)")
                KeyValue("Their head coaching record", "${s.hcWins}-${s.hcLosses}")
                KeyValue("Conference titles", "${s.confTitles}")
                KeyValue("National titles", "${s.natTitles}")
                Text(
                    "Assistants who coach at least part of a season on your staff join your tree when they leave: hired away, fired, or left behind when you change jobs. " +
                        "Their careers keep going, and their own assistants branch off. As head coach, anyone in your tree who isn't a head coach can be hired back after the season, a little cheaper than the market.",
                    style = FoType.small.copy(color = Fo.Muted),
                )
            }
            val mentors = all.filter { it.mentor }
            if (mentors.isNotEmpty()) {
                SectionLabel("Coaches you worked under")
                mentors.forEach { t -> TreeRow(c, t, 0, open == t.id) { open = if (open == t.id) -1 else t.id } }
            }
            SectionLabel("Your tree")
            val roots = all.filter { !it.mentor && it.parentId == 0 }
            if (roots.isEmpty()) Text("No one yet. Coordinators join your tree when they leave your staff after coaching for you.", style = FoType.small.copy(color = Fo.Muted))
            treeRows(c, roots).forEach { (t, depth) -> TreeRow(c, t, depth, open == t.id) { open = if (open == t.id) -1 else t.id } }
        }
    }
}

/** The tree flattened for drawing: each coach with how deep he sits, his own branches right under him. */
private fun treeRows(c: Career, roots: List<TreeCoach>): List<Pair<TreeCoach, Int>> {
    val out = mutableListOf<Pair<TreeCoach, Int>>()
    fun branch(t: TreeCoach, depth: Int) {
        out += t to depth
        CoachingTree.children(c, t.id).sortedBy { it.id }.forEach { branch(it, depth + 1) }
    }
    roots.sortedWith(compareByDescending<TreeCoach> { it.active }.thenBy { it.id }).forEach { branch(it, 0) }
    return out
}

@Composable
private fun TreeRow(c: Career, t: TreeCoach, depth: Int, expanded: Boolean, onTap: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(vertical = 3.dp)) {
        repeat(depth.coerceAtMost(4)) {
            Box(Modifier.width(14.dp).fillMaxHeight()) {
                Box(Modifier.padding(start = 5.dp).width(2.dp).fillMaxHeight().background(Fo.Line))
            }
        }
        PcCard(Modifier.weight(1f), highlight = t.active && t.role == Role.HC && t.current != null, onClick = onTap) {
            Text(t.name, style = FoType.bodyStrong.copy(color = if (t.retired) Fo.Muted else Fo.Text))
            Text(CoachingTree.jobLine(c, t), style = FoType.small.copy(color = if (t.active && t.role == Role.HC) Fo.Gold else Fo.Text2))
            Text(t.servedUnder, style = FoType.small.copy(color = Fo.Muted))
            if (t.hcWins + t.hcLosses > 0) {
                val extras = listOfNotNull(
                    "${t.confTitles} conf. title${if (t.confTitles == 1) "" else "s"}".takeIf { t.confTitles > 0 },
                    "${t.playoffTrips} playoff${if (t.playoffTrips == 1) "" else "s"}".takeIf { t.playoffTrips > 0 },
                    "${t.natTitles} national title${if (t.natTitles == 1) "" else "s"}".takeIf { t.natTitles > 0 },
                )
                Text("Head coach record ${t.hcWins}-${t.hcLosses}${if (extras.isEmpty()) "" else " · " + extras.joinToString(" · ")}", style = FoType.small)
            }
            val kids = CoachingTree.children(c, t.id).size
            if (kids > 0) Text("$kids head coach${if (kids == 1) "" else "es"} from his staff", style = FoType.small.copy(color = Fo.Accent))
            if (expanded) {
                Text("${t.scheme.label} · age ${t.age} · play calling ${t.calling} · recruiting ${t.recruiting} · development ${t.development}", style = FoType.small.copy(color = Fo.Text2))
                t.stops.forEach { st ->
                    val years = CoachingTree.seasonsLabel(st.from, if (st.to == 0) c.season else st.to) + if (st.to == 0) " (now)" else ""
                    val rec = if (st.wins + st.losses > 0) "  ${st.wins}-${st.losses}" else ""
                    KeyValue("$years ${c.info(st.teamId).abbr}", "${st.role.label}$rec")
                }
            } else {
                Text("Tap for his full resume.", style = FoType.small.copy(color = Fo.Faint))
            }
        }
    }
}
