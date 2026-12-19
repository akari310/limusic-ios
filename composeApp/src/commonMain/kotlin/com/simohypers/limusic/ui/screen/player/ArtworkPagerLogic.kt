package com.simohypers.limusic.ui.screen.player

import com.simohypers.limusic.domain.data.model.browse.album.Track

/**
 * Pure helpers for the Spotify-style artwork pager on [NowPlayingScreen].
 *
 * Extracted to keep the sync/dispatch logic unit-testable without Compose runtime.
 */

/**
 * Maps the currently playing track back to its position in the queue (`listTracks`).
 *
 * - [playerOrderIndex] is `MediaPlayerHandler#currentOrderIndex()`, i.e. the PLAYER's own
 *   position, and it is preferred because it is the only answer that survives a queue holding
 *   the same `videoId` twice. Nothing dedupes the queue — an endless/radio tail, or "Add to
 *   queue" on a track already in it, is enough — and searching by id then returns the LAST copy
 *   while the player sits on an earlier one. Everything downstream inherits that: the
 *   Immersive queue cuts its "up next" list at `index + 1` and swallows every track in between, a
 *   swipe on the artwork pager sends Next from the wrong slot, and a row's ⋯ opens on a
 *   different song than the one touched.
 * - It is cross-checked against [nowPlayingVideoId] rather than trusted outright: while the
 *   queue is being rebuilt, `listTracks` and the player timeline are briefly out of step, and an
 *   index that points at some other track is worse than the id search. Failing that check falls
 *   back to the search below, so this is never worse than what it replaced.
 * - The search uses `videoId` (already prefix-stripped by
 *   `MediaServiceHandlerImpl#getDataOfNowPlayingState`). Do **not** pass
 *   `nowPlayingState.mediaItem.mediaId` — for video items it carries the
 *   `MERGING_DATA_TYPE.VIDEO` ("Video") prefix and the lookup will silently fail.
 * - Uses `indexOfLast`, mirroring what `MediaServiceHandlerImpl#currentOrderIndex` itself does
 *   in the one case it has no better answer either (shuffle on, where the timeline index belongs
 *   to a different order than `listTracks`).
 * - [previousOrderIndex], the answer this gave last time, comes before the search when it still
 *   holds the playing track. A jump moves the player's index at once but names the new track only
 *   once it loads; in between the index points past the track still named, and the search would
 *   hand the outgoing song's LAST copy, sending the pager to a far page and back.
 * - The row at [playerOrderIndex] counts when it [holds] the playing track as its other version:
 *   the Song/Video switch swaps the row first and names the new version only once it loads, and
 *   the search in between found neither and sent the pager to page 0 and back.
 * - Coerces to `0` when the track isn't found, so the pager stays on the first slot
 *   instead of throwing during a transient queue/now-playing mismatch.
 */
/**
 * A cover pager's page key. The row's title, not its id: the Song/Video switch swaps the id under
 * the same title, and a new key threw the page away mid-switch (cover back to its placeholder,
 * video view rebuilt). Another track landing on the index still gets a new page.
 */
internal fun artworkPageKey(
    prefix: String,
    queue: List<Track>,
    index: Int,
): String = "${prefix}_${queue.getOrNull(index)?.title.orEmpty()}_$index"

/** [videoId] is this row's track, or the other version the row was just switched from. */
internal fun Track.holds(videoId: String?): Boolean = videoId != null && (this.videoId == videoId || counterpart?.videoId == videoId)

internal fun deriveOrderIndex(
    queue: List<Track>,
    nowPlayingVideoId: String?,
    playerOrderIndex: Int,
    previousOrderIndex: Int = -1,
): Int {
    if (queue.isEmpty()) return 0
    if (playerOrderIndex in queue.indices &&
        (nowPlayingVideoId.isNullOrEmpty() || queue[playerOrderIndex].holds(nowPlayingVideoId))
    ) {
        return playerOrderIndex
    }
    if (nowPlayingVideoId.isNullOrEmpty()) return 0
    if (previousOrderIndex in queue.indices && queue[previousOrderIndex].videoId == nowPlayingVideoId) {
        return previousOrderIndex
    }
    return queue
        .indexOfLast { it.videoId == nowPlayingVideoId }
        .coerceAtLeast(0)
}

/**
 * What the player should do when the pager settles on a new page.
 *
 * - [Next] / [Previous] keep the existing crossfade flow on Android intact
 *   (CrossfadeExoPlayerAdapter relies on `player.next()` / `player.previous()`).
 * - [Skip] jumps to a non-adjacent index via `playMediaItemInMediaSource`, which
 *   internally handles unshuffling.
 */
internal sealed interface ArtworkSeekAction {
    data object Next : ArtworkSeekAction

    data object Previous : ArtworkSeekAction

    data class Skip(val index: Int) : ArtworkSeekAction

    /** Same page — caller should ignore (the LaunchedEffect filter normally prevents this). */
    data object NoOp : ArtworkSeekAction
}

internal fun computeSeekAction(
    newPage: Int,
    currentOrderIndex: Int,
): ArtworkSeekAction =
    when (newPage - currentOrderIndex) {
        0 -> ArtworkSeekAction.NoOp
        1 -> ArtworkSeekAction.Next
        -1 -> ArtworkSeekAction.Previous
        else -> ArtworkSeekAction.Skip(newPage)
    }
