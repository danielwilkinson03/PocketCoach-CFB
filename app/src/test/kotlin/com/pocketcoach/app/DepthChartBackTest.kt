package com.pocketcoach.app

import org.junit.Assert.assertEquals
import org.junit.Test

/** The depth chart's back button must never point at a film room the depth chart itself opened (Dec 2026 loop bug). */
class DepthChartBackTest {
    @Test fun filmFromDepthChartAndBackDoesNotLoop() {
        // Team tab -> Depth chart: back goes to the Team tab.
        var back = depthChartBackFor(Screen.Hub(HubTab.TEAM), Screen.Hub())
        assertEquals(Screen.Hub(HubTab.TEAM), back)
        // Depth chart -> Film -> back to Depth chart: still back to the Team tab, not to Film.
        back = depthChartBackFor(Screen.FilmRoom(Screen.DepthChart), back)
        assertEquals(Screen.Hub(HubTab.TEAM), back)
        // ... and via a player's page opened from that film room.
        back = depthChartBackFor(Screen.PlayerDetail(1, Screen.FilmRoom(Screen.DepthChart)), back)
        assertEquals(Screen.Hub(HubTab.TEAM), back)
    }

    @Test fun depthChartOpenedFromFilmRoomGoesBackThere() {
        val film = Screen.FilmRoom(Screen.Hub(HubTab.TEAM))
        assertEquals(film, depthChartBackFor(film, Screen.Hub()))
        assertEquals(Screen.Hub(), depthChartBackFor(Screen.Practice, film))
    }
}
