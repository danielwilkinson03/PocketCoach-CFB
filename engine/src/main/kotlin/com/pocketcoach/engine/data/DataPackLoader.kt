package com.pocketcoach.engine.data

import com.pocketcoach.engine.model.DataPack
import com.pocketcoach.engine.model.PackBowls
import com.pocketcoach.engine.model.PackPlayer
import com.pocketcoach.engine.model.PackPrograms
import com.pocketcoach.engine.model.PackRivalries
import com.pocketcoach.engine.model.PackSchedule
import com.pocketcoach.engine.model.PackVenues
import com.pocketcoach.engine.model.VenueInfo
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Loads the swappable data pack from engine resources (datapack/). All real school names, colors,
 * logos, rosters, schedules and bowls live only in that folder.
 */
object DataPackLoader {
    private val json = Json { ignoreUnknownKeys = true }

    fun text(name: String): String? =
        DataPackLoader::class.java.classLoader!!.getResourceAsStream("datapack/$name")?.bufferedReader()?.use { it.readText() }

    /** Raw bytes of a file in the pack (logos). */
    fun bytes(name: String): ByteArray? =
        DataPackLoader::class.java.classLoader!!.getResourceAsStream("datapack/$name")?.use { it.readBytes() }

    private val packCache by lazy { json.decodeFromString(DataPack.serializer(), text("teams.json") ?: error("datapack/teams.json missing")) }
    private val scheduleCache by lazy { text("schedule.json")?.let { json.decodeFromString(PackSchedule.serializer(), it) } }
    private val rosterCache by lazy {
        // A player listed twice (same name and position) is one player: keep the first listing.
        text("rosters.json")?.let { json.decodeFromString(MapSerializer(String.serializer(), ListSerializer(PackPlayer.serializer())), it) }
            ?.mapValues { (_, list) -> list.distinctBy { Triple(it.f, it.l, it.pos.uppercase()) } } ?: emptyMap()
    }
    private val bowlCache by lazy { text("bowls.json")?.let { json.decodeFromString(PackBowls.serializer(), it) } }
    private val proCache by lazy { text("nfl.json")?.let { json.decodeFromString(com.pocketcoach.engine.model.ProLeaguePack.serializer(), it) } ?: com.pocketcoach.engine.model.ProLeaguePack() }

    private val venueCache by lazy {
        text("venues.json")?.let { json.decodeFromString(PackVenues.serializer(), it).venues } ?: emptyList()
    }
    private val venueByName by lazy { venueCache.associateBy { it.name.lowercase() } }

    private val rivalryCache by lazy { text("rivalries.json")?.let { json.decodeFromString(PackRivalries.serializer(), it) } }
    private val futureCache by lazy { text("future_games.json")?.let { json.decodeFromString(com.pocketcoach.engine.model.PackFuture.serializer(), it) } ?: com.pocketcoach.engine.model.PackFuture() }
    private val programCache by lazy { text("programs.json")?.let { json.decodeFromString(PackPrograms.serializer(), it) } }

    fun load(): DataPack = packCache

    private val originsCache by lazy {
        text("recruit_origins.json")?.let { json.decodeFromString(com.pocketcoach.engine.model.RecruitOriginsPack.serializer(), it) }
            ?: com.pocketcoach.engine.model.RecruitOriginsPack(jucoPerCycle = 0, kickingPerCycle = 0, internationalPerCycle = 0)
    }

    /** Junior colleges, the punting academy and international pathways (recruit_origins.json). */
    fun recruitOrigins(): com.pocketcoach.engine.model.RecruitOriginsPack = originsCache
    fun venues(): List<VenueInfo> = venueCache
    /** A stadium by name ("Sanford Stadium"), or the main stadium in a city as a fallback. */
    fun venue(name: String, city: String = ""): VenueInfo? =
        venueByName[name.lowercase()].takeIf { name.isNotBlank() }
            ?: venueCache.filter { city.isNotBlank() && it.city.equals(city, ignoreCase = true) }.maxByOrNull { it.capacity }
    fun rivalries(): PackRivalries? = rivalryCache
    fun programs(): PackPrograms? = programCache
    fun schedule(): PackSchedule? = scheduleCache
    /** Real future non-conference games (empty when the pack has none). */
    fun future(): com.pocketcoach.engine.model.PackFuture = futureCache
    fun rosters(): Map<String, List<PackPlayer>> = rosterCache
    fun bowls(): PackBowls? = bowlCache
    /** The pro league (NFL teams) for the draft and pro careers. */
    fun proLeague(): com.pocketcoach.engine.model.ProLeaguePack = proCache
}
