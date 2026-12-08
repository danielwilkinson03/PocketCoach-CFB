package com.pocketcoach.engine

import com.pocketcoach.engine.clinic.FirstWeekGuide
import com.pocketcoach.engine.clinic.GuideSpot
import com.pocketcoach.engine.sim.DefCall
import com.pocketcoach.engine.sim.OffConcept
import com.pocketcoach.engine.sim.PlayMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FirstWeekGuideTest {
    private val tips = FirstWeekGuide.tips

    @Test
    fun tipsAreWellFormed() {
        val ids = tips.map { it.id }
        assertEquals(ids.size, ids.toSet().size, "duplicate tip id")
        assertEquals(1, tips.count { it.last }, "exactly one tip ends the tour")
        assertTrue(tips.last().last, "the last tip is the final one")
        tips.forEach { t ->
            assertTrue(t.lines.isNotEmpty() && t.lines.size <= 3, "${t.id}: 1 to 3 lines")
            t.lines.forEach { assertTrue(it.length <= 260, "${t.id}: keep lines short") }
            t.after.forEach { a -> assertTrue(a in ids, "${t.id} waits for unknown tip $a") }
        }
    }

    @Test
    fun coversTheFirstWeek() {
        val spots = tips.map { it.spot }.toSet()
        listOf(GuideSpot.NEW_CAREER, GuideSpot.WEEK_HUB, GuideSpot.PRACTICE, GuideSpot.DEPTH_CHART, GuideSpot.GAME_DAY,
            GuideSpot.OFFENSE_CALL, GuideSpot.DEFENSE_CALL, GuideSpot.POST_GAME).forEach {
            assertTrue(it in spots, "no tip for $it")
        }
    }

    @Test
    fun newerScreensHaveTips() {
        // Screens added after the first tour (QA December 2026): each has its own short tip.
        val spots = tips.map { it.spot }.toSet()
        listOf(GuideSpot.OPPONENT_FILM, GuideSpot.INJURY_REPORT, GuideSpot.CALL_SHEET, GuideSpot.RIVALRY_WEEK, GuideSpot.HALFTIME).forEach {
            assertTrue(it in spots, "no tip for $it")
        }
        // Every spot the app can show has a tip, so no screen is mapped to nothing.
        GuideSpot.entries.forEach { assertTrue(it in spots, "no tip for $it") }
        // None of them waits on another tip, so visiting in any order works.
        assertEquals("injury_report", FirstWeekGuide.tipFor(GuideSpot.INJURY_REPORT, emptySet())?.id)
        assertEquals("halftime", FirstWeekGuide.tipFor(GuideSpot.HALFTIME, setOf("offense_call"))?.id)
    }

    @Test
    fun tipsComeInOrderAndOnlyOnce() {
        assertEquals("week_hub", FirstWeekGuide.tipFor(GuideSpot.WEEK_HUB, emptySet())?.id)
        // The "ready" tip waits until practice and the depth chart have been seen.
        assertNull(FirstWeekGuide.tipFor(GuideSpot.WEEK_HUB, setOf("week_hub")))
        assertNull(FirstWeekGuide.tipFor(GuideSpot.WEEK_HUB, setOf("week_hub", "practice")))
        assertEquals("ready", FirstWeekGuide.tipFor(GuideSpot.WEEK_HUB, setOf("week_hub", "practice", "depth_chart"))?.id)
        assertNull(FirstWeekGuide.tipFor(GuideSpot.WEEK_HUB, tips.map { it.id }.toSet()))
        assertNull(FirstWeekGuide.tipFor(GuideSpot.PRACTICE, setOf("practice")))
    }

    @Test
    fun namesMatchTheButtonsOnScreen() {
        // The tips name real concepts and game modes; this catches a rename that would leave a tip pointing at nothing.
        val text = tips.flatMap { it.lines }.joinToString(" ")
        listOf(OffConcept.INSIDE_RUN, OffConcept.QUICK_PASS).forEach { assertTrue(text.contains(it.label), it.label) }
        listOf(DefCall.BASE_ZONE, DefCall.BLITZ, DefCall.RUN_STUFF).forEach { assertTrue(text.contains(it.label), it.label) }
        PlayMode.entries.forEach { assertTrue(text.contains(it.label), it.label) }
    }
}
