package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.GzipHistory
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.DraftClass
import com.pocketcoach.engine.season.Honors
import com.pocketcoach.engine.season.Legacy
import com.pocketcoach.engine.season.OffseasonStep
import com.pocketcoach.engine.season.ProPlayer
import com.pocketcoach.engine.season.RecordMark
import com.pocketcoach.engine.season.RecordScope
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonHonors
import com.pocketcoach.engine.season.SeriesState
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Final QA follow-up: the save grew about 90 KB a season. Career history (season awards, followed players, record books,
 * pro careers, old drafts, rivalry series) is now written gzipped, finished careers kept only for a record book mark are
 * dropped (the book keeps the mark), and old stat-leader lists (never shown) go. Old saves with plain lists still load.
 */
class QaFinalSaveGrowthRegressionTest {
    private val plain = Json { encodeDefaults = true; allowStructuredMapKeys = true }

    /** The history lists as plain JSON, to compare what a save holds before and after packing. */
    private fun history(c: Career): List<String> = listOf(
        plain.encodeToString(ListSerializer(SeasonHonors.serializer()), Honors.state(c).seasons),
        plain.encodeToString(ListSerializer(Legacy.serializer()), Honors.state(c).legacies),
        plain.encodeToString(ListSerializer(RecordMark.serializer()), Honors.state(c).records),
        plain.encodeToString(ListSerializer(ProPlayer.serializer()), c.pros.players),
        plain.encodeToString(ListSerializer(DraftClass.serializer()), c.pros.drafts),
        plain.encodeToString(ListSerializer(SeriesState.serializer()), c.legacy.series),
    )

    private fun fixture(name: String): String = javaClass.classLoader!!.getResource("saves/$name")!!.readText()

    @Test
    fun version48PlainHistoryLoadsAndIsWrittenPackedWithNothingLost() {
        val text = fixture("v48-offseason-hc.json")
        val raw = Json.parseToJsonElement(text).jsonObject
        val rawHonors = raw["honors"]!!.jsonObject
        val c = SaveCodec.decode(text)
        assertEquals((rawHonors["seasons"] as JsonArray).size, Honors.state(c).seasons.size, "season awards")
        assertEquals((rawHonors["legacies"] as JsonArray).size, Honors.state(c).legacies.size, "followed players")
        // Conference books are filled from the school books on load (they came later), so only the original books are counted.
        assertEquals((rawHonors["records"] as JsonArray).size, Honors.state(c).records.count { !RecordMark.isConference(it.book) }, "record books")
        assertEquals((raw["pros"]!!.jsonObject["players"] as JsonArray).size, c.pros.players.size, "pro careers")
        assertEquals((raw["legacy"]!!.jsonObject["series"] as JsonArray).size, c.legacy.series.size, "rivalry series")
        assertTrue(Honors.state(c).seasons.isNotEmpty() && Honors.state(c).records.isNotEmpty() && c.pros.players.isNotEmpty() && c.legacy.series.isNotEmpty())

        val before = history(c)
        val saved = SaveCodec.encode(c)
        val obj = Json.parseToJsonElement(saved).jsonObject
        assertEquals(Career.CURRENT_SAVE_VERSION, (obj["saveVersion"] as JsonPrimitive).content.toInt())
        for (packed in listOf(obj["honors"]!!.jsonObject["seasons"], obj["honors"]!!.jsonObject["records"], obj["pros"]!!.jsonObject["players"], obj["legacy"]!!.jsonObject["series"]))
            assertTrue(packed is JsonPrimitive && packed.content.startsWith(GzipHistory.PREFIX), "history is written packed")
        assertTrue(saved.length < text.length * 0.9, "packed save is smaller (${saved.length} vs ${text.length})")

        val again = SaveCodec.decode(saved)
        assertEquals(before, history(again), "nothing in the history changes when packed and loaded")
        assertEquals(saved, SaveCodec.encode(again), "saves the same twice")
    }

    @Test
    fun aLongCareerGrowsTheSaveByFarLessEachSeason() {
        val pack = DataPackLoader.load()
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "kent-state", Role.HC, Difficulty.NO_FIRING, 4901L)
        val sizes = mutableListOf<Int>()
        repeat(4) {
            LeagueMeasure.playSeason(c)
            SeasonEngine.beginOffseason(c, null)
            var guard = 0
            while (c.offseasonStep != OffseasonStep.NONE && guard++ < 25) SeasonEngine.advanceOffseason(c)
            sizes += SaveCodec.encode(c).length
        }
        val perSeason = (sizes.last() - sizes.first()) / (sizes.size - 1)
        println("SAVE GROWTH sizes=$sizes perSeason=$perSeason")
        assertTrue(perSeason < 35_000, "save grows $perSeason bytes a season (was about 90,000)")

        val st = Honors.state(c)
        val last = c.season - 1
        // Finished careers that stay: honored ones the Ring, the Hall, the NFL board or your yearbook still need.
        for (l in st.legacies.filter { it.done && it.finalSeason < last }) assertTrue(
            l.allAmericaFirst > 0 || l.nationalAwards > 0 || l.ringOfHonor || l.hallOfFame || (l.allAmerica > 0 && c.history.any { it.teamId == l.teamId }),
            "${l.key} kept without a reason")
        // Career record marks stay in the books even when the player's followed career is gone.
        val careerMarks = st.records.filter { it.scope == RecordScope.CAREER }
        assertTrue(careerMarks.isNotEmpty())
        assertTrue(careerMarks.any { m -> st.legacies.none { it.name == m.holder && it.teamId == m.holderTeam } }, "a record holder whose followed career was dropped")
        // Only last season keeps its stat-leader list.
        assertTrue(st.seasons.filter { it.season < last }.all { it.leaders.isEmpty() })

        val before = history(c)
        assertEquals(before, history(SaveCodec.decode(SaveCodec.encode(c))), "a packed career loads back the same")
    }
}
