package com.pocketcoach.engine.sim

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Player
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.random.Random

/**
 * A school's stadium and radio traditions (datapack/traditions.json, hand-kept). Every field is optional:
 * a school that isn't listed, or a missing field, gets the generic call.
 */
@Serializable
data class SchoolTradition(
    /** What the PA says on a home first down, and what the crowd yells back ("FIRST DOWN..." / "PENN STATE!"). */
    val firstDownCall: String = "",
    val firstDownCrowd: String = "",
    val touchdownCall: String = "",
    /** What the stadium does after a home score (band, cannon, push-ups). */
    val afterScore: String = "",
    /** Only after the home team's first score of the game (Nebraska's balloons). */
    val firstScore: String = "",
    /** Crowd chants, used now and then after good home plays. */
    val chants: List<String> = emptyList(),
    /** PA on a third down while the home defense is on the field. */
    val thirdDown: String = "",
    /** Between quarters, keyed by the quarter that just ended ("1", "3"). */
    val endOfQuarter: Map<String, String> = emptyMap(),
    /** After a home win. */
    val win: String = "",
    /** The radio network's touchdown call for this school. */
    val radioTouchdown: String = "",
    /** The radio call on a long run; {name} is the runner. */
    val radioBigPlay: String = "",
)

@Serializable
data class PackTraditions(val note: String = "", val teams: Map<String, SchoolTradition> = emptyMap())

/** What the stadium PA and the radio booth say about one snap (null = nothing to say). */
data class BoothCall(val pa: String?, val radio: String?)

/**
 * The stadium PA announcer and the radio play-by-play. Both are read from the play-by-play records a snap
 * added, so they never change the game. The PA works for the home team: excited for its plays, flat for the
 * visitors, and it leads the school's real chants and traditions (a neutral site gets a plain PA). The radio
 * call is the user's own school's network, so it is a homer for the user's team.
 */
object Broadcast {
    private val json = Json { ignoreUnknownKeys = true }
    private val pack: PackTraditions by lazy {
        DataPackLoader.text("traditions.json")?.let { json.decodeFromString(PackTraditions.serializer(), it) } ?: PackTraditions()
    }

    fun tradition(teamId: String): SchoolTradition = pack.teams[teamId] ?: SchoolTradition()
    val schoolsWithTraditions: Set<String> get() = pack.teams.keys

    /** The calls for every record from [fromIndex] on (the ones the last snap added). */
    fun callFor(sim: GameSim, fromIndex: Int): BoothCall {
        val recs = sim.plays.drop(fromIndex.coerceAtLeast(0))
        if (recs.isEmpty()) return BoothCall(null, null)
        val pa = recs.mapIndexedNotNull { i, r -> paLine(sim, r, i == recs.lastIndex) }.joinToString(" ").ifBlank { null }
        val radio = recs.mapIndexedNotNull { i, r -> radioLine(sim, r, i == recs.lastIndex) }.joinToString(" ").ifBlank { null }
        return BoothCall(pa, radio)
    }

    // ---------- shared helpers ----------

    private fun rng(sim: GameSim, r: PlayRecord, salt: Int) = Random(sim.setup.seed * 131 + r.index * 977L + salt)
    private fun <T> List<T>.pick(rnd: Random): T = this[rnd.nextInt(size)]

    private fun player(sim: GameSim, id: Int?): Player? = id?.let { sim.playerOf(it) }
    private fun full(p: Player) = "${p.firstName} ${p.lastName}"
    private fun numbered(p: Player) = if (p.jersey > 0) "number ${p.jersey}, ${full(p)}" else full(p)

    private fun school(sim: GameSim, side: TeamSide) = sim.team(side).info.school

    /** Which side of the ball scored on this record (null = nobody). */
    private fun scorer(r: PlayRecord): TeamSide? {
        val e = r.events
        return when {
            GameEvent.SAFETY in e -> r.offense.other()
            GameEvent.TOUCHDOWN in e -> if (r.type == PlayType.INTERCEPTION || r.type == PlayType.FUMBLE_LOST) r.offense.other()
                else if (r.kind == PlayKind.KICKOFF) r.offense.other()
                else r.offense
            GameEvent.FIELD_GOAL in e || GameEvent.PAT_GOOD in e || GameEvent.TWO_POINT_GOOD in e -> r.offense
            else -> null
        }
    }

