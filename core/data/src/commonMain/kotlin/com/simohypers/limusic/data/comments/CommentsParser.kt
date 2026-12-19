package com.simohypers.limusic.data.comments

import com.simohypers.limusic.domain.data.model.comments.Comment
import com.simohypers.limusic.domain.data.model.comments.CommentAuthor
import com.simohypers.limusic.domain.data.model.comments.CommentReplies
import com.simohypers.limusic.domain.data.model.comments.CommentSort
import com.simohypers.limusic.domain.data.model.comments.CommentSortKey
import com.simohypers.limusic.domain.data.model.comments.CommentThread
import com.simohypers.limusic.domain.data.model.comments.CommentsHeader
import com.simohypers.limusic.domain.data.model.comments.CommentsPage
import com.simohypers.limusic.domain.data.model.comments.CommentsState
import com.simohypers.limusic.domain.data.model.comments.Composer
import com.simohypers.limusic.domain.data.model.comments.Vote
import com.simohypers.limusic.domain.data.model.comments.VoteTokens
import com.simohypers.limusic.domain.data.model.comments.WriteCommand
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

// Desktop Limusic's comment parsers (crates/innertube models/comments.rs, comment_write.rs). A comment
// is not inline in its thread: the thread holds keys, and the data sits in frameworkUpdates' mutations,
// joined by entityKey. Every lookup is tolerant: a thread whose entity is missing is skipped, and an
// answer that is not comments at all reads as unavailable. Write commands are taken as the read issued
// them, matched by structure and never by (localized) text, the way youtubei.js (MIT) replays them.

internal const val COMMENT_CREATE_PATH = "comment/create_comment"
internal const val COMMENT_REPLY_PATH = "comment/create_comment_reply"
internal const val COMMENT_UPDATE_PATH = "comment/update_comment"
internal const val COMMENT_UPDATE_REPLY_PATH = "comment/update_comment_reply"
internal const val TEXT_FIELD = "commentText"
internal const val REPLY_EDIT_TEXT_FIELD = "replyText"

/**
 * The first-comments token off a `next` answer: the one tab whose content is a section list with a
 * `reloadContinuationData`. The lyrics and related tabs have no content and a disabled comments tab
 * holds a message, so no token is what disabled means. Not matched on the (localized) tab title.
 */
internal fun parseCommentsToken(root: JsonElement): String? =
    root.findAll("tabRenderer").firstNotNullOfOrNull { tab ->
        (tab.at("content", "sectionListRenderer", "continuations") as? JsonArray)
            ?.firstNotNullOfOrNull { it.at("reloadContinuationData", "continuation").str() }
    }

/**
 * A comments answer: the first page or a sort switch (header and body), or a further page (body only).
 * [first] says how to read an empty one: on a first page no header means it was not comments at all.
 */
internal fun parseCommentsPage(
    root: JsonElement,
    first: Boolean,
): CommentsPage {
    val entities = Entities(root)
    var header: CommentsHeader? = null
    val threads = mutableListOf<CommentThread>()
    var continuation: String? = null
    for (items in root.findAll("continuationItems")) {
        for (item in items as? JsonArray ?: continue) {
            val o = item.obj() ?: continue
            when {
                "commentsHeaderRenderer" in o -> header = header ?: parseHeader(o.getValue("commentsHeaderRenderer"))
                "commentThreadRenderer" in o -> parseThread(o.getValue("commentThreadRenderer"), entities)?.let(threads::add)
                "continuationItemRenderer" in o -> continuation = continuation ?: itemToken(o.getValue("continuationItemRenderer"))
            }
        }
    }
    val state =
        when {
            threads.isNotEmpty() -> CommentsState.OK
            header != null || !first -> CommentsState.EMPTY
            else -> CommentsState.DISABLED
        }
    return CommentsPage(header, threads, continuation, state)
}

