package com.simohypers.limusic.domain.data.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

@OptIn(ExperimentalTime::class)
@Entity(tableName = "search_history")
data class SearchHistory(
    @PrimaryKey(autoGenerate = false)
    val query: String,
    /** When it was last searched, in ms: linked devices merge their lists by it. */
    @ColumnInfo(defaultValue = "0")
    val at: Long = Clock.System.now().toEpochMilliseconds(),
)
