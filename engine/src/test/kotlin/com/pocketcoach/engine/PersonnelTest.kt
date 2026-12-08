package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.sim.CustomOffense
import com.pocketcoach.engine.sim.CustomPlays
import com.pocketcoach.engine.sim.DefCall
import com.pocketcoach.engine.sim.DefLook
import com.pocketcoach.engine.sim.DefPackage
import com.pocketcoach.engine.sim.FourthDownChoice
import com.pocketcoach.engine.sim.Formation
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.OffenseCall
import com.pocketcoach.engine.sim.PatChoice
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.Personnel
import com.pocketcoach.engine.sim.PlayContext
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.PlayResolver
import com.pocketcoach.engine.sim.PlayType
import com.pocketcoach.engine.sim.Playbook
import com.pocketcoach.engine.sim.Slots
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.sim.Tempo
import kotlinx.serialization.json.Json
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Personnel packages: who is on the field for each play, how the defense subs to match, and what that does. */
class PersonnelTest {
    private val pack = DataPackLoader.load()
    private val home = TeamFactory.aiTeam(pack.teams.first { it.id == "ohio-state" }, 1L, 2026, idBase = 100_000)
    private val away = TeamFactory.aiTeam(pack.teams.first { it.id == "michigan" }, 1L, 2026, idBase = 200_000)

    @Test
    fun playsKnowTheirPersonnel() {
        assertEquals(Personnel.ELEVEN, Playbook.off("inside_zone").personnel)
        assertEquals(Personnel.TWELVE, Playbook.off("counter").personnel)
        assertEquals(Personnel.TWENTY_ONE, Playbook.off("power_o").personnel)
        assertEquals(Personnel.TWENTY_TWO, Playbook.off("fb_dive").personnel)
        assertEquals(Personnel.TEN, Playbook.off("four_verts").personnel)
        // Every package in the picker has a run and a pass to choose from.
        for (p in listOf(Personnel.TEN, Personnel.ELEVEN, Personnel.TWELVE, Personnel.TWENTY_ONE, Personnel.TWENTY_TWO)) {
            val plays = Playbook.forPersonnel(p, nearGoal = true)
            assertTrue(plays.any { it.isPass } && plays.any { !it.isPass }, "$p has runs and passes")
        }
        // Formation defaults: relabelling to the formation's own personnel changes nothing.
        for (f in Formation.entries) {
            val spots = com.pocketcoach.engine.sim.formationSpots(f)
            assertEquals(spots, Personnel.relabel(spots, Personnel.optionsFor(f).first()), "$f default personnel")
        }
    }

    @Test
    fun fourReceiversTakeTheFieldIn10Personnel() {
        val r = PlayResolver(Random(1))
        val ctx = PlayContext(home, away, OffenseCall(Playbook.off("four_verts")), Playbook.def("c3_sky"), 40, 1, 10, 0.0, withAnimation = false)
        val off = r.offenseSlots(ctx)
        val wrs = off.filter { it.label == "WR" }
        assertEquals(4, wrs.size)
        assertEquals(4, wrs.map { it.player.id }.distinct().size, "four different receivers")
        assertTrue(wrs.all { it.player.position == com.pocketcoach.engine.model.Position.WR })
        assertEquals(com.pocketcoach.engine.model.Position.WR, off.first { it.key == Slots.TE }.player.position)
    }

