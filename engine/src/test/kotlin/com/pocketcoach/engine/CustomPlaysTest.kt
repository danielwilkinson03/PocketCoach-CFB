package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.sim.CustomDefense
import com.pocketcoach.engine.sim.CustomMotion
import com.pocketcoach.engine.sim.CustomOffense
import com.pocketcoach.engine.sim.CustomPlaybook
import com.pocketcoach.engine.sim.CustomPlays
import com.pocketcoach.engine.sim.CustomRun
import com.pocketcoach.engine.sim.DefCall
import com.pocketcoach.engine.sim.DefJob
import com.pocketcoach.engine.sim.FourthDownChoice
import com.pocketcoach.engine.sim.Formation
import com.pocketcoach.engine.sim.GameSetup
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.OffConcept
import com.pocketcoach.engine.sim.PatChoice
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.PlayArt
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.Playbook
import com.pocketcoach.engine.sim.Pt
import com.pocketcoach.engine.sim.RunScheme
import com.pocketcoach.engine.sim.Slots
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.sim.TeamSide
import com.pocketcoach.engine.sim.Tempo
import com.pocketcoach.engine.sim.routePoints
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CustomPlaysTest {
    private val pack = DataPackLoader.load()

    /** A drawn flood concept from Gun Trips with jet motion by the slot. */
    private fun flood(id: String = "cp_1"): CustomOffense {
        val blank = CustomPlays.blankOffense(id, "Trips Flood", Formation.SHOTGUN)
        val slotStart = blank.spots.getValue(Slots.SL)
        return blank.copy(
            spots = blank.spots + (Slots.SL to Pt(9f, -1.2f)),
            routes = mapOf(
                Slots.Z to listOf(Pt(0f, 0f), Pt(0f, 14f), Pt(-2f, 30f)), // go-ish
                Slots.SL to listOf(Pt(0f, 0f), Pt(0f, 10f), Pt(5f, 15f)), // corner
                Slots.TE to listOf(Pt(0f, 0f), Pt(2f, 1f), Pt(8f, 2f)), // flat
                Slots.X to listOf(Pt(0f, 0f), Pt(0f, 2f), Pt(5f, 7f)), // slant (X is on the left, so +x is inside)
            ),
            reads = listOf(Slots.SL, Slots.TE, Slots.X),
            motion = CustomMotion(Slots.SL, slotStart),
        )
    }

    private fun counterTrey(id: String = "cp_2") = CustomPlays.blankOffense(id, "My Counter", Formation.SINGLEBACK)
        .copy(run = CustomRun(Slots.RB, -2.5f, RunScheme.GAP))

    private fun mixedDefense(id: String = "cd_3"): CustomDefense {
        val base = CustomPlays.fromPlaybook(id, "Bracket Blitz", Playbook.def("c3_sky"))
        return base.copy(
            jobs = base.jobs + mapOf("LB_M" to DefJob.RUSH, "CB_L" to DefJob.MAN, "CB_R" to DefJob.MAN),
            zones = base.zones - "LB_M" - "CB_L" - "CB_R",
        )
    }

    @Test
    fun drawnPlaysConvertToRealPlays() {
        val p = CustomPlays.toOffPlay(flood())
        assertTrue(p.isPass && p.isCustom)
        assertEquals(OffConcept.MEDIUM_PASS, p.concept, "first read is a medium corner")
        assertEquals("Corner", p.routes.getValue(Slots.SL).name)
        assertEquals("Flat", p.routes.getValue(Slots.TE).name)
        assertEquals("Slant", p.routes.getValue(Slots.X).name)
        assertEquals(Pt(9f, -1.2f), p.lineup().getValue(Slots.SL).at)
        assertNotNull(p.motion)
        assertTrue(CustomPlays.problems(flood()).isEmpty())

        val run = CustomPlays.toOffPlay(counterTrey())
        assertEquals(OffConcept.INSIDE_RUN, run.concept)
        val toss = CustomPlays.toOffPlay(counterTrey().copy(run = CustomRun(Slots.RB, 9f, RunScheme.OUTSIDE)))
        assertEquals(OffConcept.OUTSIDE_RUN, toss.concept)
        val keeper = CustomPlays.toOffPlay(counterTrey().copy(run = CustomRun(Slots.QB, 1f, RunScheme.GAP)))
        assertEquals(OffConcept.QB_OPTION, keeper.concept)

        val d = CustomPlays.toDefPlay(mixedDefense())
        assertEquals(5, d.rushers.size)
        assertTrue(d.man)
        assertEquals(DefCall.BLITZ, d.category)
        assertEquals(DefCall.BASE_ZONE, CustomPlays.toDefPlay(CustomPlays.fromPlaybook("cd_9", "x", Playbook.def("c3_sky"))).category)
        assertEquals(DefCall.TWO_DEEP, CustomPlays.toDefPlay(CustomPlays.fromPlaybook("cd_9", "x", Playbook.def("c4"))).category)
        assertEquals(DefCall.BLITZ, CustomPlays.toDefPlay(CustomPlays.fromPlaybook("cd_9", "x", Playbook.def("c0_blitz"))).category)
    }

    @Test
    fun copyingAPlaybookPlayKeepsItsRoutes() {
        for (orig in Playbook.offense) {
            val copy = CustomPlays.toOffPlay(CustomPlays.fromPlaybook("cp_1", orig.name, orig))
            for ((k, r) in orig.routes) {
                val start = orig.lineup().getValue(k).at
                val a = routePoints(r, start, false)
                val b = routePoints(copy.routes.getValue(k), start, false)
                assertEquals(a.size, b.size)
                a.zip(b).forEach { (p, q) -> assertTrue(p.dist(q) < 0.01f, "${orig.id} $k route") }
                // Flipping a copy mirrors it exactly like the original.
                val fa = routePoints(r, Pt(-start.x, start.y), true)
                val fb = routePoints(copy.routes.getValue(k), Pt(-start.x, start.y), true)
                fa.zip(fb).forEach { (p, q) -> assertTrue(p.dist(q) < 0.01f, "${orig.id} $k flipped route") }
            }
            assertEquals(orig.isPass, copy.isPass)
            assertEquals(orig.concept.isPass, copy.concept.isPass, orig.id)
        }
        // The route reader names most standard routes the way the playbook does.
        val names = Playbook.offense.flatMap { p -> p.routes.map { (k, r) -> r.name to CustomPlays.routeName(r.points.let { pts ->
            val start = p.lineup().getValue(k).at
            routePoints(r, start, false).map { Pt(it.x - start.x, it.y - start.y) } }, p.lineup().getValue(k).at.x) } }
        val same = names.count { it.first == it.second }
        println("Route reader agrees on $same of ${names.size} playbook routes")
        assertTrue(same >= names.size * 0.6, "route reader agreed on $same of ${names.size}")
    }

    @Test
    fun trickPlaysCarryThrough() {
        val philly = flood().copy(trick = com.pocketcoach.engine.sim.TrickPlay.PHILLY_SPECIAL,
            routes = flood().routes + (Slots.QB to listOf(Pt(0f, 0f), Pt(3f, 1f), Pt(8f, 2f))))
        val p = CustomPlays.toOffPlay(philly)
        assertEquals(com.pocketcoach.engine.sim.TrickPlay.PHILLY_SPECIAL, p.trick)
        assertEquals(OffConcept.TRICK, p.concept)
        assertTrue(Slots.QB in p.routes, "QB route kept on the Philly Special")
        assertTrue(Slots.QB !in CustomPlays.toOffPlay(flood().copy(routes = philly.routes)).routes, "no QB route without it")
        // A run trick on a pass play is ignored rather than breaking the play.
        val wrong = CustomPlays.toOffPlay(flood().copy(trick = com.pocketcoach.engine.sim.TrickPlay.REVERSE))
        assertNull(wrong.trick)
        val rev = CustomPlays.toOffPlay(counterTrey().copy(trick = com.pocketcoach.engine.sim.TrickPlay.REVERSE))
        assertEquals(com.pocketcoach.engine.sim.TrickPlay.REVERSE, rev.trick)
        // The carousel never comes up empty, even for a tab with no plays.
        assertTrue(PlayArt.carousel(OffConcept.TRICK, false).isNotEmpty())
    }

    @Test
    fun problemsAreCaught() {
        val blank = CustomPlays.blankOffense("cp_1", "x", Formation.DOUBLES)
        assertTrue(CustomPlays.problems(blank).isNotEmpty(), "a pass with no routes")
        val stacked = flood().copy(spots = flood().spots + (Slots.TE to flood().spots.getValue(Slots.SL)))
        assertTrue(CustomPlays.problems(stacked).isNotEmpty(), "two players on one spot")
        val offside = flood().copy(spots = flood().spots + (Slots.Z to Pt(20f, 2f)))
        assertTrue(CustomPlays.problems(offside).isNotEmpty(), "lined up past the ball")
    }

    @Test
    fun customPlaysRunInRealGames() {
        val book = CustomPlaybook().save(flood()).save(counterTrey()).save(mixedDefense())
        val home = TeamFactory.aiTeam(pack.teams.first { it.id == "oregon" }, 3L, 2026, idBase = 100_000)
        val away = TeamFactory.aiTeam(pack.teams.first { it.id == "washington" }, 3L, 2026, idBase = 200_000)
        var passYds = 0; var passSnaps = 0; var runYds = 0; var runSnaps = 0; var motionFrames = 0
        repeat(4) { gi ->
            val g = GameSim(GameSetup(home, away, TeamSide.HOME, true, true, true, PlayMode.FULL, 500L + gi, customPlays = book))
            val rng = Random(gi)
            var steps = 0
            while (!g.isOver && steps++ < 3000) {
                when (g.pending()) {
                    is Pending.OffenseCall -> {
                        val pass = rng.nextBoolean()
                        val o = g.submitOffense(if (pass) "cp_1" else "cp_2", rng.nextBoolean(), Tempo.NORMAL, 10)
                        val anim = o.anim
                        if (anim != null) {
                            assertTrue(anim.frameCount > 5)
                            assertTrue(anim.tracks.all { it.points.size == anim.ball.size })
                            if (pass) motionFrames++
                        }
                        val gained = o.text
                        if (gained.isNotEmpty()) { if (pass) passSnaps++ else runSnaps++ }
                    }
                    is Pending.DefenseCall -> g.submitDefense("cd_3", 10)
                    is Pending.FourthDown -> g.decideFourth(FourthDownChoice.PUNT)
                    is Pending.Kickoff -> g.decideKickoff(com.pocketcoach.engine.sim.KickoffChoice.DEEP)
                    is Pending.Pat -> g.decidePat(PatChoice.KICK)
                    is Pending.PuntReturn, is Pending.KickReturn, is Pending.IceKicker -> g.simNext(false)
                    Pending.Auto -> g.simNext()
                    Pending.Over -> {}
                }
            }
            assertTrue(g.isOver)
            passYds += g.homeStats.passYds; runYds += g.homeStats.rushYds
            assertTrue(g.log.any { it.contains("Trips Flood") || it.contains("My Counter") }, "custom play names show in the play-by-play")
        }
        println("Custom plays: pass yds $passYds over $passSnaps snaps, rush yds $runYds over $runSnaps snaps, motion animations $motionFrames")
        assertTrue(passSnaps > 20 && runSnaps > 20)
        val ypa = passYds.toDouble() / passSnaps
        val ypc = runYds.toDouble() / runSnaps
        assertTrue(ypa in 2.0..12.0, "yards per pass call $ypa")
        assertTrue(ypc in 1.0..9.0, "yards per run call $ypc")
    }

    @Test
    fun motionPlaysBeforeTheSnap() {
        val book = CustomPlaybook().save(flood()).save(flood("cp_9").copy(motion = null))
        val home = TeamFactory.aiTeam(pack.teams.first { it.id == "oregon" }, 3L, 2026, idBase = 100_000)
        val away = TeamFactory.aiTeam(pack.teams.first { it.id == "washington" }, 3L, 2026, idBase = 200_000)
        fun firstSnap(id: String): com.pocketcoach.engine.sim.PlayAnim? {
            val g = GameSim(GameSetup(home, away, TeamSide.HOME, true, false, false, PlayMode.FULL, 77L, customPlays = book))
            var guard = 0
            while (g.pending() !is Pending.OffenseCall && guard++ < 50) g.simNext()
            var anim: com.pocketcoach.engine.sim.PlayAnim? = null
            repeat(10) { if (anim == null && g.pending() is Pending.OffenseCall) anim = g.submitOffense(id, false, Tempo.NORMAL, 10).anim }
            return anim
        }
        val withMotion = firstSnap("cp_1") ?: return
        val start = flood().motion!!.from
        // Someone on offense starts where the motion man first lined up, and nobody else moves while he jogs.
        val mover = withMotion.tracks.first { it.offense && it.points.first().dist(start) < 0.1f }
        assertTrue(mover.points[5].dist(start) > 0.3f, "motion man is moving pre-snap")
        val others = withMotion.tracks.filter { it !== mover }
        assertTrue(others.all { it.points[0] == it.points[5] }, "everyone else is set")
        assertEquals(withMotion.ball[0], withMotion.ball[5])
    }

    @Test
    fun savedGameReplaysWithThePlaybookFromKickoff() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "tulane", Role.OC, Difficulty.NORMAL, 7)
        c.customPlays = CustomPlaybook().save(flood()).save(counterTrey())
        while (c.userGameThisWeek() == null) SeasonEngine.endWeek(c)
        SeasonEngine.prepareForGame(c)
        val sim = SeasonEngine.startLiveGame(c, PlayMode.FULL, true, false)
        var calls = 0
        var steps = 0
        while (calls < 12 && steps++ < 500) {
            when (sim.pending()) {
                is Pending.OffenseCall -> { sim.submitOffense(if (calls % 2 == 0) "cp_1" else "cp_2", false, Tempo.NORMAL, 8); calls++ }
                is Pending.FourthDown -> sim.decideFourth(FourthDownChoice.PUNT)
                is Pending.Pat -> sim.decidePat(PatChoice.KICK)
                Pending.Over -> break
                else -> sim.simNext()
            }
        }
        SeasonEngine.recordLiveGame(c, sim)
        // The user edits and deletes plays after leaving the game; the saved game must still rebuild the same.
        c.customPlays = c.customPlays.deleteOffense("cp_2").save(flood().copy(routes = mapOf(Slots.Z to listOf(Pt(0f, 0f), Pt(0f, 3f)))))
        val back = SaveCodec.decode(SaveCodec.encode(c))
        val resumed = SeasonEngine.resumeLiveGame(back)!!
        assertEquals(sim.homeScore, resumed.homeScore)
        assertEquals(sim.awayScore, resumed.awayScore)
        assertEquals(sim.ballOn, resumed.ballOn)
        assertEquals(sim.log, resumed.log)
        assertEquals(1, back.customPlays.offense.size)
    }

    /** Saves written before the play editor (save version 4) load with an empty custom playbook and keep playing. */
    @Test
    fun versionFourSaveLoadsWithEmptyPlaybook() {
        val text = javaClass.classLoader!!.getResource("saves/v4.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        assertTrue(c.customPlays.offense.isEmpty() && c.customPlays.defense.isEmpty())
        assertNull(c.liveGame?.playbook)
        SeasonEngine.prepareForGame(c)
        val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, false, true))
        sim.simToEnd()
        assertTrue(sim.isOver)
    }

    @Test
    fun playArtShowsMotionAndKeys() {
        val art = PlayArt.offense(CustomPlays.toOffPlay(flood()), false)
        assertEquals(1, art.count { it.kind == com.pocketcoach.engine.sim.ArtKind.MOTION })
        assertEquals(11, art.count { it.drawPlayer })
        assertTrue(art.all { it.key.isNotEmpty() })
        val d = PlayArt.defense(CustomPlays.toDefPlay(mixedDefense()))
        assertEquals(CustomPlays.defenseKeys.toSet(), d.map { it.key }.toSet())
    }

    @Test
    fun tapBuiltNamesStayUnique() {
        val n = com.pocketcoach.engine.sim.PlayNames
        assertEquals("Trips Flood 3", n.build("Trips", "Flood", 3))
        assertEquals("Storm", n.build("Storm", null, null))
        assertEquals("Trips Flood", n.unique("Trips Flood", listOf("Gun Mesh")))
        assertEquals("Trips Flood (2)", n.unique("Trips Flood", listOf("trips flood")))
        assertEquals("Trips Flood (3)", n.unique("Trips Flood", listOf("Trips Flood", "Trips Flood (2)")))
        val book = CustomPlaybook().save(flood("cp_1").copy(name = "Gun Mesh")).save(counterTrey("cp_2"))
        // Renaming a play to its own name is fine; taking another play's name gets a number.
        assertEquals("Gun Mesh", n.unique("Gun Mesh", n.takenOffense(book, "cp_1")))
        assertEquals("Gun Mesh (2)", n.unique("Gun Mesh", n.takenOffense(book, "cp_2")))
        val taken = mutableListOf<String>()
        repeat(30) { i ->
            val (a, b, num) = n.randomParts(i % 2 == 0, taken, kotlin.random.Random(i.toLong()))
            val r = n.unique(n.build(a, b, num), taken)
            assertTrue(r.length <= n.MAX_LENGTH && taken.none { it.equals(r, true) }, r)
            taken += r
        }
        (n.offenseFirst + n.offenseSecond + n.defenseFirst + n.defenseSecond).forEach { assertTrue(it.isNotBlank() && it.length <= 8, it) }
    }
}
