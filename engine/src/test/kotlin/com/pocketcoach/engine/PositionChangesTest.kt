package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.Focus
import com.pocketcoach.engine.season.MoveFit
import com.pocketcoach.engine.season.OffseasonStep
import com.pocketcoach.engine.season.PositionChanges
import com.pocketcoach.engine.season.Recruiting
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.season.WeekPlanner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PositionChangesTest {
    private val pack = DataPackLoader.load()

    private fun offseason(team: String = "ohio-state", role: Role = Role.HC, seed: Long = 5): Career {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, role, Difficulty.NORMAL, seed)
        c.phase = SeasonPhase.REVIEW
        SeasonEngine.beginOffseason(c, null)
        assertEquals(OffseasonStep.PORTAL_KEEP, c.offseasonStep)
        return c
    }

    private fun movable(c: Career, pos: Position) =
        c.roster.filter { it.position == pos && PositionChanges.blocker(c, it) == null }.maxBy { it.overall }

    @Test
    fun movesOnlyHappenInTheOffseason() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "ohio-state", Role.HC, Difficulty.NORMAL, 5)
        val s = c.roster.first { it.position == Position.S && it.year != ClassYear.SR }
        assertNotNull(PositionChanges.blocker(c, s))
        assertTrue(PositionChanges.move(c, s.id, Position.LB).isFailure)
        assertEquals(Position.S, c.roster.first { it.id == s.id }.position)
    }

    @Test
    fun safetyToLinebackerHasALearningCurveAndCanBeUndone() {
        val c = offseason()
        val s = movable(c, Position.S)
        val pv = PositionChanges.preview(c, s, Position.LB)!!
        assertEquals(MoveFit.GOOD, pv.fit)
        assertTrue(pv.nowOverall < pv.learnedOverall, "he starts below what he'll be once he learns it")
        assertTrue(pv.learnedOverall in (s.overall - 15)..(s.overall + 4), "a good-fit move keeps most of his talent: ${s.overall} -> ${pv.learnedOverall}")
        assertTrue(PositionChanges.move(c, s.id, Position.LB).isSuccess)
        val m = c.roster.first { it.id == s.id }
        assertEquals(Position.LB, m.position)
        assertEquals(Position.S, m.movedFrom)
        assertEquals(MoveFit.GOOD.learn, m.learning)
        assertEquals(pv.nowOverall, m.overall)
        assertEquals(pv.learnedOverall, PositionChanges.learnedOverall(m))
        assertTrue(m.potential >= pv.learnedOverall)
        assertTrue(s.id in c.depth[Position.LB]!!, "on the linebacker depth chart")
        assertTrue(s.id !in (c.depth[Position.S] ?: mutableListOf()), "off the safety depth chart")
        assertTrue(s.id in WeekPlanner.ordered(c, Position.LB).map { it.id })
        // A second move in the same offseason has to wait for an undo.
        assertNotNull(PositionChanges.blocker(c, m))
        assertTrue(PositionChanges.undo(c, s.id))
        assertEquals(s, c.roster.first { it.id == s.id }, "undo puts him back exactly as he was")
        assertTrue(s.id in c.depth[Position.S]!!)
        assertTrue(s.id !in c.depth[Position.LB]!!)
        assertTrue(c.positionMoves.isEmpty())
    }

    @Test
    fun springAndSeasonPracticeTeachTheNewPosition() {
        val c = offseason()
        // Young players, so nobody turns pro before spring.
        val young = c.roster.filter { it.year <= ClassYear.SO && PositionChanges.blocker(c, it) == null }
        val cb = young.filter { it.position == Position.CB }.maxBy { it.overall }
        val te = young.filter { it.position == Position.TE }.maxBy { it.overall }
        PositionChanges.move(c, cb.id, Position.S).getOrThrow()
        PositionChanges.move(c, te.id, Position.OL).getOrThrow()
        val teLearned = PositionChanges.learnedOverall(c.roster.first { it.id == te.id })
        while (c.offseasonStep != OffseasonStep.SPRING) SeasonEngine.advanceOffseason(c)
        // Keep them out of the transfer portal for this test.
        Recruiting.state(c).departing.removeAll(setOf(cb.id, te.id))
        SeasonEngine.advanceOffseason(c, Focus.RUNNING)
        assertEquals(OffseasonStep.DRAFT, c.offseasonStep)
        assertTrue(PositionChanges.move(c, c.roster.first { it.position == Position.S }.id, Position.CB).isFailure, "window closes after spring")
        val cbNow = c.roster.first { it.id == cb.id }
        assertEquals(0, cbNow.learning, "a natural move is learned in spring")
        val teNow = c.roster.first { it.id == te.id }
        // Good fit: 10 to learn, spring teaches 6 + 3 for the run-game focus.
        assertEquals(1, teNow.learning)
        assertTrue(teNow.overall >= teLearned - 2, "most of the gap is gone after spring")
        // Draft night, summer conditioning, then the new season starts.
        while (c.phase == SeasonPhase.OFFSEASON) SeasonEngine.advanceOffseason(c)
        assertTrue(c.positionMoves.isEmpty())
        // First in-season practice week finishes the job.
        WeekPlanner.applyPractice(c)
        assertEquals(0, c.roster.first { it.id == te.id }.learning)
    }

    @Test
    fun coordinatorsOnlyMoveTheirOwnSide() {
        val oc = offseason(role = Role.OC)
        val wr = movable(oc, Position.WR)
        assertTrue(PositionChanges.options(oc, wr).none { it.first.side != Position.WR.side })
        assertTrue(PositionChanges.move(oc, wr.id, Position.CB).isFailure)
        assertTrue(PositionChanges.move(oc, wr.id, Position.TE).isSuccess)
        assertTrue(PositionChanges.options(oc, movable(oc, Position.S)).isEmpty())
        val dc = offseason(role = Role.DC)
        assertTrue(PositionChanges.options(dc, movable(dc, Position.S)).map { it.first }.toSet() == setOf(Position.CB, Position.LB))
        assertNotNull(PositionChanges.twoWayBlocker(dc, movable(dc, Position.CB), Position.WR))
    }

    @Test
    fun twoWayPlayersAreRare() {
        var players = 0
        var eligible = 0
        val teamsWithOne = mutableSetOf<String>()
        for (t in pack.teams.filter { it.prestige >= 60 }.take(20)) {
            val c = offseason(t.id)
            for (p in c.roster.filter { PositionChanges.blocker(c, it) == null }) {
                players++
                val ok = PositionChanges.twoWayOptions(p).filter { PositionChanges.twoWayBlocker(c, p, it) == null }
                if (ok.isNotEmpty()) { eligible++; teamsWithOne += t.id; println("  ${p.position}->${ok} ovr ${p.overall} spd ${p.ratings.speed} agi ${p.ratings.agility} str ${p.ratings.strength} sta ${p.ratings.stamina} 2nd ${ok.map { PositionChanges.twoWayOverall(p, it) }}") }
            }
        }
        println("two-way eligible: $eligible of $players players, ${teamsWithOne.size} of 20 strong teams")
        assertTrue(eligible * 100 < players, "under 1 in 100 players can go both ways ($eligible of $players)")
        assertTrue(teamsWithOne.size <= 8, "most strong teams have nobody who can")
    }

    @Test
    fun aTwoWayStarPlaysBothSides() {
        val c = offseason()
        val wr = movable(c, Position.WR)
        // Make him a Travis Hunter-type athlete.
        val star = wr.copy(year = ClassYear.JR, ratings = wr.ratings.copy(speed = 96, agility = 94, stamina = 92, catching = 92, routeRunning = 90, release = 88, acceleration = 95, awareness = 85))
        c.roster = c.roster.map { if (it.id == wr.id) star else it }.toMutableList()
        assertNull(PositionChanges.twoWayBlocker(c, star, Position.CB), PositionChanges.twoWayBlocker(c, star, Position.CB))
        assertNull(PositionChanges.setTwoWay(c, star.id, Position.CB))
        val p = c.roster.first { it.id == star.id }
        assertEquals(Position.CB, p.twoWay)
        assertTrue(p.overallAt(Position.CB) >= PositionChanges.TWO_WAY_MIN_SECOND)
        assertTrue(p.id in WeekPlanner.ordered(c, Position.CB).map { it.id })
        assertTrue(p.id in WeekPlanner.ordered(c, Position.WR).map { it.id })
        // Only one per roster.
        val other = movable(c, Position.RB).let { it.copy(ratings = it.ratings.copy(speed = 96, agility = 94, stamina = 92, carrying = 92, vision = 92, elusiveness = 92)) }
        c.roster = c.roster.map { if (it.id == other.id) other else it }.toMutableList()
        assertNotNull(PositionChanges.twoWayBlocker(c, other, Position.CB))
        // He survives spring and the new season as a two-way player and still makes the depth chart on defense.
        SeasonEngine.finishOffseason(c, Focus.FUNDAMENTALS)
        val after = c.roster.first { it.id == star.id }
        assertEquals(Position.CB, after.twoWay)
        assertTrue(star.id in WeekPlanner.ordered(c, Position.CB).map { it.id })
        val gt = SeasonEngine.userGameTeam(c, emptySet())
        assertTrue(gt.depthOrder(Position.CB).any { it.id == star.id })
        // Ending the role takes him off the defensive depth chart (in the next offseason).
        c.phase = SeasonPhase.REVIEW
        SeasonEngine.beginOffseason(c, null)
        if (after.year != ClassYear.SR) {
            assertNull(PositionChanges.setTwoWay(c, star.id, null))
            assertTrue(star.id !in WeekPlanner.ordered(c, Position.CB).map { it.id })
        }
    }

    @Test
    fun savesKeepMovesAndOldSavesLoad() {
        val c = offseason()
        val s = movable(c, Position.S)
        PositionChanges.move(c, s.id, Position.LB).getOrThrow()
        val back = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(1, back.positionMoves.size)
        assertEquals(Position.LB, back.roster.first { it.id == s.id }.position)
        assertTrue(PositionChanges.undo(back, s.id))
        // A version 12 save loads with nobody moved.
        val old = SaveCodec.decode(javaClass.classLoader!!.getResource("saves/v12-before-roster-ageing.json")!!.readText())
        assertEquals(Career.CURRENT_SAVE_VERSION, old.saveVersion)
        assertTrue(old.positionMoves.isEmpty())
        assertTrue(old.roster.all { it.learning == 0 && it.twoWay == null && it.movedFrom == null })
    }
}
