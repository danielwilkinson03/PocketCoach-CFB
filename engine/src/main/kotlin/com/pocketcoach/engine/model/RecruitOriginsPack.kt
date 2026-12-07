package com.pocketcoach.engine.model

import kotlinx.serialization.Serializable

/** datapack/recruit_origins.json: where junior college and international recruits come from. */
@Serializable
data class RecruitOriginsPack(
    val jucoPerCycle: Int = 30,
    val kickingPerCycle: Int = 8,
    val internationalPerCycle: Int = 10,
    val jucos: List<PackJuco> = emptyList(),
    val kickingAcademy: PackCountry? = null,
    val countries: List<PackCountry> = emptyList(),
)

@Serializable
data class PackJuco(val name: String, val state: String, val weight: Int = 1)

@Serializable
data class PackCountry(
    val name: String,
    val code: String,
    /** For the punting academy: the country it is in. */
    val country: String = "",
    val weight: Int = 1,
    val pathway: String = "",
    val positions: List<String> = emptyList(),
    val first: List<String> = emptyList(),
    val last: List<String> = emptyList(),
)
