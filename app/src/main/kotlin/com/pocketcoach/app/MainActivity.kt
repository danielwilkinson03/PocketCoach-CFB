package com.pocketcoach.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.pocketcoach.app.ui.DepthChartScreen
import com.pocketcoach.app.ui.GamePlanScreen
import com.pocketcoach.app.ui.GameScreen
import com.pocketcoach.app.ui.HubScreen
import com.pocketcoach.app.ui.LockerRoomScreen
import com.pocketcoach.app.ui.NewCareerScreen
import com.pocketcoach.app.ui.OffseasonScreen
import com.pocketcoach.app.ui.Pc
import com.pocketcoach.app.ui.PlayerDetailScreen
import com.pocketcoach.app.ui.PocketCoachTheme
import com.pocketcoach.app.ui.Fo
import com.pocketcoach.app.ui.LocalStudio
import com.pocketcoach.app.ui.LocalAccent
import com.pocketcoach.app.ui.AppTheme
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsTopHeight
import com.pocketcoach.engine.model.TeamTheme
import com.pocketcoach.engine.model.ThemeColors
import androidx.compose.runtime.CompositionLocalProvider
import com.pocketcoach.app.ui.PostGameScreen
import com.pocketcoach.app.ui.PracticeScreen
import com.pocketcoach.app.ui.PreGameScreen
import com.pocketcoach.app.ui.ReviewScreen
import com.pocketcoach.app.ui.TitleScreen

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onPause() {
        super.onPause()
        // A game's latest snaps may still be waiting to be saved (see AppViewModel.recordGame): save them first.
        vm.saveGameNow()
        // Saves are written in the background; finish them now in case the app is closed from here.
        vm.store.flush()
    }

    override fun onStop() {
        super.onStop()
        vm.sound.stop()
        vm.announcer.stop()
        vm.saveGameNow()
        // Safe while a simulation runs in the background: only saves encoded before it started are waiting, and its
        // own save is queued on the main thread once it has finished (see AppViewModel.runSlow).
        vm.store.flush()
    }

    override fun onStart() {
        super.onStart()
        if (vm.screen == Screen.Game) vm.sound.resumeBed()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        openFromReminder(intent)
    }

    /** Tapping the daily reminder opens today's Historic Moment (see reminder/DailyReminder). */
    private fun openFromReminder(intent: android.content.Intent?) {
        if (intent?.getBooleanExtra(com.pocketcoach.app.reminder.DailyReminder.EXTRA_OPEN_DAILY, false) != true) return
        intent.removeExtra(com.pocketcoach.app.reminder.DailyReminder.EXTRA_OPEN_DAILY)
        vm.openDailyFromReminder()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Keep the daily reminder's alarm in step with the setting (it's lost if the app was force-stopped).
        com.pocketcoach.app.reminder.DailyReminder.sync(this)
        if (savedInstanceState == null) openFromReminder(intent)
        setContent {
            PocketCoachTheme {
                val busy = vm.busyLabel != null
                val game = vm.screen == Screen.Game && !busy
                // While a simulation runs nothing reads the career (it is being changed on another thread): keep the colors.
                if (!busy) AppTheme.use(themeFor(vm, vm.screen))
                Box(Modifier.fillMaxSize().background(if (game) Pc.NavyDark else Fo.NavyDark)) {
                    // The status bar area takes the top bar's color, so the school's header runs to the top edge.
                    if (!game) Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.safeDrawing).background(Fo.Bar))
                    Box(Modifier.fillMaxSize().safeDrawingPadding().background(if (game) Pc.Navy else Fo.Navy)) {
                        App(vm)
                    }
                }
            }
        }
    }
}

/**
 * Menus outside a career (title, new career, exhibitions, historic moments, the clinic from the title)
 * wear the menu look; everything inside a career wears the coached school's colors.
 */
