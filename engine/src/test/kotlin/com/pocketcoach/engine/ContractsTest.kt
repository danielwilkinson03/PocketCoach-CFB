package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Ask
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Contracts
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.JobOffer
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ContractsTest {
    private val pack = DataPackLoader.load()

    private fun career(team: String, role: Role, seed: Long = 5, difficulty: Difficulty = Difficulty.NORMAL) =
        SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, role, difficulty, seed)

    private fun playSeason(c: Career) {
        var guard = 0
        while (c.phase != SeasonPhase.REVIEW && guard++ < 60) {
            if (c.userGameThisWeek() == null) {
                if (c.phase == SeasonPhase.POSTSEASON && c.champion != null) break
                SeasonEngine.endWeek(c); continue
            }
            SeasonEngine.prepareForGame(c)
            val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true))
            sim.simToEnd()
            SeasonEngine.finishUserGame(c, sim)
        }
        SeasonEngine.reviewSeason(c)
    }

    @Test
    fun salariesFollowTheRealMarket() {
        val bigHc = Contracts.contract(career("georgia", Role.HC))
        assertTrue(bigHc.salaryK in 8_000..14_000, "Georgia head coach ${bigHc.salaryK}")
        assertTrue(bigHc.years >= 5, "big head coaching deals are long")
        val midHc = Contracts.contract(career("kansas", Role.HC))
        assertTrue(midHc.salaryK in 3_000..7_000, "Kansas head coach ${midHc.salaryK}")
        val g5Hc = Contracts.contract(career("coastal-carolina", Role.HC))
        assertTrue(g5Hc.salaryK in 600..2_500, "Coastal head coach ${g5Hc.salaryK}")
        val g5Dc = Contracts.contract(SeasonEngine.newCareer(pack, CareerMode.CAREER, "umass", Role.DC, Difficulty.NORMAL, 5))
        assertTrue(g5Dc.salaryK in 150..600, "UMass coordinator ${g5Dc.salaryK}")
        assertTrue(g5Dc.years in 2..3, "coordinator deals are short")
        val bigOc = Contracts.contract(career("georgia", Role.OC))
        assertTrue(bigOc.salaryK in 1_500..3_500 && bigOc.salaryK < bigHc.salaryK, "Georgia OC ${bigOc.salaryK}")
    }

    @Test
    fun aSeasonPaysTheSalaryAndTakesAYearOff() {
        val c = career("kansas", Role.HC)
        val k = Contracts.contract(c)
        val years = k.yearsLeft
        val salary = k.salaryK
        playSeason(c)
        assertTrue(c.contracts.earningsK >= salary, "paid for the season")
        val after = Contracts.contract(c)
        assertEquals(years - 1, after.yearsLeft)
    }

    @Test
    fun firedCoachCollectsTheGuaranteedMoney() {
        val c = career("kansas", Role.HC)
        val k = Contracts.contract(c)
        c.fired = true
        val expected = (k.salaryK * (k.yearsLeft - 1) * k.guarantee).toInt()
        Contracts.closeSeason(c, 20)
        assertTrue(c.contracts.lastPayoutK >= expected - 1, "payout ${c.contracts.lastPayoutK} vs $expected")
        assertEquals(k.salaryK + c.contracts.lastPayoutK, c.contracts.earningsK)
    }

    @Test
    fun expiredDealWithAHotSeatIsNotRenewed() {
        val c = career("kansas", Role.HC)
        Contracts.contract(c).yearsLeft = 1
        c.hotSeat = 80
        Contracts.closeSeason(c, 30)
        assertTrue(c.fired)
        assertTrue(c.contracts.notRenewed)
        assertEquals(0, c.contracts.lastPayoutK, "no buyout when a deal simply ends")
    }

    @Test
    fun strongSeasonBringsARaiseAndStayingSignsIt() {
        val c = career("kansas", Role.HC)
        val k = Contracts.contract(c)
        val before = k.salaryK
        c.hotSeat = 10
        Contracts.closeSeason(c, 85)
        c.offers.clear()
        Contracts.offerExtension(c, 85)
        val ext = assertNotNull(c.contracts.extension)
        assertTrue(ext.salaryK > before, "a raise: ${ext.salaryK} vs $before")
        Contracts.stay(c, signExtension = true)
        assertEquals(ext.salaryK, k.salaryK)
        assertEquals(ext.years, k.yearsLeft)
        assertEquals(1, k.extensions)
        assertNull(c.contracts.extension)
    }

    @Test
    fun yourSchoolCountersABiggerOffer() {
        val c = career("kansas", Role.HC)
        c.hotSeat = 10
        Contracts.closeSeason(c, 60)
        val offer = JobOffer("georgia", Role.HC, "test")
        c.offers = mutableListOf(offer)
        val theirs = Contracts.terms(c, offer)
        Contracts.offerExtension(c, 60)
        val ext = assertNotNull(c.contracts.extension)
        assertTrue(c.contracts.extensionNote.contains("Georgia"), c.contracts.extensionNote)
        assertTrue(ext.salaryK >= theirs.salaryK * 0.9, "counter ${ext.salaryK} vs offer ${theirs.salaryK}")
    }

    @Test
    fun negotiatingIsOneTryAndNeverMakesTheOfferWorse() {
        for (seed in 1L..12L) {
            val c = career("coastal-carolina", Role.HC, seed)
            c.reputation = 70
            val offer = JobOffer("kansas", Role.HC, "test")
            c.offers = mutableListOf(offer)
            val start = Contracts.terms(c, offer)
            val result = Contracts.negotiate(c, offer, Ask.MONEY)
            assertTrue(result.isNotEmpty())
            val now = offer.terms!!
            assertTrue(now.salaryK >= start.salaryK && now.years >= start.years)
            assertEquals(result, Contracts.negotiate(c, offer, Ask.BOTH), "one try per offer")
            assertEquals(now.salaryK, offer.terms!!.salaryK)
        }
    }

    @Test
    fun steppingUpTheNewSchoolPaysYourBuyout() {
        val c = career("kansas", Role.HC)
        val before = c.contracts.earningsK
        val offer = JobOffer("georgia", Role.HC, "test")
        assertTrue(Contracts.newSchoolPaysBuyout(c, offer))
        Contracts.takeJob(c, offer)
        assertEquals(before, c.contracts.earningsK, "Georgia paid it")
        assertEquals("georgia", Contracts.contract(c).teamId)
        // Taking a smaller job means paying your own way out.
        val d = career("georgia", Role.HC)
        d.contracts.earningsK = 50_000
        val down = JobOffer("umass", Role.HC, "test")
        val owed = Contracts.leaveBuyoutK(Contracts.contract(d))
        Contracts.takeJob(d, down)
        assertEquals(50_000 - owed, d.contracts.earningsK)
    }

    @Test
    fun fullOffseasonMovesTheContractToTheNewJob() {
        val c = career("kansas", Role.HC)
        playSeason(c)
        // Only a real offer (not an interview you haven't won) can be taken.
        val offer = c.offers.firstOrNull { it.status == com.pocketcoach.engine.season.OfferStatus.OFFERED } ?: JobOffer("georgia", Role.HC, "test").also { c.offers.add(it) }
        val terms = Contracts.terms(c, offer)
        SeasonEngine.runOffseason(c, offer)
        val k = Contracts.contract(c)
        assertEquals(c.userTeamId, k.teamId)
        assertEquals(terms.salaryK, k.salaryK)
        assertEquals(terms.years, k.yearsLeft)
    }

    @Test
    fun versionTwelveSaveGetsAContract() {
        val text = javaClass.classLoader!!.getResource("saves/v12-before-roster-ageing.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertTrue(Career.CURRENT_SAVE_VERSION >= 13)
        assertNull(c.contracts.current)
        val k = Contracts.contract(c)
        assertEquals(c.userTeamId, k.teamId)
        assertEquals(c.role, k.role)
        assertTrue(k.yearsLeft >= 2 && k.salaryK > 0)
        // Survives a save round trip.
        val again = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(k.salaryK, again.contracts.current!!.salaryK)
    }
}
