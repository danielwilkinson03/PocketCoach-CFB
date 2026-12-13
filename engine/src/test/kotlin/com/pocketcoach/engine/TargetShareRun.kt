package com.pocketcoach.engine

import org.junit.Test

class TargetShareRun {
    @Test fun run() {
        val n = System.getenv("TS_GAMES")?.toInt() ?: return
        println("TARGETSHARE\n" + TargetShareMeasure.measure(n))
    }
}
