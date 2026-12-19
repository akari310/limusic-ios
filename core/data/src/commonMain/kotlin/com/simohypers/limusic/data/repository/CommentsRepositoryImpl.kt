package com.simohypers.limusic.data.repository

import com.simohypers.limusic.data.comments.Verdict
import com.simohypers.limusic.data.comments.answerVerdict
import com.simohypers.limusic.data.comments.isPlainCommentPath
import com.simohypers.limusic.data.comments.parseCommentReplies
import com.simohypers.limusic.data.comments.parseCommentsPage
import com.simohypers.limusic.data.comments.parseCommentsToken
import com.simohypers.limusic.data.comments.parseWrittenComment
import com.simohypers.limusic.domain.data.model.comments.Comment
import com.simohypers.limusic.domain.data.model.comments.CommentAction
import com.simohypers.limusic.domain.data.model.comments.CommentReplies
import com.simohypers.limusic.domain.data.model.comments.CommentThread
import com.simohypers.limusic.domain.data.model.comments.CommentsException
import com.simohypers.limusic.domain.data.model.comments.CommentsException.Kind
import com.simohypers.limusic.domain.data.model.comments.CommentsPage
import com.simohypers.limusic.domain.data.model.comments.CommentsRead
import com.simohypers.limusic.domain.data.model.comments.CommentsState
import com.simohypers.limusic.domain.data.model.comments.Composer
import com.simohypers.limusic.domain.data.model.comments.WriteCommand
import com.simohypers.limusic.domain.repository.CommentsRepository
import com.simohypers.limusic.kotlinytmusicscraper.CommentsRequestException
import com.simohypers.limusic.kotlinytmusicscraper.YouTube
import com.simohypers.limusic.kotlinytmusicscraper.utils.parseCookieString
import com.simohypers.limusic.kotlinytmusicscraper.utils.sha1
import com.simohypers.limusic.logger.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject

private const val TAG = "Comments"

/**
 * Desktop Limusic's comments commands (src-tauri commands.rs, innertube endpoints.rs) over the
 * scraper. A page remembers who it was read as ([CommentsRead]); everything after it goes back the
 * same way, and an account's tokens only while that account and channel are the ones signed in. Logs
 * name the request and the status, never a token, a command or the text.
 */
