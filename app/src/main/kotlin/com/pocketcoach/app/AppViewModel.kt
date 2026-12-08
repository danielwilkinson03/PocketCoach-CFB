package com.pocketcoach.app

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.exhibition.Exhibition
import com.pocketcoach.engine.exhibition.ExhibitionConfig
import com.pocketcoach.engine.exhibition.ExhibitionLive
import com.pocketcoach.engine.model.DataPack
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.Focus
import com.pocketcoach.engine.season.JobOffer
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.season.SimAhead
import com.pocketcoach.engine.season.SimReport
import com.pocketcoach.engine.season.SimTarget
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.season.SpringGame
import com.pocketcoach.engine.sim.PlayMode

enum class HubTab(val label: String) { WEEK("Week"), RECRUIT("Recruit"), SCHEDULE("Schedule"), RANKINGS("Top 25"), TEAM("Team"), CAREER("Career") }

sealed interface Screen {
    data object Title : Screen
    data object NewCareer : Screen
    data class Hub(val tab: HubTab = HubTab.WEEK) : Screen
    data object Practice : Screen
    data object GamePlan : Screen
    /** This week's opponent film with quiz questions. */
    data object OpponentFilm : Screen
    data object DepthChart : Screen
    data object LockerRoom : Screen
    /** The week's injury report; back returns to [back], the screen it was opened from. */
    data class InjuryReport(val back: Screen = Hub()) : Screen
    data object BowlPrep : Screen
    data object PreGame : Screen
    data object Game : Screen
    data object PostGame : Screen
    data object Review : Screen
    data object Offseason : Screen
    data class PlayerDetail(val id: Int, val back: Screen) : Screen
    data class Prospect(val id: Int, val back: Screen) : Screen
    data object Staff : Screen
    data class CoachingTree(val back: Screen) : Screen
    data object Carousel : Screen
    /** A job interview in the coaching carousel. */
    data class Interview(val teamId: String) : Screen
    data object Legacy : Screen
    data object Conferences : Screen
    /** Every computer head coach: your feuds, your conference, the carousel. */
    data object RivalCoaches : Screen
    data class RivalCoach(val id: Int, val back: Screen) : Screen
    data object CoachProfile : Screen
    data object Nil : Screen
    /** Revenue sharing: how the school's player budget is split across the roster. */
    data object Payroll : Screen
    /** Recruiting calendar, pipelines, feeder high schools and the summer camp report. */
    data class Pipelines(val back: Screen) : Screen
    /** Standalone game setup; with [scenarioId], a scenario challenge. */
    data class Exhibition(val scenarioId: String? = null) : Screen
    data object Scenarios : Screen
    data object HistoricList : Screen
    data class HistoricBrief(val id: String, val daily: Boolean = false) : Screen
    data object Highlights : Screen
    data class CallSheet(val back: Screen) : Screen
    data class Pros(val back: Screen = Hub(HubTab.CAREER)) : Screen
    data class ProPlayer(val id: Int, val back: Screen) : Screen
    data class Clinic(val back: Screen) : Screen
    data class ClinicLesson(val id: String, val back: Screen) : Screen
    data class ClinicDrill(val kind: com.pocketcoach.engine.clinic.DrillKind, val back: Screen) : Screen
    data object Facilities : Screen
    /** Offseason position changes; [playerId] opens that player's options. */
    data class Positions(val playerId: Int? = null) : Screen
    data object AthleticDirector : Screen
    /** Future non-conference schedules. */
    data object FutureSchedule : Screen
    /** The rules committee's proposal and veto, and the rules your career's games use. */
    data object Rulebook : Screen
    data class News(val back: Screen = Hub()) : Screen
    data class PreviewShow(val back: Screen = Hub()) : Screen
    data class SigningShow(val national: Boolean, val back: Screen = Hub()) : Screen
    data class Fans(val back: Screen = Hub()) : Screen
    /** The playoff selection committee's rankings and reveal. */
    data class Committee(val back: Screen = Hub()) : Screen
    data object Press : Screen
    data object Storylines : Screen
    data class RivalryWeek(val back: Screen = Hub()) : Screen
    /** Your own drawn plays. */
    data object Playbook : Screen
    data class PlayEditor(val offense: Boolean) : Screen
    /** Pick a school for the home-screen icon's colors. */
    data class AppIcon(val back: Screen) : Screen
    data class HomeWidget(val back: Screen) : Screen
    /** Add your own fight songs, chants and crowd recordings for any school. */
    data class MySounds(val back: Screen) : Screen
    /** Weekly film grades for your players. */
    data class FilmRoom(val back: Screen = Hub(HubTab.TEAM)) : Screen
    /** A retired coach's yearbook; [fresh] = just retired (the send-off). */
    data class Yearbook(val id: String, val fresh: Boolean = false) : Screen
    /** Report cards: coaching grades for every game. */
    data object Grades : Screen
    data class Honors(val tab: com.pocketcoach.app.ui.HonorsTab = com.pocketcoach.app.ui.HonorsTab.AWARDS) : Screen
    /** The career scrapbook (cover, career firsts, every season's page). */
    data class Scrapbook(val back: Screen = Hub(HubTab.CAREER)) : Screen
    /** One season's yearbook page. */
    data class YearbookPage(val season: Int, val back: Screen) : Screen
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    companion object {
        /** Taps on a slow button this soon after a slow action finished are dropped (see [guarded]). */
        const val SLOW_ACTION_GAP_MS = 600L
        /** A game in progress is written to disk at least every this many inputs (see [recordGame]). */
        const val GAME_SAVE_EVERY = 4
        /** Longest wait for key-call grading once the player taps Continue after a game. */
        const val KEY_CALL_WAIT_S = 20L
    }

