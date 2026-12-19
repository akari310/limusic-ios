package com.simohypers.limusic.data.listentogether

import com.simohypers.limusic.domain.data.entities.ListenEntity
import com.simohypers.limusic.domain.data.entities.ListenRow
import com.simohypers.limusic.domain.data.entities.SongEntity
import com.simohypers.limusic.domain.extension.epochMillisToLocalDateTime
import com.simohypers.limusic.domain.utils.MusicVideoType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

// The JSON linked devices share (sync_plays, sync_searches, sync_theme). Desktop builds the same
// shapes; the field names here are the contract.

internal fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

internal fun JsonObject.long(key: String): Long = (this[key] as? JsonPrimitive)?.longOrNull ?: 0L

internal fun JsonObject.bool(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull ?: false

private fun JsonObject.float(key: String): Float? = (this[key] as? JsonPrimitive)?.floatOrNull

private fun JsonObject.array(key: String): List<JsonElement> = (this[key] as? JsonArray).orEmpty()

// ---- Plays ----------------------------------------------------------------------------------

internal fun ListenRow.toWire(): JsonObject =
    buildJsonObject {
        put("played_at", playedAt)
        put("secs", secs)
        put(
            "song",
            buildJsonObject {
                put("id", videoId)
                put("title", title.orEmpty())
                put(
                    "artists",
                    buildJsonArray {
                        artistName.orEmpty().forEachIndexed { i, name ->
                            add(
                                buildJsonObject {
                                    put("name", name)
                                    artistId?.getOrNull(i)?.takeIf { it.isNotBlank() }?.let { put("id", it) }
                                },
                            )
                        }
                    },
                )
                albumName?.takeIf { it.isNotBlank() }?.let { name ->
                    put(
                        "album",
                        buildJsonObject {
                            put("name", name)
                            albumId?.takeIf { it.isNotBlank() }?.let { put("id", it) }
                        },
                    )
                }
                put("duration_s", durationSeconds ?: 0)
                thumbnails?.let { put("thumbnail", it) }
                put("video", MusicVideoType.isVideoSong(videoType))
            },
        )
    }

/** A play from another device and the song row to keep for it; null without a YouTube id. */
internal fun JsonElement.toPlay(): Pair<ListenEntity, SongEntity>? {
    val o = this as? JsonObject ?: return null
    val song = o["song"] as? JsonObject ?: return null
    // A desktop file plays only there; its id is a path.
    val id = song.str("id")?.takeIf { it.isNotBlank() && !it.startsWith("LOCAL:") } ?: return null
    val playedAt = o.long("played_at").takeIf { it > 0 } ?: return null
    val artists = song.array("artists").mapNotNull { it as? JsonObject }
    val album = song["album"] as? JsonObject
    val secs = song.long("duration_s").toInt()
    return ListenEntity(videoId = id, playedAt = playedAt, secs = o.long("secs")) to
        SongEntity(
            videoId = id,
            albumId = album?.str("id"),
            albumName = album?.str("name"),
            artistId = artists.map { it.str("id").orEmpty() },
            artistName = artists.map { it.str("name").orEmpty() },
            duration = "${secs / 60}:${(secs % 60).toString().padStart(2, '0')}",
            durationSeconds = secs,
            isAvailable = true,
            isExplicit = false,
            likeStatus = "",
            thumbnails = song.str("thumbnail"),
            title = song.str("title").orEmpty(),
            videoType = if (song.bool("video")) "MUSIC_VIDEO_TYPE_OMV" else "MUSIC_VIDEO_TYPE_ATV",
            category = null,
            resultType = null,
            // A song first met through another device's play is "last played" then, not now.
            inLibrary = epochMillisToLocalDateTime(playedAt * 1000),
        )
}

// ---- Searches -------------------------------------------------------------------------------

/** One search (or the removal of one) and when, in ms. */
@Serializable
internal data class SearchMark(
    val q: String,
    @SerialName("at_ms") val at: Long,
)

/** Recent searches as linked devices merge them. Also the shape stored for removals and clears. */
@Serializable
internal data class SearchState(
    val items: List<SearchMark> = emptyList(),
    val removed: List<SearchMark> = emptyList(),
    @SerialName("cleared_at_ms") val clearedAt: Long = 0,
)

internal const val MAX_SEARCHES = 50

/** Desktop's `noteSearch` key: the same words typed with other case or spacing are one search. */
internal fun searchKey(q: String): String = q.trim().replace(Regex("\\s+"), " ").lowercase()

/**
 * Both lists as one: per search the latest time wins, and a search goes when a clear or a removal
 * came after it. Removals stay so a device that still has the search learns it went.
 */
internal fun SearchState.merge(other: SearchState): SearchState {
    val clearedAt = maxOf(clearedAt, other.clearedAt)
    val removed =
        (removed + other.removed)
            .groupBy { searchKey(it.q) }
            .map { (_, marks) -> marks.maxBy { it.at } }
            .filter { it.at > clearedAt }
            .sortedByDescending { it.at }
            .take(MAX_SEARCHES)
    val gone = removed.associate { searchKey(it.q) to it.at }
    val items =
        (items + other.items)
            .groupBy { searchKey(it.q) }
            .map { (key, marks) -> key to marks.maxBy { it.at } }
            .filter { (key, mark) -> mark.at > clearedAt && mark.at > (gone[key] ?: Long.MIN_VALUE) }
            .map { it.second }
            .sortedByDescending { it.at }
            .take(MAX_SEARCHES)
    return SearchState(items, removed, clearedAt)
}

// ---- Theme ----------------------------------------------------------------------------------

/** The phone's preset names and desktop's theme ids. */
private val PRESETS =
    mapOf(
        "DEFAULT" to "default",
        "CATPPUCCIN" to "catppuccin",
        "TOKYO_NIGHT" to "tokyonight",
        "CAFFEINE" to "caffeine",
        "NEON" to "neon",
        "BREEZE" to "breeze",
        "AMOLED" to "amoled",
        "MATERIAL_YOU" to "material",
    )

/** The phone's font names and the labels both apps show. */
private val FONTS =
    mapOf(
        "OXANIUM" to "Oxanium",
        "IBM_PLEX_SANS" to "IBM Plex Sans",
        "MONTSERRAT" to "Montserrat",
        "OUTFIT" to "Outfit",
        "DM_SANS" to "DM Sans",
        "GOOGLE_SANS" to "Google Sans",
        "SYSTEM" to "System",
    )

private val HEX = Regex("[0-9A-Fa-f]{6}")

/**
 * The look as linked devices share it, from the Appearance JSON the phone stores. A null field is
 * "the theme's own". The wallpaper accent and font files are this phone's alone, so they go as null.
 */
internal fun JsonObject.toThemeWire(at: Long): JsonObject =
    buildJsonObject {
        put("kind", "sync_theme")
        put("at_ms", at)
        put("theme", PRESETS[str("theme")] ?: "default")
        put("accent", str("accent")?.takeIf { HEX.matches(it) }?.let { "#" + it.lowercase() })
        put("hue", float("hue"))
        put("radius_px", float("radius"))
        put("font_body", FONTS[str("fontBody")])
        put("font_heading", FONTS[str("fontHeading")])
    }

/**
 * [current] (the stored Appearance JSON) with another device's look laid over it. An unknown theme
 * or font keeps what is here; font files stay.
 */
internal fun JsonObject.withTheme(current: JsonObject): JsonObject {
    val wire = this
    val preset = PRESETS.entries.firstOrNull { it.value == wire.str("theme") }?.key
    fun font(key: String, field: String): JsonElement {
        val label = wire.str(key) ?: return JsonNull
        return FONTS.entries.firstOrNull { it.value == label }?.let { JsonPrimitive(it.key) } ?: (current[field] ?: JsonNull)
    }
    return JsonObject(
        current +
            mapOf(
                "theme" to (preset?.let(::JsonPrimitive) ?: current["theme"] ?: JsonPrimitive("DEFAULT")),
                "accent" to (wire.str("accent")?.removePrefix("#")?.takeIf { HEX.matches(it) }?.uppercase()?.let(::JsonPrimitive) ?: JsonNull),
                "hue" to (wire.float("hue")?.let(::JsonPrimitive) ?: JsonNull),
                "radius" to (wire.float("radius_px")?.let(::JsonPrimitive) ?: JsonNull),
                "fontBody" to font("font_body", "fontBody"),
                "fontHeading" to font("font_heading", "fontHeading"),
            ),
    )
}

internal fun JsonElement?.asObject(): JsonObject = (this as? JsonObject) ?: JsonObject(emptyMap())

internal fun parseObject(raw: String?): JsonObject =
    raw?.takeIf { it.isNotBlank() }?.let { runCatching { kotlinx.serialization.json.Json.parseToJsonElement(it).jsonObject }.getOrNull() }.asObject()
