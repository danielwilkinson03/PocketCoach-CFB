package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.sim.DefLook
import com.pocketcoach.engine.sim.OffenseCall
import com.pocketcoach.engine.sim.PlayContext
import com.pocketcoach.engine.sim.PlayResolver
import com.pocketcoach.engine.sim.Playbook
import com.pocketcoach.engine.sim.TeamFactory
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.random.Random
import kotlin.test.Test

/** Writes a few plays' movement to build/anim/ so they can be looked at as images (only when DUMP_ANIM is set). */
class AnimDumpTest {
    @Test
    fun dump() {
        if (System.getenv("DUMP_ANIM") == null) return
        val pack = DataPackLoader.load()
        val home = TeamFactory.aiTeam(pack.teams.first { it.id == "ohio-state" }, 1L, 2026, idBase = 100_000)
        val away = TeamFactory.aiTeam(pack.teams.first { it.id == "michigan" }, 1L, 2026, idBase = 200_000)
        val out = File("build/anim").apply { mkdirs() }
        val pairs = listOf("inside_zone" to "c3_sky", "power_o" to "robber_44", "toss" to "c2_zone", "mesh" to "c1_press",
            "four_verts" to "c3_sky", "smash" to "c2_zone", "rb_screen" to "c0_blitz", "pa_post" to "pinch", "stick" to "c4", "zone_read" to "fire_zone")
        for ((o, d) in pairs) for (seed in 1..2) {
            val r = PlayResolver(Random(seed * 31 + o.hashCode()))
            val ctx = PlayContext(home, away, OffenseCall(Playbook.off(o)), Playbook.def(d), 35, 1, 10, 0.2, 0.0, 0.0)
            val res = r.resolve(ctx, DefLook.of(Playbook.def(d).category, emptySet()))
            val a = res.anim ?: continue
            File(out, "${o}_${d}_$seed.json").writeText(Json.encodeToString(mapOf("text" to Json.encodeToString(res.text), "anim" to Json.encodeToString(a))))
        }
    }
}