    val store = SaveStore(app)
    val haptics = Haptics(app)
    val sound = Sound(app)
    val prefs = AppPrefs(app).also { it.load() }
    /** Reads the PA or radio call aloud when that setting is on. */
    val announcer = Announcer(app)
    val clinic = ClinicProgress(app)
    /** The guided first week (skippable tips for a new player). */
    val guide = GuideProgress(app)
    val retiredStore = RetiredStore(app)

    /** Turn the daily Historic Moment reminder on or off, or move its time, and set the phone's alarm to match. */
    fun setReminder(on: Boolean = prefs.reminderOn, minute: Int = prefs.reminderMinute) {
        prefs.saveReminderOn(on)
        prefs.saveReminderMinute(minute)
        com.pocketcoach.app.reminder.DailyReminder.sync(getApplication())
    }

    /** The reminder notification was tapped: open today's moment, unless a game or a simulation is under way. */
    fun openDailyFromReminder() {
        if (busyLabel != null || screen != Screen.Title) return
        val g = com.pocketcoach.engine.exhibition.Historic.daily(java.time.LocalDate.now().toEpochDay()) ?: return
        go(Screen.HistoricBrief(g.id, daily = true))
    }

    /** Switching the launcher icon takes hundreds of system calls: done on one background thread, in tap order. */
    private val iconWorker = java.util.concurrent.Executors.newSingleThreadExecutor()

    fun applyIcon(teamId: String?) {
        val app = getApplication<Application>()
        val p = pack
        iconWorker.execute { IconSwitcher.apply(app, p, teamId) }
    }

    /** Which save slot is open. */
    var slot by mutableIntStateOf(store.lastSlot)
        private set

    /** Slot list for the title screen; refreshed after saves and deletes. */
    var slots by mutableStateOf(store.slots())
        private set
    val pack: DataPack by lazy { DataPackLoader.load() }

    /** Retired coaches for the title screen's Retired section. */
    var retired by mutableStateOf(retiredStore.list())
        private set

    /** The yearbook open on the yearbook screen. */
    var openYearbook by mutableStateOf<com.pocketcoach.engine.season.Yearbook?>(null)
        private set

    var career by mutableStateOf<Career?>(null)
        private set

    /** Bumped after every change to the (mutable) career so screens redraw. */
    var version by mutableIntStateOf(0)
        private set

    var screen by mutableStateOf<Screen>(Screen.Title)
        private set

    var game by mutableStateOf<GameSim?>(null)
        private set

    // ---------- standalone games (exhibitions and scenarios) ----------

    val exStore = ExhibitionStore(app)
    var exSave by mutableStateOf(exStore.load())
        private set
    /** Set while the open game is an exhibition or scenario (not a career game). */
    var exhibition by mutableStateOf<ExhibitionConfig?>(null)
        private set

    /** Set while the open game is this offseason's spring game (your own team split into two squads). */
    var springGame by mutableStateOf(false)
        private set

    /** Plays from exhibitions and the spring game can't be starred into the career's highlights. */
    val noHighlights: Boolean get() = exhibition != null || springGame

    /** In a standalone game you are always the head coach. */
    val userIsHc: Boolean get() = exhibition != null || career?.role == Role.HC
    val playFast: Boolean get() = career?.settings?.playSpeedFast ?: false

    /** When the last slow action (week advance, kickoff, offseason step...) finished, for [guarded]. */
    private var lastSlowActionEnd = 0L

    /**
     * Run a slow action unless one is running in the background ([busyLabel]) or another finished under 600 ms
     * ago (a second tap made while the screen was frozen arrives right after the first action ends; this drops it).
     */
    fun guarded(block: () -> Unit) {
        if (busyLabel != null) return
        if (android.os.SystemClock.elapsedRealtime() - lastSlowActionEnd < SLOW_ACTION_GAP_MS) return
        try {
            block()
        } finally {
            lastSlowActionEnd = android.os.SystemClock.elapsedRealtime()
        }
    }

    // ---------- slow actions in the background ----------

    /**
     * What is being simulated in the background ("Simulating week 7"), or null. While it is set the career and the
     * game are being changed on another thread, so the app draws only the "Simulating..." screen (nothing else may
     * read them), back and taps do nothing, [guarded] drops every slow action and nothing is saved.
     */
    var busyLabel by mutableStateOf<String?>(null)
        private set

    /** Shown once after a background simulation failed and the last save was reloaded. */
    var busyError by mutableStateOf<String?>(null)

