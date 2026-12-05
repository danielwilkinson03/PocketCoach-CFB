package com.pocketcoach.engine.data

import com.pocketcoach.engine.model.DataPack
import kotlinx.serialization.json.Json

/**
 * Loads the swappable team data pack from engine resources (datapack/teams.json).
 * All real school names and colors live only in that file.
 */
object DataPackLoader {
    private val json = Json { ignoreUnknownKeys = true }

    fun load(): DataPack {
        val stream = DataPackLoader::class.java.classLoader!!.getResourceAsStream("datapack/teams.json")
            ?: error("datapack/teams.json missing")
        return stream.bufferedReader().use { json.decodeFromString(DataPack.serializer(), it.readText()) }
    }
}
