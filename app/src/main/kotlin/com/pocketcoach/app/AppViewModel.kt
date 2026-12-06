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
import com.pocketcoach.engine.sim.PlayMode

enum class HubTab(val label: String) { WEEK("Week"), RECRUIT("Recruit"), SCHEDULE("Schedule"), RANKINGS("Top 25"), TEAM("Team"), CAREER("Career") }

sealed interface Screen {
    data object Title : Screen
    data object NewCareer : Screen
    data class Hub(val tab: HubTab = HubTab.WEEK) : Screen
    data object Practice : Screen
    data object GamePlan : Screen
    data object DepthChart : Screen
    data object LockerRoom : Screen
    data object PreGame : Screen
    data object Game : Screen
    data object PostGame : Screen
    data object Review : Screen
    data object Offseason : Screen
    data class PlayerDetail(val id: Int, val back: Screen) : Screen
    data class Prospect(val id: Int, val back: Screen) : Screen
    data object Staff : Screen
    data object Carousel : Screen
    data object Legacy : Screen
    data object Nil : Screen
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
    data class News(val back: Screen = Hub()) : Screen
    data class PreviewShow(val back: Screen = Hub()) : Screen
    data object Press : Screen
    data object Storylines : Screen
    /** Your own drawn plays. */
    data object Playbook : Screen
    data class PlayEditor(val offense: Boolean) : Screen
    /** Pick a school for the home-screen icon's colors. */
    data class AppIcon(val back: Screen) : Screen
    data class Honors(val tab: com.pocketcoach.app.ui.HonorsTab = com.pocketcoach.app.ui.HonorsTab.AWARDS) : Screen
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val store = SaveStore(app)
    val haptics = Haptics(app)
    val sound = Sound(app)
    val prefs = AppPrefs(app).also { it.load() }
    val clinic = ClinicProgress(app)

    /** Which save slot is open. */
    var slot by mutableIntStateOf(store.lastSlot)
        private set

    /** Slot list for the title screen; refreshed after saves and deletes. */
    var slots by mutableStateOf(store.slots())
        private set
    val pack: DataPack by lazy { DataPackLoader.load() }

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

    /** In a standalone game you are always the head coach. */
    val userIsHc: Boolean get() = exhibition != null || career?.role == Role.HC
    val playFast: Boolean get() = career?.settings?.playSpeedFast ?: false

    private fun saveEx() {
        exStore.save(exSave)
        exSave = exSave.copy()
    }

    fun startExhibition(cfg: ExhibitionConfig) {
        exhibition = cfg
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
            sound.gameStart(sim.userSide == com.pocketcoach.engine.sim.TeamSide.HOME && !sim.setup.neutralSite)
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
        screen = if (sim.isOver) Screen.PostGame else Screen.Game
    }