    /** Slow simulations (weeks, sim-ahead, quick sims, offseason steps) run here, one at a time. */
    private val simWorker = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "sim-worker").apply { isDaemon = true } }
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    /**
     * Run [work] on the background thread behind the "Simulating..." screen, then [then] back on the main thread
     * (save, redraw, navigate). [work] may only change the career and game objects, never screen state. If it
     * fails, the busy state is cleared and the last save is reloaded, so a half-changed career is never kept or saved.
     */
    private fun runSlow(label: String, work: () -> Unit, then: () -> Unit) {
        if (busyLabel != null) return
        busyLabel = label
        val s = slot
        simWorker.execute {
            val error = try { work(); null } catch (t: Throwable) { t }
            mainHandler.post { finishSlow(s, error, then) }
        }
    }

    private fun finishSlow(s: Int, error: Throwable?, then: () -> Unit) {
        try {
            if (error == null) then() else recoverFromSlowError(s)
        } finally {
            busyLabel = null
            lastSlowActionEnd = android.os.SystemClock.elapsedRealtime()
        }
    }

    /** A background simulation threw: drop the half-changed game (and career), and reload the last save. */
    private fun recoverFromSlowError(s: Int) {
        game = null
        springGame = false
        sound.stop()
        if (exhibition != null) {
            // A standalone game: no career was touched. Its last saved inputs can be resumed from the title screen.
            exhibition = null
            busyError = "Something went wrong while simulating. Your game can be resumed from the title screen."
            screen = Screen.Title
            return
        }
        val c = if (career != null) store.load(s) else null
        career = c
        version++
        slots = store.slots()
        busyError = "Something went wrong while simulating." + if (c != null) " Your last save was reloaded." else ""
        screen = when {
            c == null -> Screen.Title
            c.phase == SeasonPhase.REVIEW -> Screen.Review
            c.phase == SeasonPhase.OFFSEASON -> Screen.Offseason
            else -> Screen.Hub()
        }
    }

    /** After background work on the career: redraw and autosave (on the main thread). */
    private fun savedAfterSlow() {
        val c = career ?: return
        version++
        store.save(slot, c)
        slots = store.slots()
    }

    /** A quick tap that changes what a slow button under the same finger does (e.g. "Finish the draft"). */
    fun markAction() {
        lastSlowActionEnd = android.os.SystemClock.elapsedRealtime()
    }

    /** Draft night: how many picks have been revealed, by draft year (survives a trip to the news). */
    val draftReveal = androidx.compose.runtime.mutableStateMapOf<Int, Int>()

    /** How far into each Signing Day show you've watched ("season-national" -> moments shown). */
    val signingReveal = androidx.compose.runtime.mutableStateMapOf<String, Int>()

    /** Shown on the title screen when a save slot can't be opened. */
    var loadError by mutableStateOf<String?>(null)

    private fun saveEx() {
        exStore.save(exSave)
        exSave = exSave.copy()
    }

    fun startExhibition(cfg: ExhibitionConfig) = guarded { startExhibitionNow(cfg) }

    private fun startExhibitionNow(start: ExhibitionConfig) {
        var cfg = start
        // Today's first try left unfinished and replaced by a new game counts as a loss.
        val old = exSave.live?.config
        if (old != null && old.daily >= 0 && old.daily == exSave.dailyLastDay) exSave.dailyStreak = 0
        if (cfg.daily >= 0) {
            if (exSave.dailyLastDay == cfg.daily) {
                // Today's try is used up: this one is just for fun.
                cfg = cfg.copy(daily = -1)
            } else {
                // The first try of the day counts from the kickoff, so quitting can't buy a fresh first try.
                val continues = exSave.dailyLastDay == cfg.daily - 1 && exSave.dailyLastWon
                if (!continues) exSave.dailyStreak = 0
                exSave.dailyLastDay = cfg.daily
                exSave.dailyLastWon = false
                // Today's reminder, if it's still showing, has done its job.
                com.pocketcoach.app.reminder.DailyReminder.dismiss(getApplication())
            }
        }
        exhibition = cfg
        springGame = false
        exSave.lastUserTeamId = cfg.userTeamId
        exSave.lastOpponentId = cfg.opponentId
        cfg.scenarioId?.let { exSave.scenarioTries[it] = (exSave.scenarioTries[it] ?: 0) + 1 }
        cfg.historicId?.let { exSave.historicTries[it] = (exSave.historicTries[it] ?: 0) + 1 }
        gameGrades.clear()
        val sim = Exhibition.start(pack, cfg)
        game = sim
        if (sim.mode == PlayMode.QUICK_SIM) {
            sim.simToEnd()
            exSave.live = null
            saveEx()
            screen = Screen.PostGame
        } else {
            exSave.live = ExhibitionLive(cfg)
            saveEx()
            startSound(sim, sim.userSide == com.pocketcoach.engine.sim.TeamSide.HOME && !sim.setup.neutralSite)
            screen = Screen.Game
        }
    }

    /** Pick up the exhibition or scenario left in progress. */
    fun resumeExhibition() {
        val live = exSave.live ?: return
        val sim = Exhibition.resume(pack, live)
        if (sim == null) { exSave.live = null; saveEx(); return }
        exhibition = live.config
        game = sim
        if (!sim.isOver) startSound(sim, sim.userSide == com.pocketcoach.engine.sim.TeamSide.HOME && !sim.setup.neutralSite)
        screen = if (sim.isOver) Screen.PostGame else Screen.Game
    }

    /** Leave a standalone game without finishing it. */
    fun quitExhibition() {
        // Quitting today's first try counts as a loss for the streak.
        val cfg = exhibition
        if (cfg != null && cfg.daily >= 0 && exSave.dailyLastDay == cfg.daily) {
            exSave.dailyStreak = 0
            exSave.dailyLastWon = false
        }
        exSave.live = null
        saveEx()
        exhibition = null
        game = null
        sound.stop()
        screen = Screen.Title
    }

    private fun finishExhibition(again: Boolean) {
        val cfg = exhibition ?: return
        val sim = game
        exSave.live = null
        val won = sim != null && Exhibition.userWon(sim)
        if (cfg.scenarioId != null && won) {
            exSave.scenarioWins[cfg.scenarioId!!] = (exSave.scenarioWins[cfg.scenarioId!!] ?: 0) + 1
        }
        if (cfg.historicId != null && won) {
            exSave.historicWins[cfg.historicId!!] = (exSave.historicWins[cfg.historicId!!] ?: 0) + 1
        }
        if (cfg.daily >= 0 && sim != null && sim.isOver) recordDailyResult(cfg.daily, won)
        saveEx()
        game = null
        sound.stop()
        if (again) { startExhibitionNow(cfg.copy(seed = System.currentTimeMillis())); return }
        exhibition = null
        screen = when {
            cfg.historicId != null -> Screen.HistoricList
            cfg.scenarioId != null -> Screen.Scenarios
            else -> Screen.Exhibition()
        }
    }

    /**
     * Today's first try just finished. Its start already set the day and cleared a broken streak (see
     * [startExhibitionNow]), so a win adds one to the streak and a loss ends it.
     */
    private fun recordDailyResult(day: Long, won: Boolean) {
        if (exSave.dailyLastDay != day) { Exhibition.recordDaily(exSave, day, won); return }
        exSave.dailyStreak = if (won) exSave.dailyStreak + 1 else 0
        exSave.dailyBestStreak = maxOf(exSave.dailyBestStreak, exSave.dailyStreak)
        exSave.dailyLastWon = won
    }

    /** Call grades in this standalone game (Historic Moments and scenarios), newest last. */
    val gameGrades = androidx.compose.runtime.mutableStateListOf<com.pocketcoach.engine.exhibition.CallGrader.Result>()

    /** Grade calls in the last minutes of Historic Moments and scenarios. */
    val gradeCalls: Boolean get() = exhibition?.let { it.historicId != null || it.scenarioId != null } ?: false

    fun addGrade(r: com.pocketcoach.engine.exhibition.CallGrader.Result) {
        gameGrades += r
        exSave.gradeCounts[r.grade.name] = (exSave.gradeCounts[r.grade.name] ?: 0) + 1
        exStore.save(exSave)
    }

    /** Start a Historic Moment (as the daily moment when [daily] is today's day number). */
    fun startHistoric(id: String, daily: Long = -1) {
        val g = com.pocketcoach.engine.exhibition.Historic.game(id) ?: return
        startExhibition(ExhibitionConfig(g.userId, g.opponentId, seed = System.currentTimeMillis(), historicId = id, daily = daily))
    }

    /** Post-game "Try again" / "Rematch": same teams and setup, new dice. */
    fun playAgain() = guarded { finishExhibition(again = true) }
    // ---------- play editor ----------

    /** The play open in the editor (not saved until the editor's Save). */
    var draftOffense by mutableStateOf<com.pocketcoach.engine.sim.CustomOffense?>(null)
    var draftDefense by mutableStateOf<com.pocketcoach.engine.sim.CustomDefense?>(null)
    var playbookOffenseTab by mutableStateOf(true)

    fun editOffense(p: com.pocketcoach.engine.sim.CustomOffense) { draftOffense = p; go(Screen.PlayEditor(true)) }
    fun editDefense(p: com.pocketcoach.engine.sim.CustomDefense) { draftDefense = p; go(Screen.PlayEditor(false)) }

    init {
        // Keep the chosen home-screen icon after an update that changes the icon set (off the main thread).
        prefs.iconTeam?.let { team -> applyIcon(team) }
        career = store.load(slot)
        career?.let { com.pocketcoach.engine.season.Atmosphere.announce(it) }
        // Sound and vibration are phone-wide now: the first run after the update copies them from the last career.
        prefs.seedAudio(career?.settings)
        applyAudio()
    }

    override fun onCleared() {
        // A background simulation still running is left to finish; its result is never half-saved (saves only
        // happen on the main thread once it is done), so the last complete save stays on disk.
        saveGameNow()
        store.flush()
        announcer.shutdown()
        simWorker.shutdown()
        super.onCleared()
    }

    /** Start the game-day crowd, with both schools' bands and any sounds the player added for them. */
    private fun startSound(sim: com.pocketcoach.engine.sim.GameSim, userHome: Boolean) =
        sound.gameStart(userHome, sim.setup.home.info.id, sim.setup.away.info.id)

    /** Push the phone-wide sound and vibration settings ([AppPrefs]) into [sound] and [haptics]. */
    fun applyAudio() = prefs.applyAudio(sound, haptics)

    /** Where the depth chart's back button goes: the hub tab it was opened from. */
    var depthChartBack by mutableStateOf<Screen>(Screen.Hub())
        private set

    fun go(s: Screen) {
        haptics.tick()
        if (s == Screen.DepthChart) {
            val from = screen
            // Coming back from a player's page keeps the earlier choice.
            if (from is Screen.Hub || from is Screen.FilmRoom) depthChartBack = from
            else if (from != Screen.DepthChart && from !is Screen.PlayerDetail) depthChartBack = Screen.Hub()
        }
        screen = s
    }

    /** Mutate the career, then redraw and autosave. */
    fun update(block: (Career) -> Unit) {
        val c = career ?: return
        block(c)
        version++
        // The whole career is saved, so any game inputs waiting for a save (see recordGame) go with it.
        unsavedGameInputs = 0
        store.save(slot, c)
        slots = store.slots()
    }

    /**
     * Open a save slot. A game left in progress picks up exactly where it was. Reading the save and replaying a
     * game in progress can take a moment, so it runs in the background behind the "Simulating..." screen.
     */
    fun continueCareer(s: Int = slot) = guarded {
        var loaded: Career? = if (s == slot) career else null
        var spring: GameSim? = null
        var resumed: GameSim? = null
        runSlow("Opening your save", work = {
            val c = loaded ?: store.load(s)
            loaded = c
            if (c != null && c.retired == null) {
                com.pocketcoach.engine.season.Atmosphere.announce(c)
                spring = SpringGame.resume(c)
                if (spring == null) resumed = SeasonEngine.resumeLiveGame(c)
            }
        }, then = {
            val c = loaded
            if (c == null) {
                loadError = "Slot $s: " + (store.loadProblem(s) ?: "This save couldn't be found.")
                return@runSlow
            }
            loadError = null
            if (c.retired != null) {
                // Retired but never moved (the app closed mid-move): move it now.
                retiredStore.add(c)?.let { id -> store.delete(s); slots = store.slots(); retired = retiredStore.list(); showYearbook(id) }
                return@runSlow
            }
            slot = s
            store.lastSlot = s
            career = c
            version++
            springGame = false
            spring?.let { sg ->
                exhibition = null
                springGame = true
                game = sg
                if (!sg.isOver) sound.gameStart(true)
                screen = if (sg.isOver) Screen.PostGame else Screen.Game
                return@runSlow
            }
            resumed?.let { g ->
                exhibition = null
                game = g
                if (!g.isOver) startSound(g, c.userGameThisWeek()?.homeId == c.userTeamId && !g.setup.neutralSite)
                screen = if (g.isOver) Screen.PostGame else Screen.Game
                return@runSlow
            }
            screen = when (c.phase) {
                SeasonPhase.REVIEW -> Screen.Review
                SeasonPhase.OFFSEASON -> Screen.Offseason
                else -> Screen.Hub()
            }
        })
    }

    /** Slot chosen on the title screen for the next new career. */
    var newCareerSlot by mutableIntStateOf(1)
        private set

    fun newCareerIn(s: Int) {
        newCareerSlot = s
        guide.startIfNew()
        go(Screen.NewCareer)
    }

    /** Build a new career in the background (a second tap is dropped by [guarded] and [runSlow]). */
    fun startCareer(mode: CareerMode, teamId: String, role: Role, difficulty: Difficulty) = guarded {
        if (screen != Screen.NewCareer) return@guarded
        val seed = System.currentTimeMillis()
        val p = pack
        var built: Career? = null
        runSlow("Building your career", work = { built = SeasonEngine.newCareer(p, mode, teamId, role, difficulty, seed) }, then = {
            val c = built ?: return@runSlow
            slot = newCareerSlot
            store.lastSlot = slot
            career = c
            game = null
            store.save(slot, c)
            slots = store.slots()
            version++
            screen = Screen.Hub()
        })
    }

    fun deleteSlot(s: Int) {
        store.delete(s)
        if (s == slot) { career = null; game = null }
        slots = store.slots()
        screen = Screen.Title
    }

    /** Write the open career to a file the player picked (Back up to a file). True on success. */
    fun exportTo(uri: android.net.Uri): Boolean {
        val text = store.exportText(slot) ?: return false
        return runCatching {
            getApplication<Application>().contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) }
        }.isSuccess
    }

    /**
     * Restore a backup file into [s] (an empty slot, or one the player agreed to replace).
     * Null on success, otherwise what went wrong in plain words.
     */
    fun importFrom(uri: android.net.Uri, s: Int?): String? {
        val text = runCatching {
            getApplication<Application>().contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
        }.getOrNull() ?: return "Couldn't read that file."
        // A retired coach's backup goes back to the Retired section, not a slot.
        val decoded = runCatching { com.pocketcoach.engine.save.SaveCodec.decode(text) }.getOrNull()
        if (decoded?.retired != null) {
            retiredStore.add(decoded) ?: return "Couldn't store that retired career. Is the phone full?"
            retired = retiredStore.list()
            return null
        }
        if (s == null) return "All ${SaveStore.SLOTS} slots are full. Delete one first."
        store.importText(s, text)?.let { return it }
        if (s == slot) { career = null; game = null }
        slots = store.slots()
        return null
    }

    fun toTitle() {
        game = null
        exhibition = null
        springGame = false
        slots = store.slots()
        screen = Screen.Title
    }

    // ---------- game day ----------

    fun startGame(mode: PlayMode, hcOffense: Boolean, hcDefense: Boolean, uniform: Int = -1) = guarded { startGameNow(mode, hcOffense, hcDefense, uniform) }

    private fun startGameNow(mode: PlayMode, hcOffense: Boolean, hcDefense: Boolean, uniform: Int) {
        // Only from the pre-game screen, once: a second tap must not re-roll a quick-simmed game.
        if (screen != Screen.PreGame) return
        val c = career ?: return
        if (mode == PlayMode.QUICK_SIM) {
            // The whole game is simulated at once: in the background, behind the "Simulating..." screen.
            exhibition = null
            springGame = false
            var sim: GameSim? = null
            runSlow("Simulating the game", work = {
                c.settings.defaultMode = mode
                c.settings.hcCallsOffense = hcOffense
                c.settings.hcCallsDefense = hcDefense
                SeasonEngine.prepareForGame(c)
                val g = SeasonEngine.startLiveGame(c, mode, hcOffense, hcDefense, uniform)
                g.simToEnd()
                SeasonEngine.recordLiveGame(c, g)
                sim = g
            }, then = {
                game = sim
                savedAfterSlow()
                screen = Screen.PostGame
            })
            return
        }
        update {
            it.settings.defaultMode = mode
            it.settings.hcCallsOffense = hcOffense
            it.settings.hcCallsDefense = hcDefense
            SeasonEngine.prepareForGame(it)
        }
        exhibition = null
        springGame = false
        val sim = SeasonEngine.startLiveGame(c, mode, hcOffense, hcDefense, uniform)
        game = sim
        recordGame(force = true)
        startSound(sim, c.userGameThisWeek()?.homeId == c.userTeamId && !sim.setup.neutralSite)
        screen = Screen.Game
    }

    // ---------- spring game ----------

    /** Play, watch or quick-sim this offseason's spring game, coaching squad [squad] (0 or 1). */
    fun startSpringGame(mode: PlayMode, watch: Boolean, squad: Int) = guarded {
        if (screen != Screen.Offseason) return@guarded
        val c = career ?: return@guarded
        val s = SpringGame.state(c)
        if (s.played) return@guarded
        s.userSquad = squad
        exhibition = null
        val (off, def) = SpringGame.calls(c, watch)
        if (mode == PlayMode.QUICK_SIM) {
            var sim: GameSim? = null
            runSlow("Simulating the spring game", work = {
                val g = SpringGame.start(c, mode, off, def)
                g.simToEnd()
                SpringGame.record(c, g)
                sim = g
            }, then = {
                game = sim
                springGame = true
                savedAfterSlow()
                screen = Screen.PostGame
            })
            return@guarded
        }
        val sim = SpringGame.start(c, if (watch) PlayMode.FULL else mode, off, def)
        game = sim
        springGame = true
        recordGame(force = true)
        sound.gameStart(true)
        screen = Screen.Game
    }

    /** Leave the spring game unfinished: it can be started again, or the staff run it when spring ends. */
    fun quitSpringGame() {
        update { SpringGame.abandon(it) }
        springGame = false
        game = null
        sound.stop()
        screen = Screen.Offseason
    }

    private fun finishSpringGame() {
        val sim = game ?: return
        sound.stop()
        update { SpringGame.finish(it, sim) }
        springGame = false
        game = null
        screen = Screen.Offseason
    }

    /**
     * Save the game in progress (its inputs). The inputs go into the career at once, but encoding the whole career
     * (megabytes, a noticeable stutter) happens only every [GAME_SAVE_EVERY] inputs, and always when the game is
     * paused, the app leaves the screen ([saveGameNow] from MainActivity's onPause/onStop) or the game ends, so at
     * most a few snaps can be lost if the phone kills the app without warning. The encode stays on the main thread
     * on purpose: the career is a mutable object only ever changed there, so reading it on another thread could
     * write a torn save. [force] saves right away (a game starting, a challenge rebuilding the game).
     */
    fun recordGame(force: Boolean = false) {
        val sim = game ?: return
        exhibition?.takeIf { !springGame }?.let { cfg ->
            exSave.live = ExhibitionLive(cfg, sim.actions.toMutableList())
            exStore.save(exSave)
            return
        }
        val c = career ?: return
        if (springGame) SpringGame.record(c, sim) else SeasonEngine.recordLiveGame(c, sim)
        version++
        unsavedGameInputs++
        if (force || unsavedGameInputs >= GAME_SAVE_EVERY) saveGameNow()
    }

    /** Game inputs recorded in the career but not yet saved (see [recordGame]). */
    private var unsavedGameInputs = 0

    /**
     * Save the career now if game inputs are waiting. Main thread only, and never while a background simulation runs
     * (the career is being changed on that thread then; its own save follows when it finishes).
     */
    fun saveGameNow() {
        if (unsavedGameInputs == 0 || busyLabel != null) return
        val c = career ?: return
        unsavedGameInputs = 0
        store.save(slot, c)
        slots = store.slots()
    }

    /** Swap in the game rebuilt with a coach's challenge ([GameSim.challenge]) and save it. */
    fun replaceGame(g: GameSim) {
        game = g
        recordGame(force = true)
    }

    fun simRestOfGame() = guarded {
        val sim = game ?: return@guarded
        // Inputs not saved yet go to disk before the career is handed to the background thread.
        saveGameNow()
        runSlow("Simulating the rest of the game", work = { sim.simToEnd() }, then = {
            recordGame(force = true)
            screen = Screen.PostGame
        })
    }

    fun finishGame() = guarded { finishGameNow() }

    // ---------- report card ----------

    /** Your key calls in the finished career game, graded in the background while the post-game screen is open. */
    var keyCalls by mutableStateOf<List<com.pocketcoach.engine.season.KeyCallGrade>?>(null)
        private set
    /** Key calls graded so far and how many there are. */
    var keyCallProgress by mutableStateOf(0 to 0)
        private set
    private var keyCallSim: GameSim? = null
    private var keyCallJob: java.util.concurrent.Future<List<com.pocketcoach.engine.season.KeyCallGrade>>? = null
    /** The grading thread, so a player waiting on the grades (Continue tapped) can raise its priority. */
    @Volatile private var gradeThread: Thread? = null
    private val gradeWorker = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "grade-worker").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.also { gradeThread = it }
    }

    /** Start grading the finished game's key calls (once per game). The game is over, so it is only read. */
    fun startKeyCallGrading() {
        val sim = game ?: return
        if (exhibition != null || career == null || !sim.isOver || keyCallSim === sim) return
        keyCallSim = sim
        keyCalls = null
        keyCallProgress = 0 to 0
        keyCallJob = gradeWorker.submit<List<com.pocketcoach.engine.season.KeyCallGrade>> {
            val r = runCatching {
                com.pocketcoach.engine.season.GameGrades.gradeKeyCalls(sim) { done, total ->
                    mainHandler.post { if (keyCallSim === sim) keyCallProgress = done to total }
                }
            }.getOrDefault(emptyList())
            mainHandler.post { if (keyCallSim === sim) keyCalls = r }
            r
        }
    }

    /** The graded key calls for [sim], waiting for the grading to finish (background thread only). */
    private fun gradedKeyCalls(sim: GameSim): List<com.pocketcoach.engine.season.KeyCallGrade> {
        val job = keyCallJob
        if (keyCallSim !== sim || job == null) return emptyList()
        // The player is now waiting on these: grade at normal priority, and never hold the week up for long
        // (past the limit the game is saved without key-call grades rather than sitting on "Simulating...").
        val t = gradeThread
        runCatching { t?.priority = Thread.NORM_PRIORITY }
        return try {
            runCatching { job.get(KEY_CALL_WAIT_S, java.util.concurrent.TimeUnit.SECONDS) }.getOrDefault(emptyList())
        } finally {
            runCatching { t?.priority = Thread.MIN_PRIORITY }
        }
    }

    private fun clearKeyCalls() {
        keyCallSim = null
        keyCallJob = null
        keyCalls = null
        keyCallProgress = 0 to 0
    }

    private fun finishGameNow() {
        val sim = game ?: return
        if (exhibition != null) { finishExhibition(again = false); return }
        if (springGame) { finishSpringGame(); return }
        val c = career ?: return
        sound.stop()
        saveGameNow()
        // Finishing the game plays out the rest of the week (every other game, rankings, news): in the background.
        runSlow("Simulating the rest of week ${c.week}", work = {
            SeasonEngine.finishUserGame(c, sim, gradedKeyCalls(sim))
            reviewIfSeasonOver(c)
        }, then = {
            clearKeyCalls()
            game = null
            savedAfterSlow()
            showAfterWeek()
        })
    }

    // ---------- highlights ----------

    /** Star a play to keep it in My highlights. */
    fun saveHighlight(clip: com.pocketcoach.engine.sim.Clip) {
        haptics.tick()
        update { SeasonEngine.saveHighlight(it, clip) }
    }

    fun removeHighlight(id: Long) {
        update { c -> c.savedHighlights.removeAll { it.id == id } }
    }

    /** A clip of a play in the current game, for starring from a replay. */
    fun clipOf(r: com.pocketcoach.engine.sim.PlayRecord): com.pocketcoach.engine.sim.Clip? {
        // Standalone games aren't part of a career, so their plays can't go into a career's highlights.
        if (noHighlights) return null
        val sim = game ?: return null
        val c = career ?: return null
        val home = sim.setup.home.info; val away = sim.setup.away.info
        val line = "${away.school} ${if (sim.setup.neutralSite) "vs" else "at"} ${home.school}, ${c.season} ${com.pocketcoach.engine.season.TopPlays.weekLabel(c).lowercase()}"
        return com.pocketcoach.engine.sim.Clip.of(r, sim, c.season, c.week, line, userGame = true, id = SeasonEngine.clipId(c, r.index))
    }

    fun clipIdOf(r: com.pocketcoach.engine.sim.PlayRecord): Long = career?.let { SeasonEngine.clipId(it, r.index) } ?: -1

    fun isSaved(id: Long) = career?.savedHighlights?.any { it.id == id } == true

    /** What the last sim-ahead did and why it stopped; shown on the week hub until dismissed. */
    var simReport by mutableStateOf<SimReport?>(null)

    /** Smart sim-ahead: staff run each week and games are quick-simmed until [target] or something needs you. */
    fun simAhead(target: SimTarget) = guarded {
        val c = career ?: return@guarded
        var report: SimReport? = null
        runSlow("Simulating ahead from week ${c.week}", work = {
            report = SimAhead.run(c, target)
            reviewIfSeasonOver(c)
        }, then = {
            savedAfterSlow()
            simReport = report
            haptics.tick()
            showAfterWeek()
        })
    }

    /** Offseason: let staff handle the portal and jump to Signing Day. */
    fun simToSigningDay() = guarded {
        val c = career ?: return@guarded
        runSlow("Simulating to Signing Day", work = { SimAhead.toSigningDay(c) }, then = {
            savedAfterSlow()
            screen = Screen.Offseason
        })
    }

    /** Bye or postseason week without a user game. */
    fun advanceWeek() = guarded {
        val c = career ?: return@guarded
        // Never skip the user's own game (a second tap could land after the hub switched to "Continue").
        if (c.userGameThisWeek() != null) return@guarded
        runSlow("Simulating week ${c.week}", work = {
            SeasonEngine.endWeek(c)
            reviewIfSeasonOver(c)
        }, then = {
            savedAfterSlow()
            showAfterWeek()
        })
    }

    /** Background part of the end of a week: when the season just ended, build the season review. */
    private fun reviewIfSeasonOver(c: Career) {
        if (c.phase == SeasonPhase.REVIEW) SeasonEngine.reviewSeason(c)
    }

    /** Main-thread part: the season review, or back to the week hub. */
    private fun showAfterWeek() {
        val c = career ?: return
        screen = if (c.phase == SeasonPhase.REVIEW) Screen.Review else Screen.Hub()
    }

    /** Leave the season review: take a job (or stay) and start the offseason calendar. */
    fun beginOffseason(offer: JobOffer?, signExtension: Boolean = true) = guarded {
        val c = career ?: return@guarded
        runSlow("Starting the offseason", work = { SeasonEngine.beginOffseason(c, offer, signExtension) }, then = {
            savedAfterSlow()
            screen = Screen.Offseason
        })
    }

    /** Next offseason step (portal, Signing Day, spring). Spring ends with the new season. */
    fun offseasonNext(springFocus: Focus? = null) = guarded {
        val c = career ?: return@guarded
        runSlow("Simulating the offseason", work = { SeasonEngine.advanceOffseason(c, springFocus) }, then = {
            savedAfterSlow()
            screen = if (c.phase == SeasonPhase.REGULAR) Screen.Hub() else Screen.Offseason
        })
    }

    /** Offseason: the next day of the portal window (staff work first if they handle recruiting). */
    fun portalNextDay() = guarded {
        val c = career ?: return@guarded
        runSlow("Simulating a portal day", work = {
            if (com.pocketcoach.engine.season.Recruiting.state(c).staffHandlesRecruiting) SeasonEngine.portalStaffWork(c)
            com.pocketcoach.engine.season.Recruiting.portalNextRound(c).forEach { line -> c.news.add(0, line) }
        }, then = {
            savedAfterSlow()
            screen = Screen.Offseason
        })
    }

    /** Offseason: National Signing Day for the whole country, then its show. */
    fun watchSigningDay() = guarded {
        val c = career ?: return@guarded
        runSlow("Simulating Signing Day", work = { com.pocketcoach.engine.season.Recruiting.signingDay(c) }, then = {
            savedAfterSlow()
            screen = Screen.Offseason
        })
    }

    // ---------- retirement ----------

    fun announceFarewell() = update { com.pocketcoach.engine.season.Retirement.announceFarewell(it) }

    /** Retire: write the yearbook, move the save out of its slot into the Retired section, show the send-off. */
    fun retireNow() = guarded {
        val c = career ?: return@guarded
        if (com.pocketcoach.engine.season.Retirement.retireProblem(c) != null) return@guarded
        runSlow("Writing your yearbook", work = { com.pocketcoach.engine.season.Retirement.retire(c, System.currentTimeMillis()) }, then = {
            val id = retiredStore.add(c)
            if (id == null) {
                // Couldn't write it (phone full?): undo, the career stays in its slot.
                c.retired = null
                busyError = "Couldn't save your yearbook. Free up some space on the phone and try again."
                return@runSlow
            }
            store.delete(slot)
            slots = store.slots()
            retired = retiredStore.list()
            career = null
            game = null
            version++
            showYearbook(id, fresh = true)
        })
    }

    fun showYearbook(id: String, fresh: Boolean = false) {
        val yb = retiredStore.yearbook(id)
        if (yb == null) { loadError = "That yearbook couldn't be opened."; screen = Screen.Title; return }
        openYearbook = yb
        go(Screen.Yearbook(id, fresh))
    }

    /** Save the open yearbook as a web page the player picked. */
    fun exportYearbook(uri: android.net.Uri): Boolean {
        val yb = openYearbook ?: return false
        return writeTo(uri, com.pocketcoach.engine.season.Retirement.html(yb))
    }

    /** Back up a retired career's full save to a file (restore puts it back in the Retired section). */
    fun exportRetired(id: String, uri: android.net.Uri): Boolean {
        val text = retiredStore.careerText(id) ?: return false
        return writeTo(uri, text)
    }

    private fun writeTo(uri: android.net.Uri, text: String): Boolean = runCatching {
        getApplication<Application>().contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) }
    }.isSuccess

    fun deleteRetired(id: String) {
        retiredStore.delete(id)
        retired = retiredStore.list()
        openYearbook = null
        screen = Screen.Title
    }
}