    private fun spotText(sim: GameSim, offense: TeamSide, spot: Int): String {
        val off = sim.team(offense).info.abbr
        val def = sim.team(offense.other()).info.abbr
        return when {
            spot >= 100 -> "the end zone"
            spot <= 0 -> "the end zone"
            spot == 50 -> "midfield"
            spot < 50 -> "the $off $spot"
            else -> "the $def ${100 - spot}"
        }
    }

    private fun yardsWord(y: Int) = if (abs(y) == 1) "1 yard" else "${abs(y)} yards"

    private fun scoreLine(sim: GameSim): String {
        val h = sim.setup.home.info; val a = sim.setup.away.info
        val hs = sim.homeScore; val ascore = sim.awayScore
        return if (hs >= ascore) "${h.school} $hs, ${a.school} $ascore" else "${a.school} $ascore, ${h.school} $hs"
    }

    private fun clockLine(sim: GameSim): String {
        if (sim.overtime > 0) return "in overtime"
        val m = sim.clock / 60; val s = sim.clock % 60
        val q = when (sim.quarter) { 1 -> "first"; 2 -> "second"; 3 -> "third"; else -> "fourth" }
        if (sim.clock == 0) return "at the end of the $q"
        return "$m:${s.toString().padStart(2, '0')} to go in the $q"
    }

    private fun downWord(d: Int) = when (d) { 1 -> "First"; 2 -> "Second"; 3 -> "Third"; else -> "Fourth" }

    private fun nextDown(sim: GameSim): String? {
        if (!sim.atScrimmage || sim.isOver) return null
        val dist = if (sim.goalToGo) "goal" else sim.distance.toString()
        return "${downWord(sim.down)} down and $dist."
    }

    // ---------- the stadium PA ----------

