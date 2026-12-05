package com.pocketcoach.app

import android.content.Context
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import java.io.File

/** What the save-slot list shows without loading a whole career. */
data class SlotInfo(val slot: Int, val title: String, val detail: String, val updated: Long)

/**
 * Save slots in the app's private storage (career_slot1.json ... career_slot5.json), each with a small
 * ".meta" summary for the slot list. Writes go to a temp file first so a crash can't corrupt a save.
 * The single save from version 0.1 (career.json) is moved into slot 1 the first time this runs.
 */
class SaveStore(context: Context) {
    private val dir = context.filesDir
    private fun file(slot: Int) = File(dir, "career_slot$slot.json")
    private fun meta(slot: Int) = File(dir, "career_slot$slot.meta")
    private val lastFile = File(dir, "last_slot")

    init {
        val legacy = File(dir, "career.json")
        if (legacy.exists() && !file(1).exists()) {
            legacy.renameTo(file(1))
            load(1)?.let { writeMeta(1, it) }
        }
    }

    fun exists(slot: Int) = file(slot).exists()

    fun slots(): List<SlotInfo?> = (1..SLOTS).map { slot ->
        if (!file(slot).exists()) null
        else {
            val lines = runCatching { meta(slot).readLines() }.getOrDefault(emptyList())
            SlotInfo(slot, lines.getOrNull(0) ?: "Saved career", lines.getOrNull(1) ?: "", file(slot).lastModified())
        }
    }

    var lastSlot: Int
        get() = runCatching { lastFile.readText().trim().toInt() }.getOrDefault(1).coerceIn(1, SLOTS)
        set(v) { runCatching { lastFile.writeText("$v") } }

    fun firstFreeSlot(): Int? = (1..SLOTS).firstOrNull { !file(it).exists() }

    fun load(slot: Int): Career? = runCatching { SaveCodec.decode(file(slot).readText()) }.getOrNull()

    fun save(slot: Int, c: Career) {
        val f = file(slot)
        val tmp = File(dir, "career_slot$slot.json.tmp")
        tmp.writeText(SaveCodec.encode(c))
        if (!tmp.renameTo(f)) {
            f.delete()
            tmp.renameTo(f)
        }
        writeMeta(slot, c)
    }

    private fun writeMeta(slot: Int, c: Career) {
        val us = c.userSeason
        val title = "${c.userTeam.school} · ${c.role.longLabel}"
        val detail = "${c.season} · ${us.record}" + when {
            c.liveGame != null -> " · game in progress"
            c.offseasonStep.name != "NONE" -> " · ${c.offseasonStep.label}"
            else -> " · week ${c.week}"
        }
        runCatching { meta(slot).writeText("$title\n$detail\n") }
    }

    /** The slot's save as text, for "Back up to a file". Null if the slot is empty. */
    fun exportText(slot: Int): String? = runCatching { file(slot).readText() }.getOrNull()

    /**
     * Load a backup file into [slot]. The text must decode as a career (old versions are migrated),
     * otherwise nothing is written and null comes back.
     */
    fun importText(slot: Int, text: String): Career? {
        val c = runCatching { SaveCodec.decode(text) }.getOrNull() ?: return null
        save(slot, c)
        return c
    }

    fun delete(slot: Int) {
        file(slot).delete()
        meta(slot).delete()
    }

    companion object { const val SLOTS = 5 }
}

/**
 * Standalone games (exhibitions and scenarios) live in their own file, exhibition.json, apart from the career
 * slots: a game in progress and the scenario record. A broken file just starts fresh.
 */
class ExhibitionStore(context: Context) {
    private val file = File(context.filesDir, "exhibition.json")

    fun load(): com.pocketcoach.engine.exhibition.ExhibitionSave =
        runCatching { com.pocketcoach.engine.exhibition.Exhibition.decode(file.readText()) }
            .getOrDefault(com.pocketcoach.engine.exhibition.ExhibitionSave())

    fun save(s: com.pocketcoach.engine.exhibition.ExhibitionSave) {
        val tmp = File(file.parentFile, "exhibition.json.tmp")
        runCatching {
            tmp.writeText(com.pocketcoach.engine.exhibition.Exhibition.encode(s))
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        }
    }
}
