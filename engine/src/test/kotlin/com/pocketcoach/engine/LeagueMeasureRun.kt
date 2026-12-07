package com.pocketcoach.engine

import kotlin.test.Test

/** Long multi-decade run, only when LEAGUE_YEARS is set: `LEAGUE_YEARS=30 ./gradlew -PengineOnly=true :engine:test --tests '*LeagueMeasureRun*' -i`. */
class LeagueMeasureRun {
    @Test
    fun longCareer() {
        val years = System.getenv("LEAGUE_YEARS")?.toIntOrNull() ?: return
        val seed = System.getenv("LEAGUE_SEED")?.toLongOrNull() ?: 21L
        val t0 = System.currentTimeMillis()
        val r = LeagueMeasure.run(years, seed)
        println("LEAGUE " + r.summary().replace("\n", "\nLEAGUE "))
        println("LEAGUE took ${(System.currentTimeMillis() - t0) / 1000}s")
    }
}