    private fun paLine(sim: GameSim, r: PlayRecord, last: Boolean): String? {
        val neutral = sim.setup.neutralSite
        val home = TeamSide.HOME
        val trad = if (neutral) SchoolTradition() else tradition(sim.setup.home.info.id)
        val rnd = rng(sim, r, 1)
        val homeBall = r.offense == home
        val parts = mutableListOf<String>()
        val scoredBy = scorer(r)
        val homeScored = scoredBy == home && !neutral
        val homeSchool = school(sim, home)
        when (r.kind) {
            PlayKind.SCRIMMAGE -> {
                val carrier = player(sim, r.carrierId)
                val passer = player(sim, r.passerId)
                val defender = player(sim, r.defenderId)
                when (r.type) {
                    PlayType.RUN -> parts += carrier?.let { "Carry by ${numbered(it)}. ${gainText(r.yards)}." } ?: r.text
                    PlayType.SCRAMBLE -> parts += carrier?.let { "Quarterback keeps: ${numbered(it)}. ${gainText(r.yards)}." } ?: r.text
                    PlayType.PASS_COMPLETE -> if (carrier != null) {
                        parts += (if (passer != null) "Pass complete, ${passer.lastName} to ${numbered(carrier)}." else "Pass complete to ${numbered(carrier)}.") + " ${gainText(r.yards)}."
                    } else parts += r.text
                    PlayType.INCOMPLETE -> parts += if (passer == null && carrier == null && r.text.contains("spike")) r.text else if (passer != null) "${full(passer)}'s pass is incomplete." else "Pass incomplete."
                    PlayType.SACK -> {
                        val qb = passer ?: carrier
                        val big = !homeBall && !neutral
                        parts += buildString {
                            if (big) append("SACK! ")
                            append(if (qb != null) "${qb.lastName} brought down" else "Quarterback sacked")
                            if (defender != null) append(" by ${numbered(defender)}")
                            append(", loss of ${yardsWord(r.yards)}.")
                        }
                    }
                    PlayType.INTERCEPTION -> parts += if (!homeBall && !neutral) "INTERCEPTED by ${defender?.let { numbered(it) } ?: "the defense"}! ${homeSchool.uppercase()} BALL!"
                        else "Pass intercepted${defender?.let { " by ${numbered(it)}" } ?: ""}."
                    PlayType.FUMBLE_LOST -> parts += if (!homeBall && !neutral) "FUMBLE... and ${homeSchool.uppercase()} HAS IT!" else "Fumble, recovered by ${school(sim, r.offense.other())}."
                    else -> parts += r.text
                }
                if (r.text.contains("SAFETY")) parts += if (scoredBy == home && !neutral) "SAFETY! Two points, $homeSchool!" else "Safety."
                if (GameEvent.TOUCHDOWN in r.events) parts += touchdownPa(sim, r, scoredBy, trad, rnd)
                else if (GameEvent.FIRST_DOWN in r.events && r.type != PlayType.INTERCEPTION && r.type != PlayType.FUMBLE_LOST) {
                    parts += if (homeBall && !neutral) firstDownPa(sim, trad) else "First down, ${school(sim, r.offense)}."
                } else if (GameEvent.TURNOVER in r.events && r.text.contains("downs")) {
                    parts += if (!homeBall && !neutral) "TURNOVER ON DOWNS! ${homeSchool.uppercase()} BALL!" else "Turnover on downs."
                } else if (last) nextDown(sim)?.let { parts += it }
                // A home defense on third down: the PA gets the crowd going.
                if (last && !neutral && sim.atScrimmage && sim.down == 3 && sim.possession != home && GameEvent.TOUCHDOWN !in r.events) {
                    if (rnd.nextDouble() < 0.6) parts += trad.thirdDown.ifBlank { listOf("Third down! Make some noise!", "Third down. Let's hear it, $homeSchool fans!", "THIRD DOWN!").pick(rnd) }
                } else if (!neutral && trad.chants.isNotEmpty() && scoredBy == null && rnd.nextDouble() < 0.12 &&
                    ((homeBall && r.yards >= 12) || (!homeBall && (r.type == PlayType.SACK || r.yards <= 0)))) {
                    parts += trad.chants.pick(rnd)
                }
            }
            PlayKind.PENALTY -> parts += "Flag on the play. ${r.text}"
            PlayKind.KICKOFF -> {
                parts += r.text
                if (GameEvent.TOUCHDOWN in r.events) parts += touchdownPa(sim, r, scoredBy, trad, rnd)
            }
            PlayKind.PUNT -> parts += r.text
            PlayKind.FIELD_GOAL -> {
                val good = GameEvent.FIELD_GOAL in r.events
                val dist = Regex("(\\d+)-yard").find(r.text)?.groupValues?.get(1)
                parts += when {
                    good && homeScored -> "The ${dist?.let { "$it-yard " } ?: ""}kick is... GOOD! Three points, $homeSchool!"
                    good -> "The ${dist?.let { "$it-yard " } ?: ""}field goal is good."
                    homeBall || neutral -> "The kick is no good."
                    else -> "The kick is... NO GOOD!"
                }
                if (homeScored && trad.afterScore.isNotBlank() && rnd.nextDouble() < 0.5) parts += trad.afterScore
                if (good && last) parts += "The score: ${scoreLine(sim)}."
            }
            PlayKind.PAT -> {
                when {
                    GameEvent.PAT_GOOD in r.events -> parts += "The extra point is good."
                    GameEvent.TWO_POINT_GOOD in r.events -> parts += if (homeScored) "The two-point try is GOOD!" else "The two-point try is good."
                    GameEvent.PAT_MISSED in r.events -> parts += "The extra point is no good."
                    GameEvent.PENALTY in r.events -> parts += "Flag on the try. ${r.text}"
                    else -> parts += "The two-point try fails."
                }
                if (last && (scoredBy != null || GameEvent.PAT_MISSED in r.events)) parts += "The score: ${scoreLine(sim)}."
            }
            PlayKind.TIMEOUT -> if (r.text.startsWith("Timeout")) {
                val side = if (r.text.contains(sim.setup.home.info.abbr)) home else TeamSide.AWAY
                parts += "Timeout, ${school(sim, side)}."
            } else return null
            PlayKind.PERIOD -> {
                val e = r.events
                when {
                    GameEvent.GAME_OVER in e -> {
                        parts += "That's the game. Final score: ${scoreLine(sim)}."
                        if (!neutral && sim.homeScore > sim.awayScore) parts += trad.win.ifBlank { "$homeSchool wins! Thanks for coming out, and drive home safely." }
                        else parts += "Thank you for coming, and please drive home safely."
                    }
                    GameEvent.HALFTIME in e -> parts += "That's the end of the first half. The score: ${scoreLine(sim)}. Please welcome to the field the ${homeSchool} marching band!"
                    GameEvent.END_QUARTER in e -> {
                        val q = r.quarterNumber.coerceIn(1, 4)
                        parts += "That's the end of the ${listOf("first", "second", "third", "fourth")[q - 1]} quarter. The score: ${scoreLine(sim)}."
                        trad.endOfQuarter[q.toString()]?.let { parts += it }
                    }
                    else -> return null
                }
            }
        }
        return parts.filter { it.isNotBlank() }.joinToString(" ").replace(Regex(" {2,}"), " ").trim().ifBlank { null }
    }

