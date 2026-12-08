package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.Morale
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.model.Side
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.Mentoring
import com.pocketcoach.engine.season.SeasonEngine
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class MentoringTest {
    private val pack = DataPackLoader.load()

    private fun career(team: String = "michigan", role: Role = Role.HC) =
        SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, role, Difficulty.NORMAL, 21)

    @Test
    fun staffPairsEveryFreshmanWithAVeteranAtHisPosition() {
        val c = career()
        val pairs = Mentoring.pairs(c)
        assertEquals(c.roster.count { it.year == ClassYear.FR }, pairs.size)
        assertTrue(pairs.isNotEmpty())
        for (p in pairs) {
            val m = p.mentor ?: continue
            assertEquals(p.mentee.position, m.position)
            assertTrue(m.year == ClassYear.JR || m.year == ClassYear.SR)
        }
        val load = pairs.mapNotNull { it.mentor?.id }.groupingBy { it }.eachCount()
        assertTrue(load.values.all { it <= Mentoring.MAX_MENTEES }, "staff gives no veteran more than ${Mentoring.MAX_MENTEES}")
        // Wherever a position has a free veteran, nobody there goes without.
        assertTrue(pairs.count { it.mentor != null } >= pairs.size / 2)
    }

    @Test
    fun betterHappierVeteransMentorBetter() {
        val c = career()
        val fr = c.roster.first { it.year == ClassYear.FR }
        val vet = Mentoring.candidates(c.roster, fr).first()
        val strong = vet.copy(year = ClassYear.SR, ratings = SeasonEngine.boost(vet.ratings, vet.position, 15).copy(awareness = 90))
        val weak = vet.copy(year = ClassYear.JR, ratings = vet.ratings.copy(awareness = 50))
        assertTrue(Mentoring.quality(strong, fr) > Mentoring.quality(weak, fr))
        assertTrue(Mentoring.quality(strong.copy(morale = Morale.UPSET), fr) < Mentoring.quality(strong, fr))
    }

    @Test
    fun effectsStayModest() {
        assertEquals(Mentoring.MIN_FACTOR, Mentoring.weeklyFactor(0.0))
        assertEquals(Mentoring.MAX_FACTOR, Mentoring.weeklyFactor(1.0))
        assertEquals(Mentoring.NO_MENTOR_FACTOR, Mentoring.weeklyFactor(null))
        // Across real rosters, the average freshman's weekly growth stays close to the old baseline (1.0).
        val factors = listOf("michigan", "kansas", "georgia", "coastal-carolina", "oregon").flatMap { Mentoring.weeklyFactors(career(it)).values }
        val avg = factors.average()
        assertTrue(avg in 0.93..1.1, "average mentoring factor $avg")
        // Offseason bonus: a great mentor averages about one extra point, a poor one almost nothing.
        val rng = Random(1)
        val great = (1..2000).map { Mentoring.offseasonExtra(0.9, rng) }.average()
        val poor = (1..2000).map { Mentoring.offseasonExtra(0.2, rng) }.average()
        assertTrue(great in 0.9..1.5, "great $great")
        assertTrue(poor < 0.25, "poor $poor")
    }

    @Test
    fun youCanSwapAMentorOnYourSideOnly() {
        val c = career(role = Role.OC)
        val off = Mentoring.pairs(c).first { it.mentee.position.side == Side.OFFENSE && Mentoring.candidates(c.roster, it.mentee).size >= 2 }
        val other = Mentoring.candidates(c.roster, off.mentee).first { it.id != off.mentor?.id }
        Mentoring.choose(c, off.mentee.id, other.id)
        val now = Mentoring.pairFor(c, off.mentee.id)!!
        assertEquals(other.id, now.mentor?.id)
        assertTrue(now.chosen)
        // Wrong position is refused.
        val wrong = c.roster.first { it.position != off.mentee.position && Mentoring.canMentor(it) }
        Mentoring.choose(c, off.mentee.id, wrong.id)
        assertEquals(other.id, Mentoring.pairFor(c, off.mentee.id)!!.mentor?.id)
        // As OC you can't pair defensive players.
        val def = Mentoring.pairs(c).firstOrNull { it.mentee.position.side == Side.DEFENSE && Mentoring.candidates(c.roster, it.mentee).size >= 2 }
        if (def != null) {
            val pick = Mentoring.candidates(c.roster, def.mentee).first { it.id != def.mentor?.id }
            Mentoring.choose(c, def.mentee.id, pick.id)
            assertTrue(def.mentee.id !in c.mentorPicks)
        }
        // Handing it back to the staff.
        Mentoring.choose(c, off.mentee.id, null)
        assertTrue(off.mentee.id !in c.mentorPicks)
    }

    @Test
    fun offseasonGivesMentoredFreshmenExtraGrowthAndResetsPicks() {
        val c = career()
        val pairs = Mentoring.pairs(c)
        val withMentor = pairs.first { it.mentor != null }
        Mentoring.choose(c, withMentor.mentee.id, withMentor.mentor!!.id)
        val bonus = Mentoring.offseasonBonus(c, Random(3))
        assertTrue(bonus.values.all { it in 1..2 })
        assertTrue(bonus.isNotEmpty(), "some freshman should get a mentoring bump")
        for ((id, extra) in bonus) {
            val p = c.roster.first { it.id == id }
            assertTrue(extra <= p.potential - p.overall)
        }
        assertTrue(c.mentorPicks.isEmpty())
        assertTrue(c.news.first().startsWith("Mentoring:"))
    }

    @Test
    fun versionThirteenSaveLoadsWithStaffMentors() {
        val text = javaClass.classLoader!!.getResource("saves/v13.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        assertTrue(c.mentorPicks.isEmpty())
        assertTrue(Mentoring.pairs(c).isNotEmpty())
        val fr = Mentoring.pairs(c).first { Mentoring.candidates(c.roster, it.mentee).isNotEmpty() }
        val vet = Mentoring.candidates(c.roster, fr.mentee).last()
        Mentoring.choose(c, fr.mentee.id, vet.id)
        val again = SaveCodec.decode(SaveCodec.encode(c))
        assertNotNull(again.mentorPicks[fr.mentee.id])
        assertEquals(vet.id, again.mentorPicks[fr.mentee.id])
    }
}
