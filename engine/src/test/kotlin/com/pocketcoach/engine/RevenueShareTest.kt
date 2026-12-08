package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.Morale
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.PayStatus
import com.pocketcoach.engine.season.RaiseRequest
import com.pocketcoach.engine.season.RecruitAction
import com.pocketcoach.engine.season.Recruiting
import com.pocketcoach.engine.season.RevenueShare
import com.pocketcoach.engine.season.SeasonEngine
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RevenueShareTest {
    private val pack = DataPackLoader.load()

    private fun career(team: String, role: Role = Role.HC, seed: Long = 5) =
        SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, team, role, Difficulty.NORMAL, seed)

    @Test
    fun capFollowsTheRealSettlement() {
        assertEquals(20_500, RevenueShare.capK(2025))
        assertEquals(21_320, RevenueShare.capK(2026)) // +4%
        assertTrue(RevenueShare.capK(2030) > RevenueShare.capK(2029))
    }

    @Test
    fun bigSchoolsSpendNearTheCapSmallSchoolsFarLessAcademiesNothing() {
        val bama = RevenueShare.budgetK(career("alabama"))
        val kansas = RevenueShare.budgetK(career("kansas"))
        val akron = RevenueShare.budgetK(career("akron"))
        assertTrue(bama in 15_000..16_500, "Alabama football budget $bama")
        assertTrue(kansas in 13_000..16_000, "Kansas $kansas")
        assertTrue(akron in 2_000..5_000, "Akron $akron")
        assertEquals(0, RevenueShare.budgetK(career("army")))
        for (t in pack.teams) {
            val c = career(t.id)
            assertTrue(RevenueShare.spentK(c) <= RevenueShare.budgetK(c), "${t.id} starts over budget")
            assertTrue(RevenueShare.nextRoomK(c) >= 0, "${t.id} next-year room ${RevenueShare.nextRoomK(c)}")
        }
    }

    @Test
    fun payChangesStayUnderTheBudgetAndCutsHurtMorale() {
        val c = career("georgia")
        val star = c.roster.maxBy { RevenueShare.payOf(c, it.id) }
        val pay = RevenueShare.payOf(c, star.id)
        val tooMuch = pay + RevenueShare.roomK(c) + 100
        assertTrue(RevenueShare.setPay(c, star.id, tooMuch).startsWith("Not enough room"))
        assertEquals(pay, RevenueShare.payOf(c, star.id))
        RevenueShare.setPay(c, star.id, pay / 3)
        assertTrue(c.roster.first { it.id == star.id }.morale != Morale.HAPPY)
        assertEquals(PayStatus.UNDERPAID, RevenueShare.status(c, c.roster.first { it.id == star.id }))
        assertTrue(RevenueShare.spentK(c) <= RevenueShare.budgetK(c))
    }

    @Test
    fun underpaidStarsAreMoreLikelyToTransfer() {
        val c = career("iowa")
        val star = c.roster.filter { it.year != ClassYear.SR }.maxBy { it.overall }
        val fair = RevenueShare.transferRisk(c, star)
        RevenueShare.setPay(c, star.id, 0)
        val unpaid = RevenueShare.transferRisk(c, c.roster.first { it.id == star.id })
        assertTrue(unpaid >= fair + 25, "risk fair $fair unpaid $unpaid")
    }

    @Test
    fun offersSplitIntoSchoolPayAndNilGoCapsBoosterMoney() {
        val c = career("ohio-state")
        val st = Recruiting.state(c)
        st.staffHandlesRecruiting = false
        st.hoursLeft = 500
        val p = st.prospects.first { it.stars == 5 && it.committedTo == null && c.userTeamId !in it.offers }
        val limit = RevenueShare.nilGoLimitK(c, p)
        // Too much booster money: NIL Go refuses.
        val msg = Recruiting.act(c, p, RecruitAction.OFFER, limit + 50, revOfferK = 0)
        assertTrue(msg.startsWith("NIL Go") || msg.startsWith("Not enough NIL"), msg)
        // School pay over next season's room is refused too.
        val room = RevenueShare.nextRoomK(c)
        assertTrue(Recruiting.act(c, p, RecruitAction.OFFER, 0, revOfferK = room + 1).startsWith("Not enough revenue-share room"))
        // A legal split counts against next season's room.
        Recruiting.act(c, p, RecruitAction.OFFER, 0, revOfferK = 600)
        assertEquals(600, p.userRev)
        assertEquals(room - 600, RevenueShare.nextRoomK(c))
        // The staff split fits both limits.
        val q = st.prospects.first { it.stars >= 4 && it.committedTo == null && c.userTeamId !in it.offers }
        val (rev, nil) = Recruiting.suggestedSplit(c, q, Recruiting.suggestedNil(q))
        assertTrue(nil <= RevenueShare.nilGoLimitK(c, q) && rev <= RevenueShare.nextRoomK(c))
    }

    @Test
    fun recruitsJoinWithTheirPayAndRaisesComeFromNextSeason() {
        val c = career("texas")
        val st = Recruiting.state(c)
        st.staffHandlesRecruiting = false
        st.hoursLeft = 500
        val p = st.prospects.first { it.committedTo == null && c.userTeamId !in it.offers }
        Recruiting.act(c, p, RecruitAction.OFFER, 0, revOfferK = 400)
        p.committedTo = c.userTeamId
        p.signed = true
        // A raise for a returning player is paid from next season's revenue share.
        val vet = c.roster.first { it.year == ClassYear.JR }
        val before = RevenueShare.payOf(c, vet.id)
        val r = RaiseRequest(vet.id, 100)
        st.raises += r
        assertEquals(null, Recruiting.answerRaise(c, r, true))
        assertEquals(before + 100, RevenueShare.state(c).nextPay[vet.id])
        SeasonEngine.advanceRoster(c, kotlin.random.Random(1))
        val joined = c.roster.first { it.name == p.name && it.position == p.position && it.year == ClassYear.FR }
        assertEquals(400, RevenueShare.payOf(c, joined.id))
        assertEquals(before + 100, RevenueShare.payOf(c, vet.id))
        assertTrue(RevenueShare.state(c).pay.keys.all { id -> c.roster.any { it.id == id } }, "no pay for players who left")
    }

    @Test
    fun olderSaveGetsAPayroll() {
        val text = javaClass.classLoader!!.getResource("saves/v13.json")!!.readText()
        assertTrue(text.contains("\"saveVersion\": 13") || text.contains("\"saveVersion\":13"))
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        assertTrue(RevenueShare.spentK(c) > 0 && RevenueShare.spentK(c) <= RevenueShare.budgetK(c))
        val again = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(RevenueShare.spentK(c), RevenueShare.spentK(again))
    }

    /** Writes the v13 fixture (run once with WRITE_V13_FIXTURE=1; the payroll fields are stripped afterwards). */
    @Test
    fun writeFixture() {
        if (System.getenv("WRITE_V13_FIXTURE") != "1") return
        val c = career("michigan", Role.OC, 13)
        repeat(3) { SeasonEngine.endWeek(c) }
        File("/tmp/v13-raw.json").writeText(SaveCodec.encode(c))
    }
}
