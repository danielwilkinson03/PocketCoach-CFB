package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.sim.DefLook
import com.pocketcoach.engine.sim.FormationFamily
import com.pocketcoach.engine.sim.Formation
import com.pocketcoach.engine.sim.OffConcept
import com.pocketcoach.engine.sim.OffenseCall
import com.pocketcoach.engine.sim.Personnel
import com.pocketcoach.engine.sim.PlayContext
import com.pocketcoach.engine.sim.PlayResolver
import com.pocketcoach.engine.sim.Playbook
import com.pocketcoach.engine.sim.PlayArt
import com.pocketcoach.engine.sim.Slots
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.sim.formationSpots
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The bigger playbook (December 2026): many more plays, 16 formations, browsable by concept, formation and personnel. */
class PlaybookExpansionTest {
    private val pack = DataPackLoader.load()
    private val home = TeamFactory.aiTeam(pack.teams.first { it.id == "ohio-state" }, 1L, 2026, idBase = 100_000)
    private val away = TeamFactory.aiTeam(pack.teams.first { it.id == "michigan" }, 1L, 2026, idBase = 200_000)

    @Test
    fun playbookIsMuchBiggerAndIdsAreUnique() {
        val ids = Playbook.offense.map { it.id }
        assertEquals(ids.size, ids.toSet().size, "duplicate play ids: ${ids.groupBy { it }.filter { it.value.size > 1 }.keys}")
        assertTrue(Playbook.offense.size >= 150, "playbook has ${Playbook.offense.size} plays")
        // The original plays keep their ids (saves, call sheets and pinned plays refer to them).
        for (id in listOf("inside_zone", "power_o", "mesh", "four_verts", "pa_boot", "qb_sneak", "statue")) {
            assertEquals(id, Playbook.off(id).id)
        }
    }

    @Test
    fun everyFormationHasPlaysAndAFamily() {
        for (f in Formation.entries) {
            val plays = Playbook.browse(formation = f, nearGoal = true)
            assertTrue(plays.size >= 3, "$f has ${plays.size} plays")
            if (f != Formation.GOAL_LINE) assertTrue(plays.any { it.isPass } && plays.any { !it.isPass }, "$f has runs and passes")
            assertTrue(f.family in FormationFamily.entries)
            val spots = formationSpots(f)
            assertEquals(11, spots.size, "$f lines up 11")
            assertEquals(f.gun, spots.getValue(Slots.QB).at.y <= -4.5f, "$f QB depth matches its family")
        }
    }

    @Test
    fun filtersCombine() {
        for (c in OffConcept.entries) assertTrue(Playbook.browse(concept = c).size >= 5, "$c has at least 5 plays")
        val zoneFromGun = Playbook.browse(concept = OffConcept.INSIDE_RUN, formation = Formation.SHOTGUN)
        assertTrue(zoneFromGun.isNotEmpty() && zoneFromGun.all { it.concept == OffConcept.INSIDE_RUN && it.formation == Formation.SHOTGUN })
        val twelvePa = Playbook.browse(concept = OffConcept.PLAY_ACTION, personnel = Personnel.TWELVE)
        assertTrue(twelvePa.isNotEmpty() && twelvePa.all { it.personnel == Personnel.TWELVE })
        // Goal-line sets stay out of the browser away from the goal line unless the formation is picked.
        assertTrue(Playbook.browse().none { it.formation == Formation.GOAL_LINE })
        assertTrue(Playbook.browse(formation = Formation.GOAL_LINE).isNotEmpty())
        for (p in Personnel.order) assertTrue(Playbook.browse(personnel = p, nearGoal = true).isNotEmpty(), "$p has plays")
    }

    @Test
    fun formationVersionsKeepTheirDesign() {
        val mesh = Playbook.offense.filter { it.design == "mesh" }
        assertTrue(mesh.size >= 4, "mesh is drawn from several formations")
        assertTrue(mesh.all { it.concept == OffConcept.MEDIUM_PASS && it.name == "Mesh" })
        assertEquals(mesh.size, mesh.map { it.formation }.toSet().size, "one mesh per formation")
        for (p in Playbook.offense) {
            // The QB's reads are receivers who actually run a route.
            assertTrue(p.reads.all { it in p.routes }, "${p.id} reads ${p.reads} but routes ${p.routes.keys}")
            p.run?.let { assertTrue(it.carrier in p.lineup(), "${p.id} carrier ${it.carrier} is on the field") }
            // A fullback never runs deep from the backfield.
            if (p.lineup()[Slots.SL]?.label == "FB" && p.trick == null) assertTrue((p.routes[Slots.SL]?.depth ?: 0) <= 1, "${p.id}: fullback runs ${p.routes[Slots.SL]?.name}")
        }
    }

    @Test
    fun everyPlayResolvesAndDraws() {
        val rng = Random(7)
        for (p in Playbook.offense) {
            assertTrue(PlayArt.offense(p, false).isNotEmpty())
            assertTrue(PlayArt.offense(p, true).isNotEmpty())
            for (d in Playbook.defense.shuffled(rng).take(3)) {
                val ctx = PlayContext(home, away, OffenseCall(p, rng.nextBoolean()), d, 40, 1, 10, 0.0, withAnimation = true)
                val r = PlayResolver(Random(rng.nextLong())).resolve(ctx, DefLook.of(d.category, emptySet()))
                assertTrue(r.anim != null || r.penalty != null, "${p.id} vs ${d.id} animates")
            }
        }
    }
}
