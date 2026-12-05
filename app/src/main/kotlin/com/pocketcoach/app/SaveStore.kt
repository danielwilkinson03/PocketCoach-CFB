package com.pocketcoach.app

import android.content.Context
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import java.io.File

/** One autosave slot in the app's private storage. Writes go to a temp file first so a crash can't corrupt the save. */
class SaveStore(context: Context) {
    private val file = File(context.filesDir, "career.json")
    private val tmp = File(context.filesDir, "career.json.tmp")

    fun exists() = file.exists()

    fun load(): Career? = runCatching { SaveCodec.decode(file.readText()) }.getOrNull()

    fun save(c: Career) {
        tmp.writeText(SaveCodec.encode(c))
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }

    fun delete() {
        file.delete()
    }
}
