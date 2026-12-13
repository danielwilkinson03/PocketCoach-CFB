package com.pocketcoach.engine.save

import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.PositionCoaches
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Saves are JSON with a "saveVersion" number. When the format changes:
 * 1. bump [Career.CURRENT_SAVE_VERSION],
 * 2. add a step to [migrations] that upgrades the old JSON by one version,
 * 3. add an old save file to engine/src/test/resources/saves/ and a test that loads it.
 */
object SaveCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        allowStructuredMapKeys = true
    }

    /** Each entry upgrades a save from version (index + 1) to (index + 2). */
    private val migrations: List<(JsonObject) -> JsonObject> = listOf(
        // 1 -> 2: real data pack (team ratings, venues, real rosters), recruiting, portal and NIL, coaching staff,
        // offseason steps and games in progress. Every new field has a
        // default that keeps an old save playing exactly as before (12-week season, generated teams).
        { it },
        // 2 -> 3: facility upgrades. Facilities are built from the school's data pack grade on first use.
        { it },
        // 3 -> 4: news section (stories, poll movement, preview-show pick records). Starts empty.
        { it },
        // 4 -> 5: opponents learn your tendencies. New fields (userFilm, liveGame.scouting) default to off/empty,
        // so a game in progress from version 4 or older replays exactly as it was played.
        { it },
        // 5 -> 6: press conferences and player storylines ("media"); the default is an empty media state.
        { it },
        // 6 -> 7: NFL draft and pro careers (Career.pros), the DRAFT offseason step, alumni coaches and donors.
        // New fields all have defaults; the school's NFL history is filled in at the next offseason.
        { it },
        // 7 -> 8: rivalry series, trophies, win streaks and program history (Career.legacy). Built from the
        // data pack the first time the save is used, counting games already played this season.
        { it },
        // 8 -> 9: personal call sheet, saved practice plans and sim-ahead stop settings. All have defaults
        // (empty sheet, no saved plans, every stop on), so nothing in the old JSON needs changing.
        { it },
        // 9 -> 10: custom playbook (plays drawn in the play editor). Defaults to empty.
        { it },
        // 10 -> 11: instant replay and highlights (starred plays, national Top 5). New fields default to empty;
        // a game saved mid-game keeps replaying with its original dice (LiveGameLog.separateAnimRng = false).
        { it },
        // 11 -> 12: awards, record books, Rings of Honor and the Hall of Fame ("honors" starts empty; the season in
        // progress fills in the user's games from here on and simulates box scores for the rest).
        { it },
        // 12 -> 13: coach contracts (salary, years, buyouts, extensions). "contracts" starts empty and the current
        // job's contract is built from the school and your reputation the first time it's used.
        { it },
        // 13 -> 14: big-game atmosphere (homecoming, color-outs, the pregame show's campus each week). Starts empty
        // and is filled in the first time a week is looked at.
        { it },
        // 14 -> 15: early enrollees. A save made between the early signing period and national signing day marks its
        // signed high school recruits as December signees, so the ones who planned to enroll early join spring practice.
        ::markDecemberSignees,
        // 15 -> 16: computer teams keep real rosters that their signing classes and transfers join (Career.league).
        // Empty in old saves: it is built the first time it is needed from the same rosters the old rules made,
        // so every computer team looks exactly as it did before the update.
        { it },
        // 16 -> 17: weekly film grades for your players ("film" starts empty and fills in from the next game).
        { it },
        // 17 -> 18: recruiting calendar, official visits picked by game, in-home visits, summer camps, state and
        // high-school pipelines ("trail", built from the data pack on first use; new prospect fields default to none).
        { it },
        // 18 -> 19: retirement (farewell season, the career yearbook) and each season's final rank in the history.
        // All new fields default to "not retiring"; older seasons show no rank.
        { it },
        // 19 -> 20: rivalry week buildup (your hate-week approach for the rivalry game). Defaults to no pick.
        { it },
        // 20 -> 21: coaching tree (Career.tree starts empty; Coach.since/treeId default to 0, meaning "already on
        // staff before the tree existed", so current coordinators join the tree when they leave).
        { it },
        // 21 -> 22: injury types, concussions, knocks (Player.injuryType/concussions/knock) and this week's
        // play-or-sit calls (WeekPrep.injuryCalls). All default to empty; an old injury shows as "Undisclosed".
        { it },
        // 22 -> 23: junior college and international recruits (Prospect.origin and friends default to a high
        // schooler). If this cycle's class is still open, its JUCO and international prospects are added on first use.
        { it },
        // 23 -> 24: job interviews. Offers already in the save have no "status" and default to firm offers.
        { it },
        // 24 -> 25: discipline, suspensions and academics. New player fields (suspendedGames, academicHold, gpa)
        // default to none; GPAs are filled in from each player's hidden aptitude when the save loads.
        { it },
        // 25 -> 26: team captains ("captains"). Starts empty; the team holds its vote when the save loads.
        { it },
        // 26 -> 27: the playoff selection committee's weekly rankings ("committee" starts empty; a season in progress
        // gets its first committee ranking at the next release week, and the playoff is picked from the final one).
        { it },
        // 27 -> 28: veteran mentors for freshmen. "mentorPicks" starts empty, so the staff pairs every freshman.
        { it },
        // 28 -> 29: fan reactions feed and fan mood meter ("fans" starts at a neutral mood with an empty feed).
        { it },
        // 29 -> 30: future non-conference scheduling (Career.future). Starts empty; the real signed games from the
        // data pack are placed from the data pack each time the save is opened (not stored) (seasons after the one being played).
        { it },
        // 30 -> 31: coach profile game log ("coachLog"). The log
        // starts empty and fills in the season in progress the first time it's used; older seasons keep their totals.
        { it },
        // 31 -> 32: rival head coaches and feuds ("coaches"). Starts empty; every school gets a coach the first time it's
        // used, following the computer programs' head coaches (Career.league), with his school's old 4th-down habits.
        { it },
        // 32 -> 33: opponent film room (WeekPrep.filmQuiz, this week's quiz answers). Defaults to empty: no film studied.
        { it },
        // 33 -> 34: revenue sharing (Career.payroll; Prospect.userRev). Both default to empty/zero; the staff split
        // the school's budget across the roster the first time the save is used.
        { it },
        // 34 -> 35: post-game report cards for coaches and key calls ("grades"). Starts empty; games played from
        // here on are graded.
        { it },
        // 35 -> 36: summer strength and conditioning (a SUMMER offseason step after the draft, Career.summer).
        // "summer" defaults to an empty plan (the strength staff's picks); a save sitting on draft night moves on to it.
        { it },
        // 36 -> 37: position coaches (Career.positionCoaches, positionPool). Empty in old saves; [decode] hires a
        // staff that fits the budget, so the game keeps going with a typical staff.
        { it },
        // 37 -> 38: the spring game ("spring" starts empty; it is set up when spring practice opens).
        { it },
        // 38 -> 39: in-game rotation by position group ("rotation" starts empty: every group uses the staff's default).
        { it },
        // 39 -> 40: real team uniforms. Career.uniforms starts empty and a game in progress wears the usual sets.
        { it },
        // 40 -> 41: the athletic director (Career.ad). Created from the school on first use, with no demand or
        // meeting until the next season starts.
        { it },
        // 41 -> 42: ticket sales and attendance (Career.tickets). Season tickets are sold the first time the save is used;
        // a game in progress keeps its old crowd (LiveGameLog.gate = false).
        { it },
        // 42 -> 43: career yearbook and scrapbook ("yearbook" starts empty; seasons already played get shorter pages
        // rebuilt from the season history, awards and trophy case when the scrapbook is opened).
        { it },
        // 43 -> 44: booster wishes count (Booster.mood, wishResult, target, walkedAway, yearsGiving and
        // RecruitingState.bonusNextK). All default to a neutral booster with this season's wish still open.
        { it },
        // 44 -> 45: Signing Day shows (RecruitingState.shows). Starts empty; a save past this year's early signing
        // period simply has no December show to watch, and February's show is built when Signing Day comes.
        { it },
        // 45 -> 46: offseason position changes and two-way players (Player.learning, movedFrom, twoWay and
        // Career.positionMoves). All default to "never moved", so nothing in the old JSON needs changing.
        { it },
        // 46 -> 47: bowl season (opt-outs, bowl practices, bowl trip). "bowl" starts empty and is set up on the next
        // selection day; a save made during bowl week plays that bowl as before (nobody opts out).
        { it },
        // 47 -> 48: conference realignment ("realignment" starts empty, the setting defaults to Realistic). Real
        // announced moves are added the first time the save is used; nothing changes until the next season starts.
        { it },
        // 48 -> 49: smaller saves for long careers. Season awards, followed players, record books, pro careers, old drafts and
        // rivalry series are now written gzipped (see PackedHistory.kt); the plain lists in older saves still load as they are
        // and are written packed at the next save. Finished careers kept only for a record book mark, and stat-leader
        // lists older than last season (never shown), are dropped at the next season review, not here.
        { it },
    )

    private fun markDecemberSignees(obj: JsonObject): JsonObject {
        val rec = obj["recruiting"] as? JsonObject ?: return obj
        val early = rec["earlySigningDone"]?.jsonPrimitive?.booleanOrNull == true
        val late = rec["signingDayDone"]?.jsonPrimitive?.booleanOrNull == true
        if (!early || late) return obj
        val prospects = rec["prospects"] as? JsonArray ?: return obj
        val marked = JsonArray(prospects.map { el ->
            val p = el.jsonObject
            val signed = p["signed"]?.jsonPrimitive?.booleanOrNull == true
            val transfer = p["transfer"]?.jsonPrimitive?.booleanOrNull == true
            if (signed && !transfer) JsonObject(p + ("signedEarly" to JsonPrimitive(true))) else p
        })
        return JsonObject(obj + ("recruiting" to JsonObject(rec + ("prospects" to marked))))
    }

    fun encode(c: Career): String = json.encodeToString(Career.serializer(), c)

    fun decode(text: String): Career {
        var obj = json.parseToJsonElement(text).jsonObject
        var version = obj["saveVersion"]?.jsonPrimitive?.int ?: 1
        require(version <= Career.CURRENT_SAVE_VERSION) { "Save is from a newer version of the game ($version)." }
        while (version < Career.CURRENT_SAVE_VERSION) {
            obj = migrations[version - 1](obj)
            version++
            obj = JsonObject(obj + ("saveVersion" to JsonPrimitive(version)))
        }
        // Players from saves before version 25 (and anyone new) get their GPA from their hidden aptitude, and saves
        // from before captains hold their vote now, so screens only ever read them.
        return json.decodeFromJsonElement(Career.serializer(), obj).also {
            com.pocketcoach.engine.season.Discipline.ensure(it)
            com.pocketcoach.engine.season.Honors.ensureConferenceBooks(it)
            if (it.positionCoaches.isEmpty()) PositionCoaches.ensure(it)
            if (it.roster.isNotEmpty()) com.pocketcoach.engine.season.Captains.state(it)
        }
    }
}
