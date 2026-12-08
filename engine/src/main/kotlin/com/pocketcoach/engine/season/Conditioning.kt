package com.pocketcoach.engine.season

import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.InjuryType
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.PositionGroup
import com.pocketcoach.engine.model.Ratings
import com.pocketcoach.engine.model.Role
import kotlinx.serialization.Serializable
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.random.Random

/** What a position group's summer strength and conditioning program works on. */
@Serializable
enum class SummerFocus(val label: String, val blurb: String) {
    BALANCED("Balanced", "A bit of everything: small strength and stamina gains, nothing lost."),
    SPEED("Speed and agility", "Sprint and change-of-direction work. Faster and quicker, but a little lighter and less strong."),
    STRENGTH("Strength and size", "Heavy lifting and eating. Stronger at the point of attack and heavier, but a step slower."),
    ENDURANCE("Endurance", "Conditioning runs. Players tire much less late in games and drop a few pounds, but lose a little strength."),
    RECOVERY("Recovery and mobility", "Stretching, mobility and treatment. Tougher to injure all season, no summer injuries, but no speed or strength gains."),
}

/** How hard the summer program pushes. */
@Serializable
enum class SummerLoad(val label: String, val blurb: String, val mult: Double) {
    STANDARD("Standard", "The normal summer program. No added injury risk.", 1.0),
    PUSH("Push it", "About 50% bigger changes, but a real chance of a summer injury that carries into the season.", 1.5),
}

@Serializable
data class SummerChoice(val focus: SummerFocus = SummerFocus.BALANCED, val load: SummerLoad = SummerLoad.STANDARD)

/** Your summer plan per position group, and the results of the last summer (save version 15+). */
@Serializable
class SummerState(
    val plan: MutableMap<PositionGroup, SummerChoice> = mutableMapOf(),
    /** Plain-English results of the last summer program, one line per group, then injuries. */
    var report: MutableList<String> = mutableListOf(),
    /** The season those results led into (0 = never run). */
    var reportSeason: Int = 0,
)

/**
 * Summer strength and conditioning (June and July, after the NFL Draft and before fall camp). Every school runs one,
 * and the yearly growth in [SeasonEngine.advanceRoster] already includes a normal summer. Choosing a focus per
 * position group moves ratings on top of that: real tradeoffs (speed costs a little strength, size costs a step),
 * scaled by class year (freshmen change the most in their first college weight program) and the weight room.
 *
 * Sizes are kept small on purpose. A well-matched focus adds about +1 overall at the positions it fits; a mismatched
 * one can cost a little. "Push it" makes the changes about 50% bigger and risks injuries that carry into September.
 */
object Conditioning {
    /** Chance per player of a summer injury when pushing (before the durability rating scales it). */
    const val PUSH_INJURY = 0.022

    /** Soft-tissue and joint injuries that happen in summer workouts (a torn Achilles is the rare bad one). */
    private val SUMMER_INJURIES = listOf(
        InjuryType.HAMSTRING, InjuryType.HAMSTRING, InjuryType.HAMSTRING, InjuryType.GROIN, InjuryType.GROIN,
        InjuryType.ANKLE_SPRAIN, InjuryType.ANKLE_SPRAIN, InjuryType.SHOULDER, InjuryType.SHOULDER, InjuryType.KNEE_MCL,
    )

    val groupsInOrder: List<PositionGroup> = PositionGroup.entries

    /** Whether you set this group's summer plan (HC: all; OC: offense; DC: defense). Staff run the rest. */
    fun userSets(role: Role, g: PositionGroup): Boolean = when (role) {
        Role.HC -> true
        Role.OC -> g in setOf(PositionGroup.QB, PositionGroup.RB, PositionGroup.WR, PositionGroup.TE, PositionGroup.OL)
        Role.DC -> g in setOf(PositionGroup.DL, PositionGroup.LB, PositionGroup.DB)
    }

    /** What the strength staff would pick for a group: the attributes the position's rating leans on. */
    fun staffPick(g: PositionGroup): SummerChoice = SummerChoice(
        when (g) {
            PositionGroup.RB, PositionGroup.WR, PositionGroup.DB -> SummerFocus.SPEED
            PositionGroup.OL, PositionGroup.DL, PositionGroup.TE -> SummerFocus.STRENGTH
            else -> SummerFocus.BALANCED
        },
        SummerLoad.STANDARD,
    )

    fun state(c: Career): SummerState = c.summer

