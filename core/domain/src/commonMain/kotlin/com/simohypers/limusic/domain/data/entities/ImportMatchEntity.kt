package com.simohypers.limusic.domain.data.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * What one Spotify track turned out to be on YouTube Music, so a second import, a retry and
 * "Update from Spotify" only search for what is new. Keyed by Spotify's track id, or for a track
 * with none (a local file, a CSV row) by its normalized title and first artist.
 */
@Entity(tableName = "import_matches")
data class ImportMatchEntity(
    @PrimaryKey(autoGenerate = false)
    val key: String,
    val videoId: String? = null,
    /** The song taken, as the import stores it; null for a track YouTube Music doesn't have. */
    val songJson: String? = null,
    /** `matched`, `check` or `missing`. */
    val tier: String,
    /** The other candidates, kept for rows the user may still want to change. */
    val candidatesJson: String? = null,
    /** The user's own pick: kept for good, and never cleared with the caches. */
    val manual: Boolean = false,
    /** Unix seconds. */
    val updatedAt: Long,
)
