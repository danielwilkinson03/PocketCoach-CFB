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

    /**
     * Saves waiting to be written, newest per slot: (save text, slot-list summary). The text is encoded on the
     * main thread (the career is only ever changed there), then written by one background thread; a later save
     * for the same slot replaces one that hasn't been written yet. [flush] writes whatever is waiting right away.
     */
    private val pending = java.util.concurrent.ConcurrentHashMap<Int, Pair<String, String>>()
    private val lock = Any()
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "save-writer").apply { isDaemon = true } }

    init {
        val legacy = File(dir, "career.json")
        if (legacy.exists() && !file(1).exists()) {
            legacy.renameTo(file(1))
            load(1)?.let { writeMeta(1, it) }
        }
    }

    fun exists(slot: Int) = pending.containsKey(slot) || file(slot).exists()

    fun slots(): List<SlotInfo?> = (1..SLOTS).map { slot ->
        val waiting = pending[slot]
        if (waiting == null && !file(slot).exists()) null
        else {
            val lines = waiting?.second?.lines() ?: runCatching { meta(slot).readLines() }.getOrDefault(emptyList())
            SlotInfo(slot, lines.getOrNull(0) ?: "Saved career", lines.getOrNull(1) ?: "", if (waiting != null) System.currentTimeMillis() else file(slot).lastModified())
        }
    }

    var lastSlot: Int
        get() = runCatching { lastFile.readText().trim().toInt() }.getOrDefault(1).coerceIn(1, SLOTS)
        set(v) { runCatching { lastFile.writeText("$v") } }

    fun firstFreeSlot(): Int? = (1..SLOTS).firstOrNull { !exists(it) }

    fun load(slot: Int): Career? {
        flush()
        return runCatching { SaveCodec.decode(file(slot).readText()) }.getOrNull()
    }

    /**
     * Why a slot's save won't open, in plain words: made by a newer version of the app, or damaged.
     * Null if the file isn't there.
     */
    fun loadProblem(slot: Int): String? {
        flush()
        val text = runCatching { file(slot).readText() }.getOrNull() ?: return null
        return problemWith(text, fromSlot = true)
    }

    /** Queue the career to be written (see [pending]). Encoding happens here, on the caller's thread. */
    fun save(slot: Int, c: Career) {
        val text = runCatching { SaveCodec.encode(c) }.getOrNull() ?: return
        pending[slot] = text to metaText(c)
        writer.execute { writeWaiting(slot) }
    }

    /** Write every waiting save now, on this thread (when the app goes to the background). */
    fun flush() {
        for (slot in pending.keys.toList()) writeWaiting(slot)
    }

    private fun writeWaiting(slot: Int) {
        synchronized(lock) {
            val job = pending.remove(slot)
            if (job != null) writeNow(slot, job.first, job.second)
        }
    }

    /** Temp file first, then rename over the old save, so a crash or a full phone never leaves half a save. */
    private fun writeNow(slot: Int, text: String, metaLines: String) {
        val f = file(slot)
        val tmp = File(dir, "career_slot$slot.json.tmp")
        val written = runCatching { tmp.writeText(text) }.isSuccess
        if (!written) {
            // Out of space or similar: keep the previous save as it was.
            runCatching { tmp.delete() }
            return
        }
        if (!tmp.renameTo(f)) {
            f.delete()
            tmp.renameTo(f)
        }
        runCatching { meta(slot).writeText(metaLines) }
    }

    private fun writeMeta(slot: Int, c: Career) {
        runCatching { meta(slot).writeText(metaText(c)) }
    }

    private fun metaText(c: Career): String {
        val us = c.userSeason
        val title = "${c.userTeam.school} · ${c.role.longLabel}"
        val detail = "${c.season} · ${us.record}" + when {
            c.liveGame != null -> " · game in progress"
            c.offseasonStep.name != "NONE" -> " · ${c.offseasonStep.label}"
            else -> " · week ${c.week}"
        }
        return "$title\n$detail\n"
    }

    /** The slot's save as text, for "Back up to a file". Null if the slot is empty. */
    fun exportText(slot: Int): String? {
        flush()
        return runCatching { file(slot).readText() }.getOrNull()
    }

    /**
     * Load a backup file into [slot]. The text must decode as a career (old versions are migrated),
     * otherwise nothing is written and the reason comes back (see [problemWith]). Null means it worked.
     */
    fun importText(slot: Int, text: String): String? {
        val c = runCatching { SaveCodec.decode(text) }.getOrNull() ?: return problemWith(text)
        save(slot, c)
        flush()
        return null
    }

    fun delete(slot: Int) {
        synchronized(lock) {
            pending.remove(slot)
            file(slot).delete()
            meta(slot).delete()
        }
    }

    /** Why [text] doesn't load as a save: made by a newer app, damaged, or not a save at all. */
    fun problemWith(text: String, fromSlot: Boolean = false): String {
        val obj = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(text) as? kotlinx.serialization.json.JsonObject }.getOrNull()
        val version = obj?.get("saveVersion")?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() }
        return when {
            version != null && version > Career.CURRENT_SAVE_VERSION ->
                "This save was made by a newer version of PocketCoach. Update the app to open it."
            fromSlot || (obj != null && version != null) -> "This save is damaged and can't be opened."
            else -> "That file isn't a PocketCoach save."
        }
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