internal class CommentsRepositoryImpl(
    private val youTube: YouTube,
) : CommentsRepository {
    /** Who is signed in: a hash of SAPISID and the channel, which cookie rotation leaves alone. Null signed out. */
    override fun identity(): String? {
        val jar = youTube.cookie?.takeIf { it.isNotBlank() }?.let(::parseCookieString) ?: return null
        val sapisid = jar["SAPISID"] ?: jar["__Secure-3PAPISID"] ?: return null
        return sha1("limusic-comments-identity\u0000$sapisid\u0000${youTube.pageId}\u0000${youTube.authUser}")
    }

    override suspend fun comments(videoId: String): CommentsPage =
        guard("read") {
            val who = identity()
            if (who != null) {
                try {
                    val page = firstPage(videoId, asAccount = true)
                    // The account changed during the read: the page belongs to nobody signed in now.
                    if (identity() != who) throw CommentsException(Kind.ACCOUNT_CHANGED)
                    return@guard page.copy(read = CommentsRead(who))
                } catch (e: CommentsRequestException) {
                    if (e.status != 401 && e.status != 403) throw e
                    Logger.d(TAG, "signed-in read refused (${e.status}), redoing it anonymously")
                }
            }
            firstPage(videoId, asAccount = false)
        }

    /** The comments tab's token, then its page, both sent the same way. No token: comments are off. */
    private suspend fun firstPage(
        videoId: String,
        asAccount: Boolean,
    ): CommentsPage {
        val token =
            parseCommentsToken(youTube.commentsNext(videoId, null, asAccount))
                ?: return CommentsPage(null, emptyList(), null, CommentsState.DISABLED)
        return parseCommentsPage(youTube.commentsNext(null, token, asAccount), first = true)
    }

    override suspend fun more(
        token: String,
        read: CommentsRead,
    ): CommentsPage =
        guard("more") {
            // A sort switch answers with a header and a body, a further page with the body alone.
            parseCommentsPage(youTube.commentsNext(null, token, asAccount(read)), first = false).copy(read = read)
        }

    override suspend fun replies(
        token: String,
        read: CommentsRead,
    ): CommentReplies = guard("replies") { parseCommentReplies(youTube.commentsNext(null, token, asAccount(read))) }

    override suspend fun act(
        comment: Comment,
        action: CommentAction,
        read: CommentsRead,
    ) = guard(action.name.lowercase(), oneComment = true) {
        signedIn(read)
        if (action !in comment.actions) throw CommentsException(Kind.FAILED)
        accept(youTube.commentAction(comment.votes[action] ?: throw CommentsException(Kind.FAILED)), missingOk = false)
        Unit
    }

    override suspend fun post(
        composer: Composer,
        text: String,
        read: CommentsRead,
    ): CommentThread? =
        guard("create", write = true) {
            signedIn(read)
            parseWrittenComment(send(composer.command, clean(text)))
        }

    override suspend fun reply(
        comment: Comment,
        text: String,
        read: CommentsRead,
    ): Comment? =
        guard("reply", oneComment = true, write = true) {
            signedIn(read)
            parseWrittenComment(send(comment.reply ?: throw CommentsException(Kind.FAILED), clean(text)))?.comment
        }

    override suspend fun edit(
        comment: Comment,
        text: String,
        read: CommentsRead,
    ) = guard("edit", oneComment = true) {
        signedIn(read)
        send(comment.edit ?: throw CommentsException(Kind.FAILED), clean(text))
        Unit
    }

    override suspend fun delete(
        comment: Comment,
        read: CommentsRead,
    ) = guard("delete", oneComment = true) {
        signedIn(read)
        try {
            send(comment.delete ?: throw CommentsException(Kind.FAILED), null)
        } catch (e: CommentsRequestException) {
            // Already gone is deleted.
            if (e.status != 404) throw e
        }
        Unit
    }

    /** How a read's token goes back: anonymously, or as the account that read it while it is the one signed in. */
    private fun asAccount(read: CommentsRead): Boolean {
        read.identity ?: return false
        signedIn(read)
        return true
    }

    /** Votes and writes go only as the account the comments were read as, and only while it is signed in. */
    private fun signedIn(read: CommentsRead) {
        if (read.identity == null || identity() != read.identity) throw CommentsException(Kind.ACCOUNT_CHANGED)
    }

    /** Replays [command] with [text] in its text field. A path that is not a plain comment path is never sent. */
    private suspend fun send(
        command: WriteCommand,
        text: String?,
    ): JsonObject =
        when (command) {
            is WriteCommand.Action -> accept(youTube.commentAction(command.token), missingOk = true)
            is WriteCommand.Endpoint -> {
                if (!isPlainCommentPath(command.path)) throw CommentsException(Kind.FAILED)
                val fields = mapOf(command.paramsField to command.params) + listOfNotNull(text?.let { command.textField to it })
                accept(youTube.commentWrite(command.path, fields), missingOk = true)
            }
        }

    /** The answer, unless it says no. [missingOk]: an answer with no status (a write's) is taken. */
    private fun accept(
        answer: JsonObject,
        missingOk: Boolean,
    ): JsonObject =
        when (answerVerdict(answer)) {
            Verdict.SUCCEEDED -> answer
            Verdict.MISSING if missingOk -> answer
            else -> throw CommentsException(Kind.REJECTED)
        }

    private fun clean(text: String) = text.trim().ifEmpty { throw CommentsException(Kind.FAILED) }

    /**
     * Every failure as a [CommentsException]. [oneComment]: a 404 means that comment is gone. [write]:
     * a post or reply that failed after it left may have gone through.
     */
    private suspend fun <T> guard(
        kind: String,
        oneComment: Boolean = false,
        write: Boolean = false,
        block: suspend () -> T,
    ): T =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: CommentsException) {
            Logger.d(TAG, "$kind: ${e.kind}")
            throw e
        } catch (e: Exception) {
            val status = (e as? CommentsRequestException)?.status
            Logger.w(TAG, "$kind failed: ${e.message ?: e::class.simpleName}")
            throw CommentsException(
                when {
                    oneComment && status == 404 -> Kind.GONE
                    write && status == null && (e as? CommentsRequestException)?.sent != false -> Kind.UNCERTAIN
                    else -> Kind.FAILED
                },
            )
        }
}
