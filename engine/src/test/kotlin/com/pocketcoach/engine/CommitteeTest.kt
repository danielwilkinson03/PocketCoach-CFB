package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Committee
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.Postseason
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CommitteeTest {
    private val pack = DataPackLoader.load()

    private fun playWeek(c: Career) {
        if (c.userGameThisWeek() == null) { SeasonEngine.endWeek(c); return }
        SeasonEngine.prepareForGame(c)
        val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true))
        sim.simToEnd()
        SeasonEngine.finishUserGame(c, sim)
    }

    private fun toPostseason(c: Career) {
        var guard = 0
        while (c.phase != SeasonPhase.POSTSEASON && c.phase != SeasonPhase.REVIEW && guard++ < 40) playWeek(c)
    }

    @Test
    fun rankingsComeOutEveryTuesdayFromNovemberAndOnSelectionSunday() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "ohio-state", Role.HC, Difficulty.NORMAL, 11)
        var guard = 0
        while (c.week < Committee.firstReleaseWeek(c) && guard++ < 30) {
            assertNull(Committee.latest(c), "no committee ranking before November (week ${c.week})")
            playWeek(c)
        }
        assertNull(Committee.latest(c))
        playWeek(c)
        assertEquals(1, Committee.releases(c).size)
        toPostseason(c)
        val rel = Committee.releases(c)
        assertEquals(Committee.WEEKLY_RELEASES + 1, rel.size, rel.joinToString { it.label })
        if (c.season == 2026) {
            assertEquals("Tue, Nov 3", rel.first().label)
            assertEquals("Tue, Dec 1", rel[Committee.WEEKLY_RELEASES - 1].label)
            assertEquals("Selection Sunday, Dec 6", rel.last().label)
        }
        assertTrue(rel.last().final && rel.dropLast(1).none { it.final })
        for (r in rel) {
            assertEquals(25, r.entries.size)
            assertEquals(25, r.entries.map { it.teamId }.toSet().size)
            assertEquals((1..25).toList(), r.entries.map { it.rank })
            // The last two releases keep their written reasons; older ones keep only the ranking (smaller saves).
            if (r.number >= rel.size - 1) {
                r.entries.forEach { e -> assertTrue(e.reason.length in 10..220, "${e.teamId}: '${e.reason}'") }
                assertTrue(r.chair.isNotEmpty())
            } else assertTrue(r.entries.all { it.reason.isEmpty() })
            assertEquals(Postseason.playoffSize(c), r.field.size)
            assertEquals(r.field.size, r.bids.size)
        }
        // Movement is measured against the previous release.
        val second = rel[1]
        second.entries.forEach { e -> assertEquals(rel[0].entries.firstOrNull { it.teamId == e.teamId }?.rank ?: 0, e.prev) }
    }

    @Test
    fun theFinalRankingPicksTheFieldUnderTheRealRules() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "georgia", Role.HC, Difficulty.NORMAL, 5)
        toPostseason(c)
        val final = Committee.latest(c)!!
        assertTrue(final.final)
        assertEquals(final.field, c.playoffSeeds, "the playoff is seeded straight from the final ranking")
        val p4Champs = c.teams.filter { it.confChampion && c.info(it.id).conference in Postseason.POWER4 }.map { it.id }
        assertEquals(4, p4Champs.size)
        assertTrue(c.playoffSeeds.containsAll(p4Champs), "every Power 4 champion is in")
        assertTrue(c.playoffSeeds.any { c.info(it).conference !in Postseason.POWER4 && c.info(it).conference != "Independent" }, "a Group of 6 team is in")
        // Seeds follow the ranking: any ranked team in the field sits in ranking order.
        val ranks = c.playoffSeeds.map { id -> final.entries.firstOrNull { it.teamId == id }?.rank ?: 99 }
        assertEquals(ranks.sorted(), ranks)
        // Every at-large team is ranked ahead of every team left out.
        val lastAtLarge = final.field.indices.filter { final.bids[it].isEmpty() }.maxOfOrNull { ranks[it] } ?: 0
        final.out.forEach { id -> assertTrue((final.entries.firstOrNull { it.teamId == id }?.rank ?: 99) > lastAtLarge) }
        // After the season only the Selection Sunday ranking is kept.
        var guard = 0
        while (c.phase != SeasonPhase.REVIEW && guard++ < 10) playWeek(c)
        SeasonEngine.reviewSeason(c)
        assertEquals(listOf(final.number), Committee.releases(c).map { it.number })
    }

    @Test
    fun headToHeadKeepsAWinnerAheadOfAComparableTeam() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", Role.HC, Difficulty.NORMAL, 3)
        toPostseason(c)
        // Across every release: a team directly behind a team it beat, with no more losses, is a rare exception
        // (only when the résumé gap is large). Count them and keep them rare.
        var flips = 0
        var pairs = 0
        for (r in Committee.releases(c)) {
            // Judge each release on the games played by then.
            val played = c.schedule.filter { it.played && it.week <= r.week && !it.label.startsWith("Playoff") }
            fun losses(id: String) = played.count { it.involves(id) && it.winnerId() != id }
            r.entries.zipWithNext().forEach { (a, b) ->
                val bBeatA = played.any { it.involves(a.teamId) && it.involves(b.teamId) && it.winnerId() == b.teamId }
                val aBeatB = played.any { it.involves(a.teamId) && it.involves(b.teamId) && it.winnerId() == a.teamId }
                if (bBeatA && !aBeatB) {
                    pairs++
                    if (losses(b.teamId) <= losses(a.teamId)) { flips++; println("  ${r.label}: ${a.rank} ${a.teamId} above ${b.teamId}") }
                }
            }
        }
        println("head-to-head: $flips of $pairs")
        assertTrue(flips <= 2, "head-to-head ignored $flips times of $pairs")
    }

    @Test
    fun committeeRankingsSurviveSavingAndOldSavesLoad() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "oregon", Role.HC, Difficulty.NORMAL, 9)
        var guard = 0
        while (Committee.latest(c) == null && guard++ < 30) playWeek(c)
        val back = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(Committee.latest(c)!!.entries.map { it.teamId + it.reason }, Committee.latest(back)!!.entries.map { it.teamId + it.reason })
        assertTrue(back.committee.unseen)

        // A version 22 save (the version just before the committee): same career, no "committee" field.
        val v15 = kotlinx.serialization.json.Json.parseToJsonElement(SaveCodec.encode(c)).let { el ->
            val o = el as kotlinx.serialization.json.JsonObject
            kotlinx.serialization.json.JsonObject(o - "committee" + ("saveVersion" to kotlinx.serialization.json.JsonPrimitive(22)))
        }.toString()
        val mid = SaveCodec.decode(v15)
        assertEquals(Career.CURRENT_SAVE_VERSION, mid.saveVersion)
        assertTrue(mid.committee.releases.isEmpty())
        playWeek(mid)
        assertEquals(1, Committee.releases(mid).size, "picks up at the next release week")

        // A version 12 save (before the committee) loads and gets rankings for the rest of its season.
        val text = javaClass.classLoader!!.getResource("saves/v12-before-roster-ageing.json")!!.readText()
        assertTrue(text.contains("\"saveVersion\":12"))
        val old = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, old.saveVersion)
        assertTrue(old.committee.releases.isEmpty())
        val startWeek = old.week
        toPostseason(old)
        val rel = Committee.releases(old)
        assertNotNull(rel.lastOrNull { it.final }, "Selection Sunday happens")
        assertEquals(rel.last().field, old.playoffSeeds)
        if (startWeek <= Committee.firstReleaseWeek(old)) assertEquals(Committee.WEEKLY_RELEASES + 1, rel.size)
    }
}