/** A retired coach in the Retired list. */
data class RetiredInfo(val id: String, val title: String, val detail: String, val retiredAt: Long)

/**
 * Retired careers live outside the five save slots, in the "retired" folder: the whole final save ("<id>.json", kept
 * so nothing is ever lost and for backups), its yearbook ("<id>.yearbook.json", small and quick to open) and a
 * ".meta" summary for the list. Writes go through a temp file in the app folder (excluded from cloud backup).
 */
class RetiredStore(context: Context) {
    private val root = context.filesDir
    private val dir = File(root, "retired")
    private fun safe(id: String) = id.filter { it.isLetterOrDigit() || it == '-' }.ifEmpty { "coach" }
    private fun career(id: String) = File(dir, "${safe(id)}.json")
    private fun book(id: String) = File(dir, "${safe(id)}.yearbook.json")
    private fun meta(id: String) = File(dir, "${safe(id)}.meta")

    fun list(): List<RetiredInfo> = (dir.listFiles { f -> f.name.endsWith(".meta") } ?: emptyArray()).mapNotNull { f ->
        val lines = runCatching { f.readLines() }.getOrNull() ?: return@mapNotNull null
        RetiredInfo(f.name.removeSuffix(".meta"), lines.getOrNull(0) ?: "Retired coach", lines.getOrNull(1) ?: "",
            lines.getOrNull(2)?.toLongOrNull() ?: f.lastModified())
    }.sortedByDescending { it.retiredAt }

    private fun write(f: File, text: String): Boolean {
        val tmp = File(root, "retired_write.tmp")
        if (!runCatching { tmp.writeText(text) }.isSuccess) { tmp.delete(); return false }
        if (!tmp.renameTo(f)) { f.delete(); if (!tmp.renameTo(f)) return false }
        return true
    }

    /** Store a retired career (its [Career.retired] must be set). Returns the id, or null if it couldn't be written. */
    fun add(c: Career): String? {
        val yb = c.retired ?: return null
        dir.mkdirs()
        // Two coaches retiring from the same world in the same year keep separate entries.
        var id = safe(yb.id)
        var n = 2
        while (meta(id).exists() && runCatching { book(id).readText() }.getOrNull()?.let { com.pocketcoach.engine.season.Retirement.decode(it).retiredAt } != yb.retiredAt) id = safe(yb.id) + "-" + n++
        val ok = write(career(id), SaveCodec.encode(c)) &&
            write(book(id), com.pocketcoach.engine.season.Retirement.encode(yb)) &&
            write(meta(id), "${yb.title}\n${yb.summary}\n${yb.retiredAt}\n")
        if (!ok) { delete(id); return null }
        return id
    }

    fun yearbook(id: String): com.pocketcoach.engine.season.Yearbook? =
        runCatching { com.pocketcoach.engine.season.Retirement.decode(book(id).readText()) }.getOrNull()
            ?: runCatching { SaveCodec.decode(career(id).readText()).retired }.getOrNull()

    /** The full retired save as text, for "Back up to a file". */
    fun careerText(id: String): String? = runCatching { career(id).readText() }.getOrNull()

    fun delete(id: String) {
        career(id).delete(); book(id).delete(); meta(id).delete()
    }
}
