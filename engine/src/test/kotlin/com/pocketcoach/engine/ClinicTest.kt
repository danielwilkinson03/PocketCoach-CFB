package com.pocketcoach.engine

import com.pocketcoach.engine.clinic.ClinicDrills
import com.pocketcoach.engine.clinic.ClinicField
import com.pocketcoach.engine.clinic.ClinicLessons
import com.pocketcoach.engine.clinic.ClinicMatchups
import com.pocketcoach.engine.clinic.ClinicVisual
import com.pocketcoach.engine.clinic.DrillKind
import com.pocketcoach.engine.sim.DefCall
import com.pocketcoach.engine.sim.OffConcept
import com.pocketcoach.engine.sim.Playbook
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ClinicTest {
    private fun visuals() = ClinicLessons.all.flatMap { l -> l.pages.map { it.visual } + l.quiz.map { it.visual } }

    @Test
    fun lessonIdsAreUniqueAndContentIsComplete() {
        val ids = ClinicLessons.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size, "duplicate lesson id")
        for (l in ClinicLessons.all) {
            assertTrue(l.pages.isNotEmpty(), "${l.id} has no pages")
            assertTrue(l.pages.all { it.body.isNotEmpty() }, "${l.id} has an empty page")
            for (q in l.quiz) {
                assertTrue(q.correct in q.options.indices, "${l.id}: answer out of range")
                assertTrue(q.explain.isNotBlank())
            }
        }
    }

    @Test
    fun everyVisualPointsAtRealGameContent() {
        for (v in visuals()) when (v) {
            is ClinicVisual.OffArt -> Playbook.off(v.playId)
            is ClinicVisual.DefArt -> Playbook.def(v.defId)
            is ClinicVisual.Field -> assertEquals(22, ClinicField.picture(v).size)
            else -> {}
        }
    }

    @Test
    fun lookPicturesMatchWhatTheLessonTeaches() {
        fun deep(call: DefCall) = ClinicField.picture(ClinicVisual.Field(ClinicField.look(call)))
            .count { !it.offense && it.at.y >= 12f }
        assertEquals(1, deep(DefCall.BASE_ZONE))
        assertEquals(2, deep(DefCall.TWO_DEEP))
        assertEquals(0, deep(DefCall.BLITZ))
    }

    @Test
    fun quizAnswersAgreeWithTheMatchupTable() {
        assertTrue(OffConcept.INSIDE_RUN in ClinicMatchups.bestAgainst(DefCall.TWO_DEEP, 1))
        assertEquals(OffConcept.DEEP_SHOT, ClinicMatchups.worstAgainst(DefCall.PREVENT))
        assertEquals(OffConcept.PLAY_ACTION, ClinicMatchups.bestAgainst(DefCall.RUN_STUFF, 1).first())
        assertEquals(OffConcept.INSIDE_RUN, ClinicMatchups.worstAgainst(DefCall.RUN_STUFF))
    }

    @Test
    fun drillRepsAreAnswerable() {
        val rng = Random(3)
        var disguised = 0
        repeat(60) {
            for (k in DrillKind.entries) {
                val rep = ClinicDrills.next(k, rng)
                assertTrue(rep.correct in rep.options.indices)
                assertEquals(rep.options.size, rep.options.toSet().size, "duplicate choices")
                assertEquals(22, rep.dots.size)
                assertTrue(rep.reveal.isNotEmpty())
                if (k == DrillKind.DISGUISE && rep.disguised) disguised++
            }
        }
        assertTrue(disguised in 15..50, "disguise school should be roughly half fakes, was $disguised/60")
    }
}
