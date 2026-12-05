package com.pocketcoach.engine.season

import com.pocketcoach.engine.model.PositionGroup
import kotlinx.serialization.Serializable

/** A reusable week of practice: intensity per group per day (Mon-Thu), focus, and whether to rest worn-down players. */
@Serializable
class PracticePlan(
    val name: String,
    val practice: Map<PositionGroup, List<Intensity>>,
    val focus: Focus = Focus.FUNDAMENTALS,
    val restTired: Boolean = false,
)

object PracticePlans {
    const val MAX_SAVED = 6

    /** Names offered when saving (no keyboard needed). */
    val saveNames = listOf("Game week", "Rivalry week", "Short week", "Late season", "Bye week", "My plan")

    private fun all(days: List<Intensity>) = PositionGroup.entries.associateWith { days }

    /** Plans every coach starts with. */
    val builtIns: List<PracticePlan> = listOf(
        PracticePlan("Standard", all(listOf(Intensity.NORMAL, Intensity.HARD, Intensity.NORMAL, Intensity.LIGHT))),
        PracticePlan(
            "Recovery", all(listOf(Intensity.LIGHT, Intensity.NORMAL, Intensity.LIGHT, Intensity.REST)),
            restTired = true,
        ),
        PracticePlan(
            "Physical", all(listOf(Intensity.HARD, Intensity.HARD, Intensity.NORMAL, Intensity.LIGHT)),
            focus = Focus.RUNNING,
        ),
        PracticePlan(
            "Bye week development", all(listOf(Intensity.HARD, Intensity.NORMAL, Intensity.HARD, Intensity.REST)),
            focus = Focus.FUNDAMENTALS,
        ),
    )

    fun available(c: Career): List<PracticePlan> = builtIns + c.practicePlans

    /** Save this week's practice as a plan, replacing one with the same name. */
    fun saveCurrent(c: Career, name: String): Boolean {
        val plan = PracticePlan(
            name = name,
            practice = c.prep.practice.mapValues { it.value.toList() },
            focus = c.prep.focus,
            restTired = c.prep.rested.isNotEmpty(),
        )
        val i = c.practicePlans.indexOfFirst { it.name == name }
        if (i >= 0) { c.practicePlans[i] = plan; return true }
        if (c.practicePlans.size >= MAX_SAVED) return false
        c.practicePlans += plan
        return true
    }

    fun delete(c: Career, name: String) { c.practicePlans.removeAll { it.name == name } }

    /**
     * Load a plan into this week. The focus always applies. Intensities only apply if you set them
     * (as OC or DC the head coach does), and only to the groups you run.
     */
    fun apply(c: Career, plan: PracticePlan) {
        if (WeekPlanner.canSetIntensity(c.role)) {
            for ((g, days) in plan.practice) {
                if (!WeekPlanner.controlsGroup(c.role, g) || days.size != 4) continue
                c.prep.practice[g] = days.toMutableList()
            }
        }
        c.prep.focus = plan.focus
        if (plan.restTired) {
            c.roster.filter { it.energy < 70 && !it.injured && WeekPlanner.controlsPosition(c.role, it.position) }
                .forEach { c.prep.rested += it.id }
        }
        c.prep.practiceSet = true
    }

    /** True when this week's practice matches the plan exactly (used to highlight the active plan). */
    fun matches(c: Career, plan: PracticePlan): Boolean =
        plan.focus == c.prep.focus && PositionGroup.entries.all { g -> plan.practice[g] == c.prep.practice[g]?.toList() }
}
