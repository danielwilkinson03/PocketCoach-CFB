package com.pocketcoach.app

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Real recordings for game day. Two sources:
 *  - Recordings bundled in the app (assets/sounds, listed in manifest.json): free, public-domain or
 *    Creative Commons crowd, drumline and fight-song recordings, fetched by tools/audio (see CLAUDE.md).
 *  - "My sounds": audio files the player adds on the phone for any school (fight song, chants, crowd).
 *    They are copied into the app's private storage and never leave the phone.
 * A player-added file always wins over a bundled one. Anything missing falls back to the synthesized sound.
 */
class SoundBank(context: Context) {
    private val app = context.applicationContext
    val manifest: SoundManifest = runCatching {
        app.assets.open("sounds/manifest.json").use { json.decodeFromString(SoundManifest.serializer(), it.readBytes().decodeToString()) }
    }.getOrDefault(SoundManifest())

    /** Decoded clips for one game. */
    class GameClips(
        val beds: List<ShortArray>,
        val cheers: List<ShortArray>,
        val roars: List<ShortArray>,
        val groans: List<ShortArray>,
        val boos: List<ShortArray>,
        val cadences: List<ShortArray>,
        val homeFight: ShortArray?,
        val awayFight: ShortArray?,
        val homeChants: List<ShortArray>,
        val awayChants: List<ShortArray>,
        val genericChants: List<ShortArray>,
    )

    /** Decode everything one game needs. Slow (a second or two): call it off the main thread. */
    fun load(homeId: String?, awayId: String?, rate: Int): GameClips {
        fun bundled(paths: List<String>, max: Float = 60f) = paths.mapNotNull { PcmDecoder.decodeAsset(app.assets, "sounds/$it", rate, max) }
        fun mine(teamId: String?, kind: MyKind) = teamId?.let { myFiles(it, kind) }.orEmpty().mapNotNull { PcmDecoder.decodeFile(it, rate, kind.maxSeconds) }
        val c = manifest.crowd
        val myBeds = mine(homeId, MyKind.CROWD)
        return GameClips(
            beds = myBeds.ifEmpty { bundled(c.bed, 90f) },
            cheers = bundled(c.cheer, 12f),
            roars = bundled(c.roar, 12f),
            groans = bundled(c.groan, 8f),
            boos = bundled(c.boo, 8f),
            cadences = bundled(manifest.band.cadence, 30f),
            homeFight = mine(homeId, MyKind.FIGHT).firstOrNull() ?: homeId?.let { manifest.fight[it] }?.let { PcmDecoder.decodeAsset(app.assets, "sounds/${it.file}", rate, 75f) },
            awayFight = mine(awayId, MyKind.FIGHT).firstOrNull() ?: awayId?.let { manifest.fight[it] }?.let { PcmDecoder.decodeAsset(app.assets, "sounds/${it.file}", rate, 40f) },
            homeChants = mine(homeId, MyKind.CHANT),
            awayChants = mine(awayId, MyKind.CHANT),
            genericChants = bundled(c.chant, 15f),
        )
    }

    // ---------- My sounds (added on the phone) ----------

    enum class MyKind(val prefix: String, val label: String, val max: Int, val maxSeconds: Float) {
        FIGHT("fight", "Fight song", 1, 75f),
        CHANT("chant", "Chants and cheers", 6, 15f),
        CROWD("crowd", "Home crowd noise", 1, 90f),
    }

    private fun dir(teamId: String) = File(app.filesDir, "my_sounds/$teamId")

    fun myFiles(teamId: String, kind: MyKind): List<File> =
        dir(teamId).listFiles { f -> f.name.startsWith(kind.prefix + "_") }?.sortedBy { it.name }.orEmpty()

    /** Display name the player gave the file (its original name), from the stored file name. */
    fun displayName(f: File) = f.name.substringAfter('_').substringAfter('_')

    /** Copy a file the player picked into private storage. Returns false if it can't be read or isn't audio. */
    fun addMine(teamId: String, kind: MyKind, uri: Uri): Boolean = runCatching {
        val resolver = app.contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: "sound"
        val safe = name.replace(Regex("[^A-Za-z0-9._ -]"), "_").take(60)
        val d = dir(teamId).apply { mkdirs() }
        val existing = myFiles(teamId, kind)
        val out = File(d, "${kind.prefix}_${System.currentTimeMillis()}_$safe")
        // Copy and check the new file first: a file that can't be read or decoded never costs a good one.
        val ok = runCatching {
            resolver.openInputStream(uri)!!.use { input -> out.outputStream().use { input.copyTo(it) } }
            PcmDecoder.decodeFile(out, 22050, 2f) != null
        }.getOrDefault(false)
        if (!ok) {
            out.delete()
            false
        } else {
            // Only now make room: the oldest go once the kind is over its limit.
            if (existing.size >= kind.max) existing.take(existing.size - kind.max + 1).forEach { it.delete() }
            true
        }
    }.getOrDefault(false)

    fun removeMine(f: File) { f.delete() }

    /** Schools that have any player-added sound. */
    fun teamsWithMine(): Set<String> = File(app.filesDir, "my_sounds").listFiles()?.filter { (it.listFiles()?.size ?: 0) > 0 }?.map { it.name }?.toSet().orEmpty()

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
    }
}

@Serializable
data class SoundManifest(
    val crowd: CrowdSet = CrowdSet(),
    val band: BandSet = BandSet(),
    /** School id -> its bundled fight song recording. */
    val fight: Map<String, FightSong> = emptyMap(),
    /** Who made each bundled recording and its license, shown on the sound credits screen. */
    val credits: List<Credit> = emptyList(),
)

@Serializable
data class CrowdSet(
    val bed: List<String> = emptyList(),
    val cheer: List<String> = emptyList(),
    val roar: List<String> = emptyList(),
    val groan: List<String> = emptyList(),
    val boo: List<String> = emptyList(),
    val chant: List<String> = emptyList(),
)

@Serializable
data class BandSet(val cadence: List<String> = emptyList())

@Serializable
data class FightSong(val file: String, val title: String, val performer: String = "")

@Serializable
data class Credit(val file: String, val title: String, val author: String, val license: String, val source: String)