    private fun gainText(y: Int) = when {
        y > 0 -> "Gain of ${yardsWord(y)}"
        y < 0 -> "Loss of ${yardsWord(y)}"
        else -> "No gain"
    }

    private fun firstDownPa(sim: GameSim, t: SchoolTradition): String {
        val call = t.firstDownCall.ifBlank { "That's another ${sim.setup.home.info.school}..." }
        val crowd = t.firstDownCrowd.ifBlank { "FIRST DOWN!" }
        return "$call (Crowd: \"$crowd\")"
    }

    private fun touchdownPa(sim: GameSim, r: PlayRecord, scoredBy: TeamSide?, t: SchoolTradition, rnd: Random): String {
        val side = scoredBy ?: r.offense
        val neutral = sim.setup.neutralSite
        if (side != TeamSide.HOME || neutral) return "Touchdown, ${school(sim, side)}."
        val parts = mutableListOf(t.touchdownCall.ifBlank { "TOUCHDOWN, ${school(sim, TeamSide.HOME).uppercase()}!" })
        // The home team's first points of the game (the score already includes these 6).
        val first = sim.plays.none { it.index < r.index && scorer(it) == TeamSide.HOME }
        if (first && t.firstScore.isNotBlank()) parts += t.firstScore
        else if (t.afterScore.isNotBlank() && (t.chants.isEmpty() || rnd.nextBoolean())) parts += t.afterScore
        else if (t.chants.isNotEmpty()) parts += t.chants.pick(rnd)
        return parts.joinToString(" ")
    }

    // ---------- the radio call ----------

