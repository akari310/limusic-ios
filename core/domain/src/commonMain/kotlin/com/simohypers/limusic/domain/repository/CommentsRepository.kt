package com.simohypers.limusic.domain.repository

import com.simohypers.limusic.domain.data.model.comments.Comment
import com.simohypers.limusic.domain.data.model.comments.CommentAction
import com.simohypers.limusic.domain.data.model.comments.CommentReplies
import com.simohypers.limusic.domain.data.model.comments.CommentThread
import com.simohypers.limusic.domain.data.model.comments.CommentsPage
import com.simohypers.limusic.domain.data.model.comments.CommentsRead
import com.simohypers.limusic.domain.data.model.comments.Composer

/**
 * YouTube comments, as desktop Limusic reads and writes them. Every call after the first page takes
 * the [CommentsRead] that page came with: a token goes back the way it was issued, and an account's
 * only while that account is signed in, else [com.simohypers.limusic.domain.data.model.comments.CommentsException]
 * with ACCOUNT_CHANGED. Every failure is that exception.
 */
interface CommentsRepository {
    /** Who is signed in now, as a [CommentsRead.identity] would name them; null signed out. */
    fun identity(): String?

    /** The first page: as the account when signed in, anonymously when that is refused. */
    suspend fun comments(videoId: String): CommentsPage

    /** The next page, or the comments in another order (a sort's token). */
    suspend fun more(
        token: String,
        read: CommentsRead,
    ): CommentsPage

    suspend fun replies(
        token: String,
        read: CommentsRead,
    ): CommentReplies

    /** Like, unlike, dislike or undislike, only if [comment] offers it. */
    suspend fun act(
        comment: Comment,
        action: CommentAction,
        read: CommentsRead,
    )

    /** Post a top-level comment. The comment when the answer carried it. Sent once, never retried. */
    suspend fun post(
        composer: Composer,
        text: String,
        read: CommentsRead,
    ): CommentThread?

    /** Reply to [comment]. The reply when the answer carried it. Sent once, never retried. */
    suspend fun reply(
        comment: Comment,
        text: String,
        read: CommentsRead,
    ): Comment?

    suspend fun edit(
        comment: Comment,
        text: String,
        read: CommentsRead,
    )

    /** A comment already gone counts as deleted. */
    suspend fun delete(
        comment: Comment,
        read: CommentsRead,
    )
}
