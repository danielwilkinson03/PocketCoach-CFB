package com.pocketcoach.engine.model

import kotlinx.serialization.Serializable

/** Static school info from the data pack. Never hard-code school names in logic. */
@Serializable
data class TeamInfo(
    val id: String,
    val school: String,
    val nickname: String,
    val abbr: String,
    val conference: String,
    val primaryColor: String,
    val secondaryColor: String,
    val state: String,
    val prestige: Int,
)

@Serializable
data class ConferenceInfo(val name: String, val championshipGame: Boolean)

@Serializable
data class DataPack(
    val season: Int,
    val note: String = "",
    val conferences: List<ConferenceInfo>,
    val teams: List<TeamInfo>,
)

@Serializable
enum class Role(val label: String, val longLabel: String) {
    OC("OC", "Offensive Coordinator"),
    DC("DC", "Defensive Coordinator"),
    HC("HC", "Head Coach");

    val callsOffenseByDefault get() = this == OC || this == HC
    val callsDefenseByDefault get() = this == DC
}
