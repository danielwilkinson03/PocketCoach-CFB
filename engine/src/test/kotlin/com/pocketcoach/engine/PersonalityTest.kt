package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Morale
import com.pocketcoach.engine.model.Personality
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.model.personality
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Development
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.Media
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.Captains
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Player personalities: fixed per player, spread realistically, modest effects. */
class PersonalityTest {
    private val pack = DataPackLoader.load()
    private fun career() = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", Role.HC, Difficulty.NORMAL, 42)

    @Test
    fun personalityIsFixedAndSurvivesSaving() {
        val c = career()
        val before = c.roster.associate { it.id to it.personality }
        val back = SaveCodec.decode(SaveCodec.encode(c))
        back.roster.forEach { assertEquals(before[it.id], it.personality) }
        // Same name and home state, same personality (a recruit keeps his after signing).
        val p = c.roster.first()
        assertEquals(p.personality, p.copy(id = 9_999, jersey = 1).personality)
    }

    @Test
    fun mixLooksLikeARealLockerRoom() {
        val all = DataPackLoader.rosters().values.flatten().map { Personality.of(it.f, it.l, it.st) }
        assertTrue(all.size > 5_000, "players: ${all.size}")
        val share = Personality.entries.associateWith { pp -> all.count { it == pp } * 100.0 / all.size }
        share.forEach { (pp, s) -> assertTrue(kotlin.math.abs(s - pp.weight) < 4.0, "$pp is $s% (aimed for ${pp.weight}%)") }
    }

    @Test
    fun filmJunkiesGrowFasterThanCoasters() {
        val p = career().roster.first { it.potential > it.overall + 5 }
        fun chance(pp: Personality): Double {
            val q = generateSequence(0) { it + 1 }.map { p.copy(lastName = p.lastName + it) }.first { it.personality == pp }
            return Development.weeklyChance(q, 1.0)
        }
        assertTrue(chance(Personality.FILM_JUNKIE) > chance(Personality.STEADY))
        assertTrue(chance(Personality.STEADY) > chance(Personality.COASTER))
        assertTrue(chance(Personality.FILM_JUNKIE) / chance(Personality.STEADY) < 1.2, "modest effect")
    }

    @Test
    fun teamFirstShrugsOffCriticismAndHotheadFiresBack() {
        val c = career()
        val base = c.roster.first()
        fun withPersonality(pp: Personality) = generateSequence(0) { it + 1 }.map { base.copy(lastName = base.lastName + it) }.first { it.personality == pp }
        val tf = withPersonality(Personality.TEAM_FIRST)
        val hh = withPersonality(Personality.HOTHEAD).copy(id = base.id + 100_000)
        c.roster = (c.roster.drop(1) + tf + hh).toMutableList()
        c.chemistry = 60
        Media.pressMorale(c, tf.id, -1)
        assertEquals(Morale.NEUTRAL, c.roster.first { it.id == tf.id }.morale)
        assertEquals(60, c.chemistry)
        Media.pressMorale(c, hh.id, -1)
        assertEquals(Morale.UPSET, c.roster.first { it.id == hh.id }.morale)
        assertEquals(58, c.chemistry)
    }

    @Test
    fun leadersAreLikelierCaptains() {
        val p = career().roster.first()
        fun withPersonality(pp: Personality) = generateSequence(0) { it + 1 }.map { p.copy(lastName = p.lastName + it) }.first { it.personality == pp }
        val diff = Captains.leadership(withPersonality(Personality.LEADER)) - Captains.leadership(withPersonality(Personality.STEADY))
        assertTrue(diff in 1..10, "leaders get up to 10 more leadership: $diff")
    }
}
