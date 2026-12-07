package com.pocketcoach.engine.save

import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.DevTrait
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Ratings
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * Saves a list of players as one short line each instead of a full JSON object, so the save can carry every
 * computer team's roster (about 11,000 players) without growing past a megabyte or so. Game-day state (energy,
 * injuries, morale, start streaks) is not kept: computer players start every season fresh.
 *
 * Line format: id|first|last|position|year|redshirted|state|potential|devTrait|height|weight|jersey|30 ratings
 */
object CompactPlayers : KSerializer<List<Player>> {
    private val lines = ListSerializer(String.serializer())
    override val descriptor: SerialDescriptor = lines.descriptor

    override fun serialize(encoder: Encoder, value: List<Player>) = encoder.encodeSerializableValue(lines, value.map(::encode))
    override fun deserialize(decoder: Decoder): List<Player> = decoder.decodeSerializableValue(lines).mapNotNull(::decode)

    fun encode(p: Player): String {
        val r = p.ratings
        val ratings = listOf(
            r.speed, r.acceleration, r.strength, r.agility, r.stamina, r.injury, r.awareness,
            r.throwPower, r.shortAccuracy, r.deepAccuracy, r.decisions,
            r.carrying, r.vision, r.elusiveness, r.catching, r.routeRunning, r.release, r.blocking,
            r.runBlock, r.passBlock, r.blockShedding, r.tackling, r.passRush, r.runStop,
            r.manCoverage, r.zoneCoverage, r.ballSkills, r.kickPower, r.kickAccuracy,
        ).joinToString(",")
        return listOf(
            p.id, clean(p.firstName), clean(p.lastName), p.position.name, p.year.name, if (p.redshirted) 1 else 0,
            clean(p.homeState), p.potential, p.devTrait.name, p.height, p.weight, p.jersey, ratings,
        ).joinToString("|")
    }

    fun decode(line: String): Player? = runCatching {
        val f = line.split('|')
        val v = f[12].split(',').map { it.toInt() }
        val r = Ratings(
            speed = v[0], acceleration = v[1], strength = v[2], agility = v[3], stamina = v[4], injury = v[5], awareness = v[6],
            throwPower = v[7], shortAccuracy = v[8], deepAccuracy = v[9], decisions = v[10],
            carrying = v[11], vision = v[12], elusiveness = v[13], catching = v[14], routeRunning = v[15], release = v[16], blocking = v[17],
            runBlock = v[18], passBlock = v[19], blockShedding = v[20], tackling = v[21], passRush = v[22], runStop = v[23],
            manCoverage = v[24], zoneCoverage = v[25], ballSkills = v[26], kickPower = v[27], kickAccuracy = v[28],
        )
        Player(
            id = f[0].toInt(), firstName = f[1], lastName = f[2], position = Position.valueOf(f[3]),
            year = ClassYear.valueOf(f[4]), redshirted = f[5] == "1", homeState = f[6], ratings = r,
            potential = f[7].toInt(), devTrait = DevTrait.valueOf(f[8]), height = f[9].toInt(), weight = f[10].toInt(), jersey = f[11].toInt(),
        )
    }.getOrNull()

    private fun clean(s: String) = s.replace('|', '/')
}