/** A replies answer: every reply in order, nested levels flattened, and the "Show more replies" token. */
internal fun parseCommentReplies(root: JsonElement): CommentReplies {
    val entities = Entities(root)
    val replies = mutableListOf<Comment>()
    var continuation: String? = null
    for (items in root.findAll("continuationItems")) {
        for (item in items as? JsonArray ?: continue) {
            val o = item.obj() ?: continue
            o["commentThreadRenderer"]?.let { t ->
                parseThread(t, entities)?.let {
                    replies += it.comment
                    replies += it.replies
                }
            }
            o["continuationItemRenderer"]?.let { continuation = continuation ?: itemToken(it) }
        }
    }
    return CommentReplies(replies, continuation)
}

/** The comment a post or reply put on the page, when the answer carried it. */
internal fun parseWrittenComment(root: JsonElement): CommentThread? {
    val entities = Entities(root)
    return root.findAll("commentThreadRenderer").firstNotNullOfOrNull { parseThread(it, entities) }
}

/** What an answer to a vote or write says about itself. */
internal enum class Verdict { SUCCEEDED, REJECTED, MISSING }

/**
 * `STATUS_SUCCEEDED` in `actionResults[0]` (a vote) or `actionResult` (an edit) succeeds; another
 * status or a top-level `error` is a rejection; none is [Verdict.MISSING], for the caller to decide.
 */
internal fun answerVerdict(answer: JsonElement): Verdict {
    val status = (answer.at("actionResults", "0") ?: answer.at("actionResult")).at("status").str()
    return when {
        answer.obj()?.containsKey("error") == true -> Verdict.REJECTED
        status == "STATUS_SUCCEEDED" -> Verdict.SUCCEEDED
        status != null -> Verdict.REJECTED
        else -> Verdict.MISSING
    }
}

/**
 * A plain path under `comment/`: lowercase letters, digits, `_` and single `/` only. Checked when read
 * and again when sent, since it is appended to the base URL as text.
 */
internal fun isPlainCommentPath(path: String): Boolean =
    path.startsWith("comment/") &&
        path.length > "comment/".length &&
        "//" !in path &&
        !path.endsWith("/") &&
        path.all { it in 'a'..'z' || it in '0'..'9' || it == '_' || it == '/' }

/** A path a command names, kept only if it is a plain comment path under `/youtubei/v1/`. */
internal fun commentPath(apiUrl: String): String? =
    apiUrl.takeIf { it.startsWith("/youtubei/v1/") }?.removePrefix("/youtubei/v1/")?.takeIf(::isPlainCommentPath)

// --- the parts of a page -------------------------------------------------------------------

private class Entities(
    root: JsonElement,
) {
    private val byKey =
        (root.at("frameworkUpdates", "entityBatchUpdate", "mutations") as? JsonArray)
            .orEmpty()
            .mapNotNull { m -> m.at("entityKey").str()?.let { key -> m.at("payload")?.let { key to it } } }
            .toMap()

    /** The [kind] payload stored under [key]. */
    fun get(
        key: String?,
        kind: String,
    ): JsonElement? = key?.let { byKey[it] }.at(kind)
}

private fun parseHeader(h: JsonElement): CommentsHeader {
    val count = h.at("commentsCount", "runs", "0", "text").str() ?: h.at("countText", "runs", "0", "text").str()
    val items = (h.at("sortMenu", "sortFilterSubMenuRenderer", "subMenuItems") as? JsonArray).orEmpty()
    val sorts =
        items.zip(listOf(CommentSortKey.TOP, CommentSortKey.NEWEST)).mapNotNull { (item, key) ->
            val token = item.at("continuation", "reloadContinuationData", "continuation").str() ?: return@mapNotNull null
            CommentSort(key, item.at("selected").bool() ?: false, token)
        }
    return CommentsHeader(count, sorts, createCommand(h))
}

/** A further page's token sits under `continuationEndpoint`; the replies' "Show more replies" under `button`. */
private fun itemToken(c: JsonElement): String? =
    (c.at("continuationEndpoint", "continuationCommand") ?: c.at("button", "buttonRenderer", "command", "continuationCommand"))
        .at("token")
        .str()