fun themeFor(vm: AppViewModel, s: Screen): ThemeColors {
    val menu = when (s) {
        Screen.Title, Screen.NewCareer, Screen.Scenarios, Screen.HistoricList -> true
        is Screen.HistoricBrief, is Screen.Exhibition -> true
        // A standalone game (exhibition, scenario, Historic Moment) and its box score aren't part of a career.
        Screen.Game, Screen.PostGame -> vm.exhibition != null
        is Screen.AppIcon -> s.back == Screen.Title
        is Screen.HomeWidget -> s.back == Screen.Title
        is Screen.MySounds -> s.back == Screen.Title
        is Screen.Clinic -> s.back == Screen.Title
        is Screen.ClinicLesson -> s.back == Screen.Title || s.back == Screen.Clinic(Screen.Title)
        is Screen.ClinicDrill -> s.back == Screen.Title || s.back == Screen.Clinic(Screen.Title)
        else -> false
    }
    // A retired coach's yearbook wears the colors of the last school he coached.
    if (s is Screen.Yearbook) vm.openYearbook?.let { return TeamTheme.of(it.info(it.finalTeamId)) }
    val team = vm.career?.userTeam
    return if (menu || team == null) TeamTheme.DEFAULT_MENU.colors else TeamTheme.of(team)
}

@Composable
fun App(vm: AppViewModel) {
    // A slow simulation is running in the background: draw only the "Simulating..." screen, and swallow back.
    val busyLabel = vm.busyLabel
    if (busyLabel != null) {
        BackHandler { }
        CompositionLocalProvider(LocalStudio provides true, LocalAccent provides Fo.Accent) {
            com.pocketcoach.app.ui.SimulatingScreen(busyLabel)
        }
        return
    }
    vm.busyError?.let { msg ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { vm.busyError = null },
            text = { androidx.compose.material3.Text(msg, style = com.pocketcoach.app.ui.FoType.body) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { vm.busyError = null }) {
                    androidx.compose.material3.Text("OK", style = com.pocketcoach.app.ui.FoType.label.copy(color = Fo.Accent))
                }
            },
            containerColor = Fo.Card,
        )
    }
    val s = vm.screen
    // System back goes to the natural parent screen. The game screen handles back itself (it pauses).
    val parent: Screen? = when (s) {
        Screen.Title -> null
        Screen.NewCareer -> Screen.Title
        is Screen.Hub -> if (s.tab != HubTab.WEEK) Screen.Hub() else null
        Screen.Practice, Screen.GamePlan, Screen.OpponentFilm, Screen.LockerRoom, Screen.BowlPrep, Screen.PreGame -> Screen.Hub()
        // Same as its header's back arrow: the screen it was opened from.
        is Screen.InjuryReport -> s.back
        Screen.DepthChart -> vm.depthChartBack
        is Screen.PlayerDetail -> s.back
        is Screen.Prospect -> s.back
        Screen.Nil -> Screen.Hub(HubTab.RECRUIT)
        Screen.Payroll -> Screen.Hub(HubTab.RECRUIT)
        is Screen.Pipelines -> s.back
        Screen.Staff -> if (vm.career?.phase == com.pocketcoach.engine.season.SeasonPhase.OFFSEASON) Screen.Offseason else Screen.Hub(HubTab.CAREER)
        is Screen.CoachingTree -> s.back
        Screen.Carousel -> Screen.Review
        is Screen.Interview -> Screen.Carousel
        Screen.Scenarios -> Screen.Title
        Screen.HistoricList -> Screen.Title
        is Screen.HistoricBrief -> if (s.daily) Screen.Title else Screen.HistoricList
        is Screen.Exhibition -> if (s.scenarioId != null) Screen.Scenarios else Screen.Title
        Screen.Highlights -> Screen.Hub()
        is Screen.CallSheet -> s.back
        is Screen.Pros -> s.back
        is Screen.ProPlayer -> s.back
        is Screen.Clinic -> s.back
        is Screen.ClinicLesson -> s.back
        is Screen.ClinicDrill -> s.back
        Screen.Facilities -> vm.career?.let { com.pocketcoach.app.ui.facilitiesBack(it) }
        is Screen.Positions -> if (s.playerId != null) Screen.Positions() else Screen.Offseason
        Screen.AthleticDirector -> vm.career?.let { com.pocketcoach.app.ui.adBack(it) }
        Screen.FutureSchedule -> vm.career?.let { com.pocketcoach.app.ui.futureScheduleBack(it) }
        Screen.Rulebook -> vm.career?.let { com.pocketcoach.app.ui.rulebookBack(it) }
        is Screen.News -> s.back
        is Screen.PreviewShow -> s.back
        is Screen.SigningShow -> s.back
        is Screen.Fans -> s.back
        is Screen.Committee -> s.back
        is Screen.RivalryWeek -> s.back
        Screen.Press, Screen.Storylines -> Screen.Hub()
        Screen.Legacy -> Screen.Hub(HubTab.CAREER)
        Screen.Conferences -> Screen.Hub(HubTab.CAREER)
        Screen.RivalCoaches -> Screen.Hub(HubTab.CAREER)
        is Screen.RivalCoach -> s.back
        Screen.CoachProfile -> Screen.Hub(HubTab.CAREER)
        Screen.Playbook -> Screen.Hub(HubTab.TEAM)
        is Screen.Honors -> Screen.Hub(HubTab.CAREER)
        is Screen.Scrapbook -> s.back
        is Screen.YearbookPage -> s.back
        Screen.Grades -> Screen.Hub(HubTab.CAREER)
        is Screen.AppIcon -> s.back
        is Screen.HomeWidget -> s.back
        is Screen.MySounds -> s.back
        is Screen.FilmRoom -> s.back
        is Screen.Yearbook -> Screen.Title
        else -> null
    }
    if (parent != null) BackHandler { vm.go(parent) }
    // Every screen but the game itself uses the Front Office look, in the coached school's colors (see themeFor).
    CompositionLocalProvider(LocalStudio provides (s != Screen.Game), LocalAccent provides Fo.Accent) {
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
            Screens(vm, s)
            // The guided first week's tip for this screen (the game screen shows its own, so it can stop the clocks).
            if (s != Screen.Game) com.pocketcoach.app.ui.GuideOverlay(vm, com.pocketcoach.app.ui.guideSpotOf(s))
        }
    }
}