    /** The plan that will run for [g]: yours where you set it, the strength staff's elsewhere. */
    fun choiceFor(c: Career, g: PositionGroup): SummerChoice =
        if (userSets(c.role, g)) c.summer.plan[g] ?: staffPick(g) else staffPick(g)

    fun setChoice(c: Career, g: PositionGroup, choice: SummerChoice) {
        if (userSets(c.role, g)) c.summer.plan[g] = choice
    }

    /** Class-year scale: a freshman's first college weight program changes him most, a senior's least. */
    fun yearScale(y: ClassYear): Double = when (y) { ClassYear.FR -> 1.3; ClassYear.SO -> 1.1; ClassYear.JR -> 0.9; ClassYear.SR -> 0.7 }

    /** Weight room level 1..5 -> 0.9..1.1. */
    fun weightRoomScale(c: Career): Double =
        0.85 + 0.05 * Facilities.level(c, FacilityArea.WEIGHT_ROOM).level.coerceIn(1, Facilities.MAX_LEVEL)

    /** Rating changes at a scale of 1.0 (a sophomore, Standard load, an average weight room). */
    data class Deltas(
        val speed: Double = 0.0, val acceleration: Double = 0.0, val agility: Double = 0.0, val strength: Double = 0.0,
        /** Run block, pass block, block shedding, run stop, blocking: winning at the point of attack. */
        val power: Double = 0.0,
        val stamina: Double = 0.0, val injury: Double = 0.0, val pounds: Double = 0.0,
    )

    fun deltas(f: SummerFocus): Deltas = when (f) {
        SummerFocus.BALANCED -> Deltas(strength = 1.0, stamina = 1.0)
        SummerFocus.SPEED -> Deltas(speed = 2.0, acceleration = 2.0, agility = 1.0, strength = -2.0, pounds = -4.0)
        SummerFocus.STRENGTH -> Deltas(strength = 2.0, power = 1.0, speed = -1.0, acceleration = -1.0, agility = -1.0, pounds = 7.0)
        SummerFocus.ENDURANCE -> Deltas(stamina = 5.0, strength = -1.0, pounds = -3.0)
        SummerFocus.RECOVERY -> Deltas(injury = 3.0, stamina = 1.0)
    }

    /** Round [x] up or down at random so small fractions still add up across a roster. */
    private fun roll(x: Double, rng: Random): Int {
        val f = floor(x)
        return f.toInt() + if (rng.nextDouble() < x - f) 1 else 0
    }

    /** One player's summer. Gains never lift his overall past his potential (losses and stamina/durability still apply). */
    fun condition(p: Player, choice: SummerChoice, scale: Double, rng: Random): Player {
        val s = yearScale(p.year) * choice.load.mult * scale
        val d = deltas(choice.focus)
        fun r(x: Double) = roll(x * s, rng)
        val spd = r(d.speed); val acc = r(d.acceleration); val agi = r(d.agility); val str = r(d.strength)
        val pow = r(d.power); val sta = r(d.stamina); val inj = r(d.injury)
        fun Int.plus(v: Int) = (this + v).coerceIn(20, 99)
        fun apply(base: Ratings, gainsToo: Boolean): Ratings {
            fun g(v: Int) = if (v > 0 && !gainsToo) 0 else v
            return base.copy(
                speed = base.speed.plus(g(spd)), acceleration = base.acceleration.plus(g(acc)), agility = base.agility.plus(g(agi)),
                strength = base.strength.plus(g(str)),
                runBlock = base.runBlock.plus(g(pow)), passBlock = base.passBlock.plus(g(pow)), blockShedding = base.blockShedding.plus(g(pow)),
                runStop = base.runStop.plus(g(pow)), blocking = base.blocking.plus(g(pow)),
                stamina = base.stamina.plus(sta), injury = base.injury.plus(inj),
            )
        }
        val cap = maxOf(p.overall, p.potential)
        var next = p.copy(ratings = apply(p.ratings, true))
        if (next.overall > cap) next = p.copy(ratings = apply(p.ratings, false))
        val lbs = if (p.weight > 0) (p.weight + (d.pounds * s).roundToInt()).coerceIn(150, 380) else 0
        return next.copy(weight = lbs)
    }

    /** The chance that pushing hurts [p] this summer. */
    fun injuryChance(p: Player, choice: SummerChoice): Double {
        if (choice.load != SummerLoad.PUSH) return 0.0
        if (choice.focus == SummerFocus.RECOVERY) return 0.0
        return PUSH_INJURY * (110 - p.ratings.injury) / 50.0
    }