private fun parseThread(
    t: JsonElement,
    entities: Entities,
): CommentThread? {
    val vm = t.at("commentViewModel", "commentViewModel") ?: return null
    val pinned = vm.obj()?.containsKey("pinnedText") == true || t.at("renderingPriority").str() == "RENDERING_PRIORITY_PINNED_COMMENT"
    val comment = parseComment(vm, pinned, entities) ?: return null
    val replies = mutableListOf<Comment>()
    var repliesToken: String? = null
    for (sub in (t.at("replies", "commentRepliesRenderer", "subThreads") as? JsonArray).orEmpty()) {
        sub.at("commentThreadRenderer")?.let { inner ->
            parseThread(inner, entities)?.let {
                replies += it.comment
                replies += it.replies
            }
        }
        sub.at("continuationItemRenderer")?.let { repliesToken = repliesToken ?: itemToken(it) }
    }
    return CommentThread(comment, repliesToken, replies)
}

private fun parseComment(
    vm: JsonElement,
    pinned: Boolean,
    entities: Entities,
): Comment? {
    val payload = entities.get(vm.at("commentKey").str(), "commentEntityPayload") ?: return null
    val props = payload.at("properties") ?: return null
    val author = payload.at("author") ?: return null
    val toolbar = payload.at("toolbar")
    val state = entities.get(vm.at("toolbarStateKey").str(), "engagementToolbarStateEntityPayload")
    // A value this does not know is "no state", not an error and not neutral.
    val vote =
        when (state.at("likeState").str()) {
            "TOOLBAR_LIKE_STATE_LIKED" -> Vote.LIKED
            "TOOLBAR_LIKE_STATE_DISLIKED" -> Vote.DISLIKED
            "TOOLBAR_LIKE_STATE_INDIFFERENT" -> Vote.NEUTRAL
            else -> null
        }
    val surface = entities.get(vm.at("toolbarSurfaceKey").str(), "engagementToolbarSurfaceEntityPayload")
    val own = author.at("isCurrentUser").bool() ?: false
    val reply = surface?.let(::replyCommand)
    // Edit and delete: the viewer's own comment's menu, by structure, and nowhere else.
    val menu = if (own && surface != null) menuCommands(surface) else MenuCommands()
    val flag = { key: String -> author.at(key).bool() ?: false }
    return Comment(
        id = props.at("commentId").str() ?: vm.at("commentId").str() ?: return null,
        text = props.at("content", "content").str() ?: return null,
        author =
            CommentAuthor(
                name = author.at("displayName").str() ?: return null,
                channelId = author.at("channelId").nonEmpty(),
                avatar = author.at("avatarThumbnailUrl").nonEmpty(),
                verified = flag("isVerified"),
                isCreator = flag("isCreator"),
                isArtist = flag("isArtist"),
            ),
        published = props.at("publishedTime").nonEmpty(),
        likeCount = toolbar.at(if (vote == Vote.LIKED) "likeCountLiked" else "likeCountNotliked").nonEmpty(),
        likeCountNotLiked = toolbar.at("likeCountNotliked").nonEmpty(),
        likeCountLiked = toolbar.at("likeCountLiked").nonEmpty(),
        vote = vote,
        votes = surface?.let(::voteTokens) ?: VoteTokens(),
        own = own,
        editText = menu.editText,
        reply = reply?.second,
        edit = menu.edit,
        delete = menu.delete,
        replyPlaceholder = reply?.first,
        replyCount = toolbar.at("replyCount").nonEmpty(),
        hearted = state.at("heartState").str() == "TOOLBAR_HEART_STATE_HEARTED",
        pinned = pinned,
    )
}

// --- the commands a read carries -------------------------------------------------------------

/** The four vote tokens off a toolbar surface. The signed-out surface (`prepareAccountCommand`) has none. */
private fun voteTokens(surface: JsonElement): VoteTokens {
    if (surface.obj()?.containsKey("prepareAccountCommand") == true) return VoteTokens()
    val token = { key: String -> surface.at(key)?.let(::actionToken) }
    return VoteTokens(token("likeCommand"), token("unlikeCommand"), token("dislikeCommand"), token("undislikeCommand"))
}