    private fun radioLine(sim: GameSim, r: PlayRecord, last: Boolean): String? {
        val us = sim.userSide
        val ourSchool = school(sim, us)
        val trad = tradition(sim.team(us).info.id)
        val rnd = rng(sim, r, 2)
        val ourBall = r.offense == us
        val scoredBy = scorer(r)
        val parts = mutableListOf<String>()
        val endSpot = r.ballOn + r.yards
        when (r.kind) {
            PlayKind.SCRIMMAGE -> {
                val carrier = player(sim, r.carrierId)
                val passer = player(sim, r.passerId)
                val defender = player(sim, r.defenderId)
                val cName = carrier?.lastName ?: "the runner"
                val qbName = passer?.lastName ?: "the quarterback"
                val td = GameEvent.TOUCHDOWN in r.events
                // A kneel or a spike: no ball carrier, just read the play.
                val clockPlay = carrier == null && passer == null && (r.type == PlayType.RUN || r.type == PlayType.INCOMPLETE)
                if (clockPlay) parts += r.text
                else when (r.type) {
                    PlayType.RUN -> {
                        run {
                            parts += if (carrier?.position == com.pocketcoach.engine.model.Position.QB) listOf("$cName keeps it himself...", "Quarterback keeper, $cName...").pick(rnd)
                                else listOf("Handoff to $cName...", "$cName takes the handoff...", "Give to $cName...").pick(rnd)
                            parts += when {
                                td -> if (!ourBall) "and he gets in." else if (r.yards >= 20) "he's to the 30... the 20... the 10..." else "he's got a lane..."
                                r.yards >= 20 -> bigRun(sim, r, carrier, trad, ourBall, rnd)
                                r.yards >= 8 -> "finds a crease and picks up ${r.yards} to ${spotText(sim, r.offense, endSpot)}."
                                r.yards > 0 -> listOf("picks up ${yardsWord(r.yards)}.", "pushes ahead for ${r.yards}.", "falls forward for ${yardsWord(r.yards)}.").pick(rnd)
                                r.yards == 0 -> "met at the line. No gain."
                                else -> "and he's dropped in the backfield, a loss of ${-r.yards}."
                            }
                        }
                    }
                    PlayType.SCRAMBLE -> parts += "$qbName drops back... nobody open... he takes off! " +
                        if (td) "" else "Picks up ${yardsWord(r.yards)}."
                    PlayType.PASS_COMPLETE -> {
                        parts += listOf("$qbName in the gun... drops back...", "$qbName takes the snap, looks...", "$qbName play-fakes, sets...", "$qbName drops, steps up...").pick(rnd)
                        parts += when {
                            td -> "fires... CAUGHT by ${carrier?.lastName ?: "the receiver"}!"
                            r.yards >= 25 -> "lets it fly... CAUGHT by $cName at ${spotText(sim, r.offense, endSpot)}! A gain of ${r.yards}!"
                            r.yards >= 10 -> "fires... caught by $cName at ${spotText(sim, r.offense, endSpot)}, ${r.yards} yards."
                            r.yards > 0 -> "dumps it off to $cName, ${yardsWord(r.yards)}."
                            else -> "throws to $cName, and he's swarmed. ${gainText(r.yards)}."
                        }
                    }
                    PlayType.INCOMPLETE -> parts += "$qbName drops back... throws... " + listOf("incomplete.", "and it's on the ground.", "broken up!", "off the fingertips, incomplete.").pick(rnd)
                    PlayType.SACK -> {
                        val by = defender?.lastName
                        parts += "$qbName drops back... pressure... " + if (ourBall) "and he's sacked${by?.let { " by $it" } ?: ""}. Loss of ${-r.yards}."
                            else "SACKED! ${by?.let { "$it gets him! " } ?: ""}A loss of ${-r.yards}!"
                    }
                    PlayType.INTERCEPTION -> {
                        val by = defender?.lastName ?: "the defense"
                        parts += "$qbName throws... " + if (ourBall) "and it's picked off. $by has it. That's a killer."
                            else "PICKED OFF! $by has it! $ourSchool ball!"
                    }
                    PlayType.FUMBLE_LOST -> parts += if (ourBall) "The ball is out... and they've got it. A costly fumble." else "The ball is out! FUMBLE! And $ourSchool recovers!"
                    else -> parts += r.text
                }
                if (td) parts += touchdownRadio(sim, r, scoredBy, trad, carrier)
                else if (r.text.contains("SAFETY")) parts += if (scoredBy == us) "SAFETY! Two points for $ourSchool!" else "Safety. Two points the other way."
                else if (GameEvent.FIRST_DOWN in r.events && GameEvent.TURNOVER !in r.events && r.yards < 20) parts += if (ourBall) "First down!" else "That's a first down for them."
                else if (GameEvent.TURNOVER in r.events && r.text.contains("downs")) parts += if (ourBall) "Turnover on downs. They hold." else "STOPPED! Turnover on downs! $ourSchool takes over!"
            }
            PlayKind.PENALTY -> parts += "There's a flag down. ${r.text}"
            PlayKind.KICKOFF -> if (GameEvent.TOUCHDOWN in r.events) {
                parts += "Kickoff... he's got a seam... he's GONE!"
                parts += touchdownRadio(sim, r, scoredBy, trad, null)
            } else parts += r.text
            PlayKind.PUNT -> parts += r.text
            PlayKind.FIELD_GOAL -> {
                val good = GameEvent.FIELD_GOAL in r.events
                val mine = r.offense == us
                parts += "The snap, the hold, the kick... " + when {
                    good && mine -> "it's GOOD! Three points!"
                    good -> "it's good."
                    mine -> "no good. Ohhh."
                    else -> "NO GOOD! It's NO GOOD!"
                }
                if (good && last) parts += scoreClock(sim)
            }
            PlayKind.PAT -> when {
                GameEvent.TWO_POINT_GOOD in r.events -> parts += if (scoredBy == us) "They're going for two... and they GET IT!" else "They convert the two-point try."
                GameEvent.PAT_GOOD in r.events -> { parts += "The extra point is good."; if (last) parts += scoreClock(sim) }
                GameEvent.PAT_MISSED in r.events -> parts += if (r.offense == us) "And the extra point is missed." else "The extra point... NO GOOD!"
                GameEvent.PENALTY in r.events -> return null
                else -> parts += if (r.offense == us) "The two-point try is no good." else "And the two-point try is STOPPED!"
            }
            PlayKind.TIMEOUT -> return null
            PlayKind.PERIOD -> {
                val e = r.events
                val ourScore = sim.score(us); val theirs = sim.score(us.other())
                when {
                    GameEvent.GAME_OVER in e -> parts += if (ourScore > theirs) "And that's it! $ourSchool WINS! Final score, ${scoreLine(sim)}!" else "And that'll do it. Final score, ${scoreLine(sim)}. Tough one tonight."
                    GameEvent.HALFTIME in e -> parts += "That'll end the first half. ${scoreLine(sim)} at the break. Stay with us, it's halftime on the $ourSchool Radio Network."
                    GameEvent.END_QUARTER in e -> parts += "End of the ${listOf("first", "second", "third", "fourth")[r.quarterNumber.coerceIn(1, 4) - 1]} quarter: ${scoreLine(sim)}."
                    else -> return null
                }
            }
        }
        // Every so often, give the score and the clock like a real radio call.
        if (last && r.kind == PlayKind.SCRIMMAGE && scoredBy == null && r.index % 6 == 0 && !sim.isOver) parts += scoreClock(sim)
        return parts.filter { it.isNotBlank() }.joinToString(" ").replace(Regex(" {2,}"), " ").trim().ifBlank { null }
    }