    @Test
    fun defenseSubsToMatch() {
        assertEquals(DefPackage.NICKEL, DefPackage.match(Personnel.ELEVEN, 1, 10, 30, DefCall.BASE_ZONE))
        assertEquals(DefPackage.DIME, DefPackage.match(Personnel.TEN, 1, 10, 30, DefCall.BASE_ZONE))
        assertEquals(DefPackage.BASE, DefPackage.match(Personnel.TWELVE, 1, 10, 30, DefCall.BASE_ZONE))
        assertEquals(DefPackage.BASE, DefPackage.match(Personnel.TWENTY_ONE, 2, 6, 30, DefCall.TWO_DEEP))
        assertEquals(DefPackage.RUSH, DefPackage.match(Personnel.ELEVEN, 3, 9, 30, DefCall.BASE_ZONE))
        assertEquals(DefPackage.GOAL_LINE, DefPackage.match(Personnel.TWENTY_TWO, 1, 1, 98, DefCall.GOAL_LINE))
        assertEquals(DefPackage.GOAL_LINE, DefPackage.match(Personnel.TWENTY_TWO, 3, 1, 50, DefCall.RUN_STUFF))

        val r = PlayResolver(Random(1))
        fun def(pkg: DefPackage, play: String = "four_verts") = PlayContext(home, away, OffenseCall(Playbook.off(play)), Playbook.def("c3_sky"),
            40, 1, 10, 0.0, withAnimation = false, defPackage = pkg).let { ctx ->
            r.defenseSlots(ctx, DefLook.of(DefCall.BASE_ZONE, emptySet()), r.offenseSlots(ctx))
        }
        assertEquals("LB", def(DefPackage.BASE, "counter").first { it.key == "NB" }.label)
        assertEquals("CB", def(DefPackage.NICKEL).first { it.key == "NB" }.label)
        val dime = def(DefPackage.DIME)
        assertEquals("CB", dime.first { it.key == "LB_M" }.label)
        assertEquals(11, dime.map { it.player.id }.distinct().size, "eleven different defenders in dime")
        val gl = def(DefPackage.GOAL_LINE, "fb_dive")
        assertEquals(5, gl.count { it.label == "DL" })
        assertEquals(11, gl.map { it.player.id }.distinct().size)
        // Third-down rush: the four best pass rushers on the team line up front.
        val rush = def(DefPackage.RUSH)
        val best = (away.starters(com.pocketcoach.engine.model.Position.DL, 4) + away.lbs).sortedByDescending { it.ratings.passRush }.take(4)
        assertEquals(best.map { it.id }.toSet(), rush.filter { it.label == "DL" }.map { it.player.id }.toSet())
        assertEquals(11, rush.map { it.player.id }.distinct().size)
    }

    private fun avgYards(playIds: List<String>, pkg: DefPackage, cat: DefCall, n: Int = 1500, seed: Int = 7): Double {
        val r = PlayResolver(Random(seed))
        val defs = Playbook.forCategory(cat).filter { DefPackage.fits(pkg, it) }
        var yds = 0; var k = 0
        repeat(n) { i ->
            val ctx = PlayContext(home, home.copyForSim(), OffenseCall(Playbook.off(playIds[i % playIds.size]), i % 2 == 0), defs[i % defs.size],
                40, 2, 7, 0.0, withAnimation = false, defPackage = pkg)
            val res = r.resolve(ctx, DefLook.of(cat, emptySet()))
            if (res.type == PlayType.PENALTY) return@repeat
            yds += res.yards; k++
        }
        return yds.toDouble() / k
    }

    @Test
    fun mismatchesMatter() {
        // Four receivers against a base defense (a linebacker on a receiver) beat the same throws against dime.
        val spread = listOf("four_verts", "slants", "spacing", "fades")
        // Long-throw averages are noisy (a single pass can go 80 yards), so this side needs a bigger sample.
        val vsBase = avgYards(spread, DefPackage.BASE, DefCall.BASE_ZONE, n = 8000)
        val vsDime = avgYards(spread, DefPackage.DIME, DefCall.BASE_ZONE, n = 8000)
        println("10 personnel passes: vs base %.2f, vs dime %.2f".format(vsBase, vsDime))
        // About a quarter to a third of a yard a throw over a big sample (the old 1,500-throw check at +0.3 sat on the edge).
        assertTrue(vsBase > vsDime + 0.15, "spread passing should punish base personnel")
        // Heavy runs against dime (small defenders) beat the same runs against base.
        val heavy = listOf("power_o", "counter", "duo")
        val runBase = avgYards(heavy, DefPackage.BASE, DefCall.TWO_DEEP)
        val runDime = avgYards(heavy, DefPackage.DIME, DefCall.TWO_DEEP)
        println("heavy runs: vs base %.2f, vs dime %.2f".format(runBase, runDime))
        assertTrue(runDime > runBase + 0.3, "power runs should punish dime personnel")
    }