    /**
     * Run the summer for your roster (after the draft, before the season starts). Deterministic for a save.
     * Returns the report lines (also kept in [SummerState.report] and added to the news).
     */
    fun runSummer(c: Career): List<String> {
        val rng = Random(c.worldSeed * 13 + c.season * 7_717L + 5)
        val scale = weightRoomScale(c)
        val lines = mutableListOf<String>()
        val hurt = mutableListOf<String>()
        val byGroup = c.roster.groupBy { it.position.group }
        val out = c.roster.associateBy { it.id }.toMutableMap()
        for (g in groupsInOrder) {
            val players = byGroup[g] ?: continue
            val choice = choiceFor(c, g)
            var ovr = 0; var spd = 0; var str = 0; var sta = 0; var dur = 0; var lbs = 0
            for (p in players) {
                var n = condition(p, choice, scale, rng)
                if (rng.nextDouble() < injuryChance(p, choice)) {
                    val type = if (rng.nextDouble() < 0.03) InjuryType.ACHILLES else SUMMER_INJURIES[rng.nextInt(SUMMER_INJURIES.size)]
                    val weeks = if (type.minWeeks >= 40) type.minWeeks else rng.nextInt(maxOf(1, type.minWeeks), type.maxWeeks + 1)
                    n = n.copy(injuryWeeks = maxOf(n.injuryWeeks, weeks), injuryType = type)
                    hurt += "${p.position.label} ${p.name} (${p.overall}): ${type.label.lowercase()} in summer workouts, " +
                        (if (weeks >= 40) "out for the season." else "out ${plural(weeks, "week")} of the season.")
                }
                out[p.id] = n
                ovr += n.overall - p.overall; spd += n.ratings.speed - p.ratings.speed; str += n.ratings.strength - p.ratings.strength
                sta += n.ratings.stamina - p.ratings.stamina; dur += n.ratings.injury - p.ratings.injury
                if (p.weight > 0) lbs += n.weight - p.weight
            }
            val parts = mutableListOf<String>()
            fun avg(t: Int) = t.toDouble() / players.size
            fun fmt(x: Double) = (if (x >= 0) "+" else "") + String.format(java.util.Locale.US, "%.1f", x)
            if (spd != 0) parts += "speed ${fmt(avg(spd))}"
            if (str != 0) parts += "strength ${fmt(avg(str))}"
            if (sta != 0) parts += "stamina ${fmt(avg(sta))}"
            if (dur != 0) parts += "durability ${fmt(avg(dur))}"
            if (lbs != 0) parts += "${fmt(avg(lbs))} lb"
            parts += "overall ${fmt(avg(ovr))}"
            lines += "${g.label} (${choice.focus.label}${if (choice.load == SummerLoad.PUSH) ", pushed" else ""}): ${parts.joinToString(", ")} on average."
        }
        c.roster = c.roster.map { out[it.id] ?: it }.toMutableList()
        val report = lines + hurt
        c.summer.report = report.toMutableList()
        c.summer.reportSeason = c.season + 1
        c.news.add(0, if (hurt.isEmpty()) "Summer conditioning wrapped up with no injuries." else "Summer conditioning: ${plural(hurt.size, "player")} hurt in workouts.")
        hurt.take(3).forEach { c.news.add(0, it) }
        return report
    }

    /** A preview of one group's average change (no dice): overall, then the main ratings. Used by the summer screen. */
    fun preview(c: Career, g: PositionGroup, choice: SummerChoice): String {
        val players = c.roster.filter { it.position.group == g }
        if (players.isEmpty()) return ""
        val scale = weightRoomScale(c)
        // Expected values: average many dice-free evaluations by using the mean of the rounding.
        var ovr = 0.0
        val rng = Random(g.ordinal * 31L + choice.focus.ordinal * 7 + choice.load.ordinal)
        repeat(8) { players.forEach { p -> ovr += condition(p, choice, scale, rng).overall - p.overall } }
        val per = ovr / (8 * players.size)
        val risk = players.sumOf { injuryChance(it, choice) }
        val o = (if (per >= 0) "+" else "") + String.format(java.util.Locale.US, "%.1f", per)
        return "About $o overall" + if (risk > 0) ", ~${String.format(java.util.Locale.US, "%.1f", risk)} players hurt" else ""
    }
}