    private fun scoreClock(sim: GameSim): String {
        val h = sim.homeScore; val a = sim.awayScore
        val lead = when {
            h == a -> "We're tied at $h"
            else -> { val lead = if (h > a) sim.setup.home.info.school else sim.setup.away.info.school; "$lead leads ${maxOf(h, a)} to ${minOf(h, a)}" }
        }
        return "$lead, ${clockLine(sim)}."
    }

    private fun bigRun(sim: GameSim, r: PlayRecord, carrier: Player?, t: SchoolTradition, ourBall: Boolean, rnd: Random): String {
        val name = carrier?.lastName ?: "he"
        val end = spotText(sim, r.offense, r.ballOn + r.yards)
        if (!ourBall) return "and he breaks into the clear. He's caught at $end, a gain of ${r.yards}."
        val run = if (t.radioBigPlay.isNotBlank() && carrier != null) t.radioBigPlay.replace("{name}", carrier.lastName) + " " else ""
        return "${run}he breaks a tackle! He's at the ${listOf("40... the 45...", "35... the 30...", "sideline... still going...").pick(rnd)} finally dragged down at $end! ${r.yards} yards for $name!"
    }

    private fun touchdownRadio(sim: GameSim, r: PlayRecord, scoredBy: TeamSide?, t: SchoolTradition, carrier: Player?): String {
        val us = sim.userSide
        val side = scoredBy ?: r.offense
        val yards = if (r.kind == PlayKind.SCRIMMAGE && r.type != PlayType.INTERCEPTION && r.type != PlayType.FUMBLE_LOST) 100 - r.ballOn else 0
        if (side != us) return "And they're in. Touchdown, ${school(sim, side)}."
        val call = t.radioTouchdown.ifBlank { "TOUCHDOWN, ${school(sim, us).uppercase()}!" }
        val who = when {
            carrier != null && yards > 0 -> " ${carrier.firstName} ${carrier.lastName}, $yards yards!"
            else -> ""
        }
        val run = if (t.radioBigPlay.isNotBlank() && carrier != null && yards >= 30 && r.type == PlayType.RUN) t.radioBigPlay.replace("{name}", carrier.lastName) + " " else ""
        return "$run$call$who"
    }
}
