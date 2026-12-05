package com.pocketcoach.app

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.DataPack
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.JobOffer
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode

enum class HubTab(val label: String) { WEEK("Week"), SCHEDULE("Schedule"), RANKINGS("Rankings"), TEAM("Team"), CAREER("Career") }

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
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val store = SaveStore(app)
    val haptics = Haptics(app)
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

    val hasSave get() = store.exists()

    init {
        career = store.load()
        career?.let { haptics.enabled = it.settings.vibration }
    }

    fun go(s: Screen) {
        haptics.tick()
        screen = s
    }

    /** Mutate the career, then redraw and autosave. */
    fun update(block: (Career) -> Unit) {
        val c = career ?: return
        block(c)
        haptics.enabled = c.settings.vibration
        version++
        store.save(c)
    }

    fun continueCareer() {
        val c = career ?: store.load() ?: return
        career = c
        screen = when (c.phase) {
            SeasonPhase.REVIEW -> Screen.Review
            SeasonPhase.OFFSEASON -> Screen.Offseason
            else -> Screen.Hub()
        }
    }

    fun startCareer(mode: CareerMode, teamId: String, role: Role, difficulty: Difficulty) {
        val seed = System.currentTimeMillis()
        val c = SeasonEngine.newCareer(pack, mode, teamId, role, difficulty, seed)
        career = c
        store.save(c)
        version++
        screen = Screen.Hub()
    }

    fun deleteCareer() {
        store.delete()
        career = null
        game = null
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
        val sim = GameSim(SeasonEngine.gameSetup(c, mode, hcOffense, hcDefense))
        game = sim
        if (mode == PlayMode.QUICK_SIM) {
            sim.simToEnd()
            screen = Screen.PostGame
        } else {
            screen = Screen.Game
        }
    }

    fun simRestOfGame() {
        game?.simToEnd()
        screen = Screen.PostGame
    }

    fun finishGame() {
        val sim = game ?: return
        update { SeasonEngine.finishUserGame(it, sim) }
        game = null
        afterWeek()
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

    fun toOffseason() {
        update { it.phase = SeasonPhase.OFFSEASON }
        screen = Screen.Offseason
    }

    fun startNextSeason(offer: JobOffer?) {
        update { SeasonEngine.runOffseason(it, offer) }
        screen = Screen.Hub()
    }
}