/** The `performCommentActionEndpoint` token under a command, searched for so a wrapper doesn't lose it. */
private fun actionToken(command: JsonElement): String? {
    val endpoint = command.findAll("performCommentActionEndpoint").firstOrNull() ?: return null
    val token = endpoint.at("action").str() ?: (endpoint.at("actions") as? JsonArray)?.firstOrNull().str()
    return token?.takeIf { it.isNotEmpty() }
}

/** NavigationEndpoint's unwrapping: the first of `innertubeCommand`, `command`, `performOnceCommand`, or the node. */
private fun unwrapCommand(node: JsonElement): JsonElement = listOf("innertubeCommand", "command", "performOnceCommand").firstNotNullOfOrNull { node.at(it) } ?: node

/** A button's command: the first of `serviceEndpoint`, `navigationEndpoint`, `command`. */
private fun buttonCommand(button: JsonElement?): JsonElement? = listOf("serviceEndpoint", "navigationEndpoint", "command").firstNotNullOfOrNull { button.at(it) }

private fun runsText(v: JsonElement?): String? = v.at("runs", "0", "text").nonEmpty()

/** The comment box: its placeholder and the submit button's `createCommentParams`. Signed out it has no button. */
private fun createCommand(header: JsonElement): Composer? {
    val simplebox = header.at("createRenderer", "commentSimpleboxRenderer") ?: return null
    val data = buttonCommand(simplebox.at("submitButton", "buttonRenderer"))?.let(::unwrapCommand) ?: return null
    val params = data.at("createCommentEndpoint", "createCommentParams").nonEmpty() ?: return null
    return Composer(
        runsText(simplebox.at("placeholderText")),
        WriteCommand.Endpoint(COMMENT_CREATE_PATH, "createCommentParams", params, TEXT_FIELD),
    )
}

/** A write a button's command can carry: its endpoint and params field, the path when it names none, the text field. */
private class Shape(
    val endpoint: String,
    val field: String,
    val fallback: String,
    val textField: String,
)

private val REPLY = Shape("createCommentReplyEndpoint", "createReplyParams", COMMENT_REPLY_PATH, TEXT_FIELD)

/** The command under [service] if it carries a non-empty params string; its path is the plain one it names, else the fallback. */
private fun replay(
    service: JsonElement?,
    shape: Shape,
): WriteCommand? {
    service ?: return null
    val data = unwrapCommand(service)
    val params = data.at(shape.endpoint, shape.field).nonEmpty() ?: return null
    val path =
        listOf(data, service).firstNotNullOfOrNull { it.at("commandMetadata", "webCommandMetadata", "apiUrl").str() }?.let(::commentPath)
            ?: shape.fallback
    return WriteCommand.Endpoint(path, shape.field, params, shape.textField)
}

/** A comment's reply command and its dialog's placeholder. */
private fun replyCommand(surface: JsonElement): Pair<String?, WriteCommand>? {
    val dialog = surface.at("replyCommand")?.findAll("commentReplyDialogRenderer")?.firstOrNull() ?: return null
    val command = replay(buttonCommand(dialog.at("replyButton", "buttonRenderer")), REPLY) ?: return null
    return runsText(dialog.at("placeholderText")) to command
}

/** One of the two edit dialogs a menu item can open, its submit button, and the write it carries. */
private class EditShape(
    val dialog: List<String>,
    val button: List<String>,
    val shape: Shape,
)

private val EDIT_SHAPES =
    listOf(
        // A top-level comment.
        EditShape(
            listOf("updateCommentDialogEndpoint", "dialog", "commentDialogRenderer"),
            listOf("submitButton", "buttonRenderer", "serviceEndpoint"),
            Shape("updateCommentEndpoint", "updateCommentParams", COMMENT_UPDATE_PATH, TEXT_FIELD),
        ),
        // A reply.
        EditShape(
            listOf("updateCommentReplyDialogEndpoint", "dialog", "commentReplyDialogRenderer"),
            listOf("replyButton", "buttonRenderer", "serviceEndpoint"),
            Shape("updateCommentReplyEndpoint", "updateReplyParams", COMMENT_UPDATE_REPLY_PATH, REPLY_EDIT_TEXT_FIELD),
        ),
    )