@Composable
private fun Screens(vm: AppViewModel, s: Screen) {
    when (s) {
        Screen.Title -> TitleScreen(vm)
        Screen.NewCareer -> NewCareerScreen(vm)
        is Screen.Hub -> HubScreen(vm, s.tab)
        Screen.Practice -> PracticeScreen(vm)
        Screen.GamePlan -> GamePlanScreen(vm)
        Screen.OpponentFilm -> com.pocketcoach.app.ui.OpponentFilmScreen(vm)
        Screen.DepthChart -> DepthChartScreen(vm)
        Screen.LockerRoom -> LockerRoomScreen(vm)
        is Screen.InjuryReport -> com.pocketcoach.app.ui.InjuryReportScreen(vm, s)
        Screen.BowlPrep -> com.pocketcoach.app.ui.BowlPrepScreen(vm)
        Screen.PreGame -> PreGameScreen(vm)
        Screen.Game -> GameScreen(vm)
        Screen.PostGame -> PostGameScreen(vm)
        Screen.Grades -> com.pocketcoach.app.ui.GradesScreen(vm)
        Screen.Review -> ReviewScreen(vm)
        Screen.Offseason -> OffseasonScreen(vm)
        is Screen.PlayerDetail -> PlayerDetailScreen(vm, s.id, s.back)
        is Screen.Prospect -> com.pocketcoach.app.ui.ProspectScreen(vm, s.id, s.back)
        Screen.Nil -> com.pocketcoach.app.ui.NilScreen(vm)
        Screen.Payroll -> com.pocketcoach.app.ui.PayrollScreen(vm)
        is Screen.Pipelines -> com.pocketcoach.app.ui.PipelinesScreen(vm, s.back)
        Screen.Staff -> com.pocketcoach.app.ui.StaffScreen(vm)
        is Screen.CoachingTree -> com.pocketcoach.app.ui.CoachingTreeScreen(vm, s.back)
        Screen.Carousel -> com.pocketcoach.app.ui.CarouselScreen(vm)
        is Screen.Interview -> com.pocketcoach.app.ui.InterviewScreen(vm, s.teamId)
        Screen.Scenarios -> com.pocketcoach.app.ui.ScenariosScreen(vm)
        Screen.HistoricList -> com.pocketcoach.app.ui.HistoricListScreen(vm)
        is Screen.HistoricBrief -> com.pocketcoach.app.ui.HistoricBriefScreen(vm, s.id, s.daily)
        is Screen.Exhibition -> com.pocketcoach.app.ui.ExhibitionScreen(vm, s.scenarioId)
        Screen.Highlights -> com.pocketcoach.app.ui.HighlightsScreen(vm)
        is Screen.CallSheet -> com.pocketcoach.app.ui.CallSheetScreen(vm, s.back)
        is Screen.Pros -> com.pocketcoach.app.ui.ProsScreen(vm, s.back)
        is Screen.ProPlayer -> com.pocketcoach.app.ui.ProPlayerScreen(vm, s.id, s.back)
        is Screen.Clinic -> com.pocketcoach.app.ui.ClinicHomeScreen(vm, s.back)
        is Screen.ClinicLesson -> com.pocketcoach.app.ui.ClinicLessonScreen(vm, s.id, s.back)
        is Screen.ClinicDrill -> com.pocketcoach.app.ui.ClinicDrillScreen(vm, s.kind, s.back)
        Screen.Facilities -> com.pocketcoach.app.ui.FacilitiesScreen(vm)
        is Screen.Positions -> com.pocketcoach.app.ui.PositionChangesScreen(vm, s.playerId)
        Screen.AthleticDirector -> com.pocketcoach.app.ui.AthleticDirectorScreen(vm)
        Screen.FutureSchedule -> com.pocketcoach.app.ui.FutureScheduleScreen(vm)
        Screen.Rulebook -> com.pocketcoach.app.ui.RulebookScreen(vm)
        is Screen.News -> com.pocketcoach.app.ui.NewsScreen(vm, s.back)
        is Screen.PreviewShow -> com.pocketcoach.app.ui.PreviewShowScreen(vm, s.back)
        is Screen.SigningShow -> com.pocketcoach.app.ui.SigningShowScreen(vm, s.national, s.back)
        is Screen.Fans -> com.pocketcoach.app.ui.FanPulseScreen(vm, s.back)
        is Screen.Committee -> com.pocketcoach.app.ui.CommitteeScreen(vm, s.back)
        Screen.Press -> com.pocketcoach.app.ui.PressScreen(vm)
        Screen.Storylines -> com.pocketcoach.app.ui.StorylinesScreen(vm)
        is Screen.RivalryWeek -> com.pocketcoach.app.ui.RivalryWeekScreen(vm, s.back)
        Screen.Legacy -> com.pocketcoach.app.ui.LegacyScreen(vm)
        Screen.Conferences -> com.pocketcoach.app.ui.ConferencesScreen(vm)
        Screen.RivalCoaches -> com.pocketcoach.app.ui.RivalCoachesScreen(vm)
        is Screen.RivalCoach -> com.pocketcoach.app.ui.RivalCoachScreen(vm, s.id, s.back)
        Screen.CoachProfile -> com.pocketcoach.app.ui.CoachProfileScreen(vm)
        Screen.Playbook -> com.pocketcoach.app.ui.PlaybookScreen(vm)
        is Screen.PlayEditor -> com.pocketcoach.app.ui.PlayEditorScreen(vm, s.offense)
        is Screen.Honors -> com.pocketcoach.app.ui.HonorsScreen(vm, s.tab)
        is Screen.AppIcon -> com.pocketcoach.app.ui.AppIconScreen(vm, s.back)
        is Screen.HomeWidget -> com.pocketcoach.app.ui.HomeWidgetScreen(vm, s.back)
        is Screen.MySounds -> com.pocketcoach.app.ui.MySoundsScreen(vm, s.back)
        is Screen.FilmRoom -> com.pocketcoach.app.ui.FilmRoomScreen(vm, s.back)
        is Screen.Yearbook -> com.pocketcoach.app.ui.YearbookScreen(vm, s.id, s.fresh)
        is Screen.Scrapbook -> com.pocketcoach.app.ui.ScrapbookScreen(vm, s.back)
        is Screen.YearbookPage -> com.pocketcoach.app.ui.YearbookPageScreen(vm, s.season, s.back)
    }
}
