package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.model.Side
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.LandingChance
import com.pocketcoach.engine.season.Recruiting
import com.pocketcoach.engine.season.RecruitTargets
import com.pocketcoach.engine.season.RecruitingTrail
import com.pocketcoach.engine.season.SeasonEngine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The Recommended recruits page: realistic targets ranked by your chance and your needs. */
class RecruitTargetsTest {
    private val pack = DataPackLoader.load()
    private fun career(team: String, role: Role = Role.HC) = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, role, Difficulty.NORMAL, 5)

    @Test
    fun recommendsOpenRecruitsWithReasons() {
        val c = career("texas")
        val list = RecruitTargets.recommend(c)
        assertTrue(list.size in 10..RecruitTargets.MAX_SHOWN, "a useful list: ${list.size}")
        assertTrue(list.all { it.prospect.committedTo == null && !it.prospect.signed })
        assertTrue(list.all { it.reasons.isNotEmpty() })
        assertTrue(list.zipWithNext().all { (a, b) -> a.score >= b.score }, "best first")
        assertTrue(list.any { it.chance == LandingChance.STRONG || it.chance == LandingChance.GOOD }, "some realistic targets")
    }

    @Test
    fun pipelineStatesShowUpMore() {
        val c = career("ohio-state")
        val list = RecruitTargets.recommend(c)
        val inPipeline = list.count { RecruitingTrail.pipeline(c, it.prospect.state) >= 15 || it.prospect.state == c.userTeam.state }
        val pool = Recruiting.state(c).prospects.filter { it.committedTo == null && !it.transfer }
        val poolShare = pool.count { RecruitingTrail.pipeline(c, it.state) >= 15 || it.state == c.userTeam.state }.toDouble() / pool.size
        assertTrue(inPipeline.toDouble() / list.size > poolShare, "pipeline and home-state kids are favored: ${inPipeline}/${list.size} vs pool $poolShare")
    }

    @Test
    fun smallSchoolsGetFewerFiveStars() {
        val big = RecruitTargets.recommend(career("georgia")).count { it.prospect.stars >= 4 }
        val small = RecruitTargets.recommend(career("kent-state")).count { it.prospect.stars >= 4 }
        assertTrue(small < big, "a smaller program is steered toward recruits it can land: $small vs $big")
    }

    @Test
    fun coordinatorsOnlySeeTheirSide() {
        val c = career("texas", Role.OC)
        assertTrue(RecruitTargets.recommend(c).all { it.prospect.position.side == Side.OFFENSE })
    }

    @Test
    fun committedRecruitsDropOff() {
        val c = career("texas")
        val first = RecruitTargets.recommend(c).first().prospect
        first.committedTo = "georgia"
        assertTrue(RecruitTargets.recommend(c).none { it.prospect.id == first.id })
        assertEquals(LandingChance.LONG_SHOT, RecruitTargets.chanceFor(10))
    }
}