private class MenuCommands(
    val edit: WriteCommand? = null,
    val editText: String? = null,
    val delete: WriteCommand? = null,
)

/** The viewer's own comment's edit and delete, from its toolbar surface's menu. Anything that doesn't match offers nothing. */
private fun menuCommands(surface: JsonElement): MenuCommands {
    var edit: Pair<WriteCommand, String?>? = null
    var delete: WriteCommand? = null
    val items = surface.at("menuCommand")?.findAll("menuRenderer").orEmpty().flatMap { (it.at("items") as? JsonArray).orEmpty() }
    for (item in items) {
        // The renderer inside the item, whatever it is called, that carries the navigationEndpoint.
        val nav = item.obj()?.values?.firstNotNullOfOrNull { it.at("navigationEndpoint") } ?: continue
        if (edit == null) {
            edit = editOf(nav)
            if (edit != null) continue
        }
        if (delete == null) delete = deleteOf(nav)
    }
    return MenuCommands(edit?.first, edit?.second, delete)
}

private fun editOf(navigation: JsonElement): Pair<WriteCommand, String?>? =
    EDIT_SHAPES.firstNotNullOfOrNull { e ->
        val dialog = unwrapCommand(navigation).at(*e.dialog.toTypedArray()) ?: return@firstNotNullOfOrNull null
        val command = replay(dialog.at(*e.button.toTypedArray()), e.shape) ?: return@firstNotNullOfOrNull null
        command to editableText(dialog.at("editableText"))
    }

/** A confirm dialog whose confirm button holds a `performCommentActionEndpoint` token, sent like a vote. */
private fun deleteOf(navigation: JsonElement): WriteCommand? {
    val service =
        unwrapCommand(navigation).at("confirmDialogEndpoint", "content", "confirmDialogRenderer", "confirmButton", "buttonRenderer", "serviceEndpoint")
            ?: return null
    unwrapCommand(service).at("performCommentActionEndpoint") ?: return null
    return WriteCommand.Action(actionToken(service) ?: return null)
}

/** A plain reading of `editableText`: `simpleText`, `content`, or every run's text. Anything else is null. */
private fun editableText(v: JsonElement?): String? {
    v ?: return null
    val text =
        v.at("simpleText").str()
            ?: v.at("content").str()
            ?: (v.at("runs") as? JsonArray)?.map { it.at("text").str() ?: return null }?.joinToString("")
    return text?.takeIf { it.isNotEmpty() }
}

// --- JSON -------------------------------------------------------------------------------------

private fun JsonElement?.obj() = this as? JsonObject

/** The value at [path]: object keys, or array indexes as numbers. */
private fun JsonElement?.at(vararg path: String): JsonElement? =
    path.fold(this) { e, key ->
        when (e) {
            is JsonObject -> e[key]
            is JsonArray -> key.toIntOrNull()?.let(e::getOrNull)
            else -> null
        }
    }

private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

/** A string that is not empty: YouTube sends `""` for none. */
private fun JsonElement?.nonEmpty(): String? = str()?.takeIf { it.isNotEmpty() }

private fun JsonElement?.bool(): Boolean? = (this as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull

/** Every value under [key] at any depth, matches included (desktop's find_all). */
private fun JsonElement.findAll(
    key: String,
    out: MutableList<JsonElement> = mutableListOf(),
): List<JsonElement> {
    when (this) {
        is JsonObject ->
            forEach { (k, v) ->
                if (k == key) out += v
                v.findAll(key, out)
            }
        is JsonArray -> forEach { it.findAll(key, out) }
        else -> Unit
    }
    return out
}