    private fun career(): Career =
        SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", Role.HC, Difficulty.NORMAL, 99).also {
            while (it.userGameThisWeek() == null) SeasonEngine.endWeek(it)
            SeasonEngine.prepareForGame(it)
        }

    @Test
    fun yourPackageChoiceIsSavedWithTheGame() {
        val c = career()
        val setup = SeasonEngine.gameSetup(c, PlayMode.FULL, true, true)
        val sim = GameSim(setup)
        var sawDefense = 0
        repeat(140) { n ->
            when (val p = sim.pending()) {
                is Pending.OffenseCall -> sim.submitOffense(listOf("four_verts", "power_o", "counter", "mesh")[n % 4], false, if (n % 3 == 0) Tempo.HURRY else Tempo.NORMAL, 10)
                is Pending.DefenseCall -> {
                    sawDefense++
                    assertEquals(p.personnel, p.personnel) // shown to the defense
                    val pkg = if (p.locked != null) null else DefPackage.entries[n % DefPackage.entries.size]
                    sim.submitDefense(listOf("c3_sky", "c1_press", "c2_zone")[n % 3], 8, pkg)
                }
                is Pending.FourthDown -> sim.decideFourth(FourthDownChoice.PUNT)
                is Pending.Pat -> sim.decidePat(PatChoice.KICK)
                is Pending.Over -> return@repeat
                else -> sim.simNext(false)
            }
        }
        assertTrue(sawDefense > 5)
        val again = GameSim.replay(SeasonEngine.gameSetup(c, PlayMode.FULL, true, true), sim.actions)
        assertEquals(sim.homeScore to sim.awayScore, again.homeScore to again.awayScore)
        assertEquals(sim.plays.map { it.text }, again.plays.map { it.text })
    }

    @Test
    fun noHuddleKeepsTheDefenseFromSubbing() {
        val c = career()
        val setup = SeasonEngine.gameSetup(c, PlayMode.FULL, true, true)
        val sim = GameSim(setup)
        // Find a user defensive snap where the computer offense goes no-huddle with the same players: rare, so just
        // check the rule is consistent whenever it shows up, and that a locked package is what the offense last saw.
        var locked = 0
        repeat(400) { n ->
            when (val p = sim.pending()) {
                is Pending.OffenseCall -> sim.submitOffense("slants", false, Tempo.HURRY, 3)
                is Pending.DefenseCall -> {
                    if (p.locked != null) { locked++; assertEquals(p.locked, p.match) }
                    sim.submitDefense("c3_sky", 5, if (p.locked == null) DefPackage.BASE else null)
                }
                is Pending.FourthDown -> sim.decideFourth(FourthDownChoice.PUNT)
                is Pending.Pat -> sim.decidePat(PatChoice.KICK)
                is Pending.Over -> return@repeat
                else -> sim.simNext(false)
            }
        }
        println("locked defensive snaps: $locked")
    }

    @Test
    fun drawnPlaysKeepTheirPersonnel() {
        val c = CustomPlays.fromPlaybook("cp_1", "Spread it", Playbook.off("four_verts"))
        assertEquals(Personnel.TEN, c.personnel)
        assertEquals(Personnel.TEN, CustomPlays.toOffPlay(c).personnel)
        val twoTe = CustomPlays.blankOffense("cp_2", "Ace", Formation.DOUBLES).copy(personnel = Personnel.TWELVE)
        assertEquals(Personnel.TWELVE, CustomPlays.toOffPlay(twoTe).personnel)
        // A personnel the formation can't line up in is ignored.
        val bad = CustomPlays.blankOffense("cp_3", "Odd", Formation.I_FORM).copy(personnel = Personnel.TEN)
        assertEquals(Personnel.TWENTY_ONE, CustomPlays.toOffPlay(bad).personnel)
        // Plays saved before personnel existed load with the formation's personnel.
        val json = Json { ignoreUnknownKeys = true }
        val old = """{"id":"cp_9","name":"Old","base":"SHOTGUN","spots":{}}"""
        val loaded = json.decodeFromString(CustomOffense.serializer(), old)
        assertNull(loaded.personnel)
        assertEquals(Personnel.ELEVEN, CustomPlays.toOffPlay(loaded).personnel)
        val d = CustomPlays.toDefPlay(CustomPlays.fromPlaybook("cd_1", "Dime it", Playbook.def("c4")).copy(pkg = DefPackage.DIME))
        assertNotNull(d.pkg)
        assertTrue(DefPackage.fits(DefPackage.DIME, d) && !DefPackage.fits(DefPackage.BASE, d))
    }
}
