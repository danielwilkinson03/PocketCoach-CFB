package com.pocketcoach.engine.save

import com.pocketcoach.engine.season.DraftClass
import com.pocketcoach.engine.season.Legacy
import com.pocketcoach.engine.season.ProPlayer
import com.pocketcoach.engine.season.RecordMark
import com.pocketcoach.engine.season.SeasonHonors
import com.pocketcoach.engine.season.SeriesState
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonPrimitive

/**
 * Career history that only grows (season awards, players followed for career totals, record books, pro careers,
 * old drafts, rivalry meetings) is saved as its usual JSON, gzipped and base64-encoded into one string. Nothing is
 * dropped: loading unpacks exactly what was saved. Honors and box-score lines repeat the same names and stat words
 * over and over, so this is about a fifth of the plain size.
 *
 * Saves from before version 49 have the plain JSON array here; it still loads.
 *
 * The app saves after every tap, but these lists change only a few times a season, so the last packed text of each
 * list is kept in memory (never saved) and reused while the list's JSON is exactly the same. One entry per list,
 * so memory stays small however long the career runs.
 */
open class GzipHistory<E>(element: KSerializer<E>, name: String) : KSerializer<MutableList<E>> {
    private val inner = ListSerializer(element)
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor(name, PrimitiveKind.STRING)

    @Volatile private var last: Pair<String, String>? = null

    override fun serialize(encoder: Encoder, value: MutableList<E>) {
        val json = (encoder as? JsonEncoder)?.json
        if (json == null) { inner.serialize(encoder, value); return }
        val text = json.encodeToString(inner, value)
        encoder.encodeString(PREFIX + packCached(text))
    }

    private fun packCached(text: String): String {
        last?.let { (t, p) -> if (t == text) return p }
        val bytes = java.io.ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(bytes).use { it.write(text.toByteArray(Charsets.UTF_8)) }
        val packed = java.util.Base64.getEncoder().encodeToString(bytes.toByteArray())
        last = text to packed
        return packed
    }

    override fun deserialize(decoder: Decoder): MutableList<E> {
        val jd = decoder as? JsonDecoder ?: return inner.deserialize(decoder).toMutableList()
        val el = jd.decodeJsonElement()
        if (el is JsonPrimitive && el.isString) {
            val s = el.content
            require(s.startsWith(PREFIX)) { "Unknown packed history format" }
            val raw = java.util.zip.GZIPInputStream(java.io.ByteArrayInputStream(java.util.Base64.getDecoder().decode(s.substring(PREFIX.length))))
                .use { it.readBytes().toString(Charsets.UTF_8) }
            return jd.json.decodeFromString(inner, raw).toMutableList()
        }
        // A save from before version 49: the plain JSON list.
        return jd.json.decodeFromJsonElement(inner, el).toMutableList()
    }

    /** For tests: forget the packed texts kept in memory. */
    internal fun clearCache() { last = null }

    companion object {
        /** Marks a gzipped history string ("z1:" = gzip + base64 of the list's JSON). */
        const val PREFIX = "z1:"
    }
}

object PackedSeasonHonors : GzipHistory<SeasonHonors>(SeasonHonors.serializer(), "PackedSeasonHonors")
object PackedLegacies : GzipHistory<Legacy>(Legacy.serializer(), "PackedLegacies")
object PackedRecords : GzipHistory<RecordMark>(RecordMark.serializer(), "PackedRecords")
object PackedProPlayers : GzipHistory<ProPlayer>(ProPlayer.serializer(), "PackedProPlayers")
object PackedDrafts : GzipHistory<DraftClass>(DraftClass.serializer(), "PackedDrafts")
object PackedSeries : GzipHistory<SeriesState>(SeriesState.serializer(), "PackedSeries")