    /** Leave a standalone game without finishing it. */
    fun quitExhibition() {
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
        if (cfg.daily >= 0 && sim != null && sim.isOver) Exhibition.recordDaily(exSave, cfg.daily, won)
        saveEx()
        game = null
        sound.stop()
        if (again) { startExhibition(cfg.copy(seed = System.currentTimeMillis())); return }
        exhibition = null
        screen = when {
            cfg.historicId != null -> Screen.HistoricList
            cfg.scenarioId != null -> Screen.Scenarios
            else -> Screen.Exhibition()
        }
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
    fun playAgain() = finishExhibition(again = true)
    // ---------- play editor ----------

    /** The play open in the editor (not saved until the editor's Save). */
    var draftOffense by mutableStateOf<com.pocketcoach.engine.sim.CustomOffense?>(null)
    var draftDefense by mutableStateOf<com.pocketcoach.engine.sim.CustomDefense?>(null)
    var playbookOffenseTab by mutableStateOf(true)

    fun editOffense(p: com.pocketcoach.engine.sim.CustomOffense) { draftOffense = p; go(Screen.PlayEditor(true)) }
    fun editDefense(p: com.pocketcoach.engine.sim.CustomDefense) { draftDefense = p; go(Screen.PlayEditor(false)) }

    init {
        // Keep the chosen home-screen icon after an update that changes the icon set (off the main thread).
        prefs.iconTeam?.let { team -> Thread { IconSwitcher.apply(app, pack, team) }.start() }
        career = store.load(slot)
        career?.let { applySettings(it) }
    }

    private fun applySettings(c: Career) {
        haptics.enabled = c.settings.vibration
        sound.crowdVolume = c.settings.crowdVolume / 100f
        sound.bandVolume = c.settings.bandVolume / 100f
        sound.enabled = c.settings.sound
    }

    fun go(s: Screen) {
        haptics.tick()
        screen = s
    }

    /** Mutate the career, then redraw and autosave. */
    fun update(block: (Career) -> Unit) {
        val c = career ?: return
        block(c)
        applySettings(c)
        version++
        store.save(slot, c)
        slots = store.slots()
    }

    /** Open a save slot. A game left in progress picks up exactly where it was. */
    fun continueCareer(s: Int = slot) {
        val c = (if (s == slot) career else null) ?: store.load(s) ?: return
        slot = s
        store.lastSlot = s
        career = c
        applySettings(c)
        version++
        val resumed = SeasonEngine.resumeLiveGame(c)
        if (resumed != null) {
            exhibition = null
            game = resumed
            screen = if (resumed.isOver) Screen.PostGame else Screen.Game
            return
        }
        screen = when (c.phase) {
            SeasonPhase.REVIEW -> Screen.Review
            SeasonPhase.OFFSEASON -> Screen.Offseason
            else -> Screen.Hub()
        }
    }

    /** Slot chosen on the title screen for the next new career. */
    var newCareerSlot by mutableIntStateOf(1)
        private set

    fun newCareerIn(s: Int) {
        newCareerSlot = s
        go(Screen.NewCareer)
    }

    fun startCareer(mode: CareerMode, teamId: String, role: Role, difficulty: Difficulty) {
        val seed = System.currentTimeMillis()
        val c = SeasonEngine.newCareer(pack, mode, teamId, role, difficulty, seed)
        slot = newCareerSlot
        store.lastSlot = slot
        career = c
        game = null
        store.save(slot, c)
        slots = store.slots()
        applySettings(c)
        version++
        screen = Screen.Hub()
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

    /** Restore a backup file into [s] (an empty slot, or one the player agreed to replace). True on success. */
    fun importFrom(uri: android.net.Uri, s: Int): Boolean {
        val text = runCatching {
            getApplication<Application>().contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
        }.getOrNull() ?: return false
        store.importText(s, text) ?: return false
        if (s == slot) { career = null; game = null }
        slots = store.slots()
        return true
    }

    fun toTitle() {
        game = null
        exhibition = null
        slots = store.slots()
        screen = Screen.Title
    }

    // ---------- game day ----------

    fun startGame(mode: PlayMode, hcOffense: Boolean, hcDefense: Boolean) {
        update {
            it.settings.defaultMode = mode
            it.settings.hcCallsOffense = hcOffense
            it.settings.hcCallsDefense = hcDefense
            SeasonEngine.prepareForGame(it)
        }
        val c = career ?: return
        exhibition = null
        val sim = SeasonEngine.startLiveGame(c, mode, hcOffense, hcDefense)
        game = sim
        if (mode == PlayMode.QUICK_SIM) {
            sim.simToEnd()
            recordGame()
            screen = Screen.PostGame
        } else {
            recordGame()
            sound.gameStart(c.userGameThisWeek()?.homeId == c.userTeamId)
            screen = Screen.Game
        }
    }

    /** Save the game in progress (its inputs) so closing the app mid-game loses nothing. */
    fun recordGame() {
        val sim = game ?: return
        exhibition?.let { cfg ->
            exSave.live = ExhibitionLive(cfg, sim.actions.toMutableList())
            exStore.save(exSave)
            return
        }
        update { SeasonEngine.recordLiveGame(it, sim) }
    }

    fun simRestOfGame() {
        game?.simToEnd()
        recordGame()
        screen = Screen.PostGame
    }

    fun finishGame() {
        val sim = game ?: return
        if (exhibition != null) { finishExhibition(again = false); return }
        update { SeasonEngine.finishUserGame(it, sim) }
        game = null
        sound.stop()
        afterWeek()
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
    fun simAhead(target: SimTarget) {
        var report: SimReport? = null
        update { report = SimAhead.run(it, target) }
        simReport = report
        haptics.tick()
        afterWeek()
    }

    /** Offseason: let staff handle the portal and jump to Signing Day. */
    fun simToSigningDay() {
        update { SimAhead.toSigningDay(it) }
        screen = Screen.Offseason
    }

    /** Bye or postseason week without a user game. */
    fun advanceWeek() {
        update { SeasonEngine.endWeek(it) }
        afterWeek()
    }

    private fun afterWeek() {
        val c = career ?: return
        if (c.phase == SeasonPhase.REVIEW) {
            update { SeasonEngine.reviewSeason(it) }
            screen = Screen.Review
        } else {
            screen = Screen.Hub()
        }
    }

    /** Leave the season review: take a job (or stay) and start the offseason calendar. */
    fun beginOffseason(offer: JobOffer?) {
        update { SeasonEngine.beginOffseason(it, offer) }
        screen = Screen.Offseason
    }

    /** Next offseason step (portal, Signing Day, spring). Spring ends with the new season. */
    fun offseasonNext(springFocus: Focus? = null) {
        update { SeasonEngine.advanceOffseason(it, springFocus) }
        val c = career ?: return
        screen = if (c.phase == SeasonPhase.REGULAR) Screen.Hub() else Screen.Offseason
    }
}
