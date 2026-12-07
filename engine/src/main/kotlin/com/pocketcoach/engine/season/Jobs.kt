package com.pocketcoach.engine.season

import com.pocketcoach.engine.model.Role
import kotlin.random.Random

/** The coaching carousel: offers after the season, based on reputation vs school prestige. */
object Jobs {
    fun offers(c: Career): List<JobOffer> {
        val rng = Random(c.worldSeed + c.season * 53L)
        val current = c.userSeason.prestige
        val rep = c.reputation
        val pool = c.teams.filter { it.id != c.userTeamId }
        val result = mutableListOf<JobOffer>()
        if (c.fired) {
            // A fired coach always lands somewhere: weaker programs first, then the smallest openings in the country.
            val role = if (c.role == Role.HC) Role.OC else c.role
            val picks = pool.filter { it.prestige < current - 10 }.shuffled(rng).take(3).toMutableList()
            for (t in pool.sortedBy { it.prestige }) {
                if (picks.size >= 3) break
                if (t !in picks) picks += t
            }
            picks.forEach { result += JobOffer(it.id, role, "A fresh start after a tough exit.") }
            return result
        }
        // Coordinators who win get head coaching offers at smaller schools.
        if (c.role != Role.HC && rep >= 50) {
            pool.filter { it.prestige <= rep - 15 }.shuffled(rng).sortedByDescending { RivalCoaches.isOpen(c, it.id) }.take(1).forEach {
                result += JobOffer(it.id, Role.HC, "They want you to run the whole program.")
            }
        }
        // Bigger programs in the same role. Big head coaching jobs only call coaches with a big name; a hot
        // coordinator can jump a little further because the head coach's name is on the program.
        val reach = if (c.role == Role.HC) 12 else 20
        // Head coaching offers come first from schools that just fired or lost their coach.
        pool.filter { it.prestige in (current + 3)..(rep + reach) }.shuffled(rng)
            .sortedByDescending { c.role == Role.HC && RivalCoaches.isOpen(c, it.id) }.take(if (rep >= 40) 2 else 1).forEach {
            result += JobOffer(it.id, c.role, "A step up: bigger stage, bigger expectations.")
        }
        return result.distinctBy { it.teamId }.take(3)
    }
}
