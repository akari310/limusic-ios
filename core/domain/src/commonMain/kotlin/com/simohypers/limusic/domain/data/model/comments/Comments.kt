package com.simohypers.limusic.domain.data.model.comments

// YouTube comments for one track, as desktop Limusic reads them (crates/innertube models/comments.rs,
// comment_write.rs): display strings as YouTube sends them, and the commands it issued for voting and
// writing, replayed as they came. Nothing is counted or worded here.

/** Which of the two orders a header entry switches to: by position (Top first), never by its localized title. */
enum class CommentSortKey { TOP, NEWEST }

data class CommentSort(
    val key: CommentSortKey,
    val selected: Boolean,
    /** Loads the comments in this order. */
    val token: String,
)

/**
 * Who a page was read as, and so how its tokens go back: [identity] is the signed-in account's
 * (a hash, never the cookie), null for an anonymous read.
 */
data class CommentsRead(
    val identity: String?,
)

/** A command YouTube issued for a write, replayed as it came. Its [toString] shows no token or params. */
sealed interface WriteCommand {
    /** A `performCommentActionEndpoint` token (a delete), sent like a vote. */
    class Action(
        val token: String,
    ) : WriteCommand {
        override fun toString() = "WriteCommand.Action(<redacted>)"
    }

    /** `path` (always a plain `comment/...`), the one params field the command carried, and the body field the text goes in. */
    class Endpoint(
        val path: String,
        val paramsField: String,
        val params: String,
        val textField: String,
    ) : WriteCommand {
        override fun toString() = "WriteCommand.Endpoint($path, <redacted>)"
    }
}

/** The comment box, only when the read carried a command to post with (signed in). */
data class Composer(
    val placeholder: String?,
    val command: WriteCommand,
)

data class CommentsHeader(
    /** The short count YouTube prints ("7.8K"), display only. */
    val countText: String?,
    val sorts: List<CommentSort>,
    val composer: Composer?,
)

data class CommentAuthor(
    val name: String,
    val channelId: String?,
    val avatar: String?,
    val verified: Boolean,
    val isCreator: Boolean,
    val isArtist: Boolean,
)

enum class Vote { NEUTRAL, LIKED, DISLIKED }

enum class CommentAction {
    LIKE,
    UNLIKE,
    DISLIKE,
    UNDISLIKE,
    ;

    /** The vote once YouTube accepts it. Like to dislike is one request. */
    val resultingVote: Vote
        get() =
            when (this) {
                LIKE -> Vote.LIKED
                DISLIKE -> Vote.DISLIKED
                UNLIKE, UNDISLIKE -> Vote.NEUTRAL
            }
}

/** The vote tokens a signed-in read carried. Its [toString] says only which are there. */
class VoteTokens(
    private val like: String? = null,
    private val unlike: String? = null,
    private val dislike: String? = null,
    private val undislike: String? = null,
) {
    operator fun get(action: CommentAction): String? =
        when (action) {
            CommentAction.LIKE -> like
            CommentAction.UNLIKE -> unlike
            CommentAction.DISLIKE -> dislike
            CommentAction.UNDISLIKE -> undislike
        }

    override fun toString() = "VoteTokens(" + CommentAction.entries.filter { get(it) != null }.joinToString() + ")"
}

data class Comment(
    val id: String,
    val text: String,
    val author: CommentAuthor,
    /** YouTube's own string ("6 years ago (edited)"), shown as is. */
    val published: String?,
    /** The count as it read for the vote the comment came with; null when YouTube sent none. */
    val likeCount: String?,
    /** The count if the viewer has not liked it, and if they have: a vote swaps one for the other, never adds one. */
    val likeCountNotLiked: String?,
    val likeCountLiked: String?,
    /** The viewer's vote; null when the read carried none (nothing is offered then). */
    val vote: Vote?,
    val votes: VoteTokens,
    /** The viewer's own comment. */
    val own: Boolean,
    /** What the edit box starts with, when the read had it plainly; [text] otherwise. */
    val editText: String?,
    val reply: WriteCommand?,
    val edit: WriteCommand?,
    val delete: WriteCommand?,
    val replyPlaceholder: String?,
    val replyCount: String?,
    val hearted: Boolean,
    val pinned: Boolean,
) {
    /** What the viewer can do to the vote now: a token and a vote it makes sense from (desktop's available_actions). */
    val actions: List<CommentAction>
        get() {
            val vote = vote ?: return emptyList()
            return CommentAction.entries.filter { action ->
                val fits =
                    when (action) {
                        CommentAction.LIKE -> vote != Vote.LIKED
                        CommentAction.UNLIKE -> vote == Vote.LIKED
                        CommentAction.DISLIKE -> vote != Vote.DISLIKED
                        CommentAction.UNDISLIKE -> vote == Vote.DISLIKED
                    }
                fits && votes[action] != null
            }
        }

    /** The like count for the vote it has now; the one it came with when YouTube sent no variant. */
    val shownLikes: String?
        get() = (if (vote == Vote.LIKED) likeCountLiked else likeCountNotLiked) ?: likeCount
}

data class CommentThread(
    val comment: Comment,
    /** Loads (more of) the replies; null when there is nothing further. */
    val repliesToken: String?,
    /** Replies that came inline, nested levels flattened in order. */
    val replies: List<Comment>,
)

enum class CommentsState {
    OK,

    /** Comments are on, and there are none yet. */
    EMPTY,

    /** Turned off, or the answer could not be read: both read as unavailable. */
    DISABLED,
}

data class CommentsPage(
    /** Only on the first page and on a sort switch. */
    val header: CommentsHeader?,
    val threads: List<CommentThread>,
    /** The next page; null is the end of the list. */
    val continuation: String?,
    val state: CommentsState,
    val read: CommentsRead = CommentsRead(null),
)

data class CommentReplies(
    val replies: List<Comment>,
    val continuation: String?,
)

/** Why a comments request failed, as a word the UI words itself. Details go to the log. */
class CommentsException(
    val kind: Kind,
) : Exception(kind.name) {
    enum class Kind {
        /** The comments were read as someone who is not signed in now (or anonymously): reload them. */
        ACCOUNT_CHANGED,

        /** YouTube answered and did not accept it. */
        REJECTED,

        /** The comment no longer exists. */
        GONE,

        /** A post or reply that may have gone through. */
        UNCERTAIN,

        /** Anything else: the network, a refusal, an unreadable answer. */
        FAILED,
    }
}
