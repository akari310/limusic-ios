package com.simohypers.limusic.data.comments

import com.simohypers.limusic.domain.data.model.comments.CommentAction
import com.simohypers.limusic.domain.data.model.comments.CommentSortKey
import com.simohypers.limusic.domain.data.model.comments.CommentsPage
import com.simohypers.limusic.domain.data.model.comments.CommentsState
import com.simohypers.limusic.domain.data.model.comments.Vote
import com.simohypers.limusic.domain.data.model.comments.WriteCommand
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Desktop Limusic's comments parser tests (models/comments.rs, comment_write.rs), ported. */
class CommentsParserTest {
    private fun load(s: String): JsonElement = Json.parseToJsonElement(s)

    private fun CommentsPage.comment(id: String) = threads.first { it.comment.id == id }.comment

    // --- anonymous reads (real answers) -----------------------------------------------------

    @Test
    fun initialPageHasHeaderSortsPinnedHeartedAndVerified() {
        val page = parseCommentsPage(load(INITIAL), first = true)
        assertEquals(CommentsState.OK, page.state)
        assertNotNull(page.continuation)
        val header = assertNotNull(page.header)
        assertNotNull(header.countText)
        assertEquals(listOf(CommentSortKey.TOP to true, CommentSortKey.NEWEST to false), header.sorts.map { it.key to it.selected })
        assertTrue(header.sorts.all { it.token.isNotEmpty() })
        assertNull(header.composer, "anonymous: no comment box")
        val first = page.threads[0]
        assertTrue(first.comment.pinned)
        assertTrue(first.comment.hearted)
        assertNotNull(first.repliesToken)
        assertNotNull(first.comment.replyCount)
        assertTrue(page.threads.any { it.comment.author.verified })
        assertEquals(1, page.threads.count { it.comment.pinned })
        // Read anonymously: neutral, every command empty, so nothing is offered.
        for (t in page.threads) {
            assertEquals(Vote.NEUTRAL, t.comment.vote)
            assertTrue(t.comment.actions.isEmpty())
            assertNull(t.comment.reply)
        }
    }

    @Test
    fun repliesFlattenNestedLevelsAndReadTheButtonTokenPath() {
        val replies = parseCommentReplies(load(REPLIES))
        assertTrue(replies.replies.size >= 3)
        assertNotNull(replies.continuation, "Show more replies keeps its token under button.buttonRenderer.command")
        val page = parseCommentsPage(load(REPLIES), first = false)
        assertNotNull(page.continuation)
        assertTrue(replies.replies.size > page.threads.size, "nested replies are flattened in")
    }

    @Test
    fun theCommentsTabTokenIsThereWhenOnAndNotWhenOff() {
        val tabs = load(TABS).jsonObject
        val wrap = { tab: String -> load("""{"tabs":[{"tabRenderer":${tabs.getValue(tab)}}]}""") }
        assertNotNull(parseCommentsToken(wrap("enabledTab")))
        assertNull(parseCommentsToken(wrap("disabledTab")))
        val others =
            """{"tabs":[{"tabRenderer":{"title":"Lyrics","endpoint":{"browseEndpoint":{"browseId":"MPLYtX"}}}},
            {"tabRenderer":{"title":"Up next","content":{"musicQueueRenderer":{}}}}]}"""
        assertNull(parseCommentsToken(load(others)))
    }

    @Test
    fun zeroCommentsIsEmptyAndNoAnswerIsDisabled() {
        val zero =
            """{"onResponseReceivedEndpoints":[{"reloadContinuationItemsCommand":{"continuationItems":[
            {"commentsHeaderRenderer":{"countText":{"runs":[{"text":"0"}]}}}]}},{"reloadContinuationItemsCommand":{}}]}"""
        assertEquals(CommentsState.EMPTY, parseCommentsPage(load(zero), first = true).state)
        assertEquals(CommentsState.DISABLED, parseCommentsPage(load("{}"), first = true).state)
        assertEquals(CommentsState.EMPTY, parseCommentsPage(load("{}"), first = false).state, "a later page: the end")
    }

    @Test
    fun aThreadWithoutItsEntityIsSkipped() {
        val all = parseCommentsPage(load(INITIAL), first = true).threads.size
        val bare = INITIAL.replace(Regex(""""mutations":\[.*],"timestamp""""), """"mutations":[],"timestamp"""")
        val page = parseCommentsPage(load(bare), first = true)
        assertTrue(all > 0 && page.threads.isEmpty())
        assertEquals(CommentsState.EMPTY, page.state, "the header is still there")
    }

    @Test
    fun sortsFollowMenuOrderAndSelectedComesFromTheAnswer() {
        val menu = { items: String -> load("""{"continuationItems":[{"commentsHeaderRenderer":{"sortMenu":{"sortFilterSubMenuRenderer":{"subMenuItems":$items}}}}]}""") }
        val entry = { title: String, selected: Boolean, token: String ->
            """{"title":"$title","selected":$selected,"continuation":{"reloadContinuationData":{"continuation":"$token"}}}"""
        }
        val sorts = parseCommentsPage(menu("[${entry("Beste", false, "tok-top")},${entry("Neueste", true, "tok-new")}]"), true).header!!.sorts
        assertEquals(listOf(Triple(CommentSortKey.TOP, false, "tok-top"), Triple(CommentSortKey.NEWEST, true, "tok-new")), sorts.map { Triple(it.key, it.selected, it.token) })
        // An entry with no token is dropped without moving the other into its slot.
        val one = parseCommentsPage(menu("""[{"title":"x"},${entry("y", true, "tok-new")}]"""), true).header!!.sorts
        assertEquals(listOf(CommentSortKey.NEWEST to true), one.map { it.key to it.selected })
    }

    @Test
    fun threadsAndRepliesKeepTheAnswersOrder() {
        val thread = { key: String, subs: String? ->
            """{"commentThreadRenderer":{"commentViewModel":{"commentViewModel":{"commentKey":"$key","commentId":"$key"}}""" +
                (subs?.let { ""","replies":{"commentRepliesRenderer":{"subThreads":[$it]}}""" } ?: "") + "}}"
        }
        val mutation = { key: String -> """{"entityKey":"$key","payload":{"commentEntityPayload":{"properties":{"commentId":"$key","content":{"content":"$key"}},"author":{"displayName":"@a"}}}}""" }
        val root =
            load(
                """{"onResponseReceivedActions":[{"appendContinuationItemsAction":{"continuationItems":[
                ${thread("r2", thread("n2b", null) + "," + thread("n2a", null))},${thread("r1", null)}]}}],
                "frameworkUpdates":{"entityBatchUpdate":{"mutations":[${listOf("r1", "n2a", "r2", "n2b").joinToString(",") { mutation(it) }}]}}}""",
            )
        assertEquals(listOf("r2", "n2b", "n2a", "r1"), parseCommentReplies(root).replies.map { it.id })
        val page = parseCommentsPage(root, first = false)
        assertEquals(listOf("r2", "r1"), page.threads.map { it.comment.id })
        assertEquals(listOf("n2b", "n2a"), page.threads[0].replies.map { it.id })
    }

    // --- signed in: votes ---------------------------------------------------------------------

    private val actions = listOf("like", "unlike", "dislike", "undislike")

    private fun votes(
        id: String,
        which: List<String> = actions,
    ) = which.joinToString(",", "{", "}") { """"${it}Command":{"innertubeCommand":{"performCommentActionEndpoint":{"action":"tok-$it-$id"}}}""" }

    /** A comment as a signed-in read carries it: its thread item and its entity mutations. */
    private fun case(
        id: String,
        own: Boolean = false,
        likeState: String? = "TOOLBAR_LIKE_STATE_INDIFFERENT",
        surface: String? = null,
    ): Pair<String, List<String>> {
        val item =
            """{"commentThreadRenderer":{"commentViewModel":{"commentViewModel":{"commentKey":"$id-key","toolbarStateKey":"$id-state",""" +
                (if (surface != null) """"toolbarSurfaceKey":"$id-surface",""" else "") + """"commentId":"$id"}}}}"""
        val muts =
            listOfNotNull(
                """{"entityKey":"$id-key","payload":{"commentEntityPayload":{"properties":{"commentId":"$id","content":{"content":"Comment $id"},"publishedTime":"1 day ago"},
                "author":{"displayName":"@$id","channelId":"UCfixture","isCurrentUser":$own},"toolbar":{"likeCountNotliked":"41","likeCountLiked":"42","replyCount":""}}}}""",
                likeState?.let { """{"entityKey":"$id-state","payload":{"engagementToolbarStateEntityPayload":{"likeState":"$it","heartState":"TOOLBAR_HEART_STATE_UNHEARTED"}}}""" },
                surface?.let { """{"entityKey":"$id-surface","payload":{"engagementToolbarSurfaceEntityPayload":$it}}""" },
            )
        return item to muts
    }

    private fun page(
        cases: List<Pair<String, List<String>>>,
        header: String? = null,
    ) = load(
        """{"onResponseReceivedEndpoints":[{"reloadContinuationItemsCommand":{"continuationItems":[""" +
            (listOfNotNull(header?.let { """{"commentsHeaderRenderer":$it}""" }) + cases.map { it.first }).joinToString(",") +
            """]}}],"frameworkUpdates":{"entityBatchUpdate":{"mutations":[${cases.flatMap { it.second }.joinToString(",")}]}}}""",
    )

    @Test
    fun theVoteAndWhatIsOfferedFollowTheAnswer() {
        val empty = actions.joinToString(",", "{", "}") { """"${it}Command":{"innertubeCommand":{}}""" }
        val signedOut = votes("so", listOf("like")).dropLast(1) + ""","prepareAccountCommand":{}}"""
        val p =
            parseCommentsPage(
                page(
                    listOf(
                        case("neutral", surface = votes("neutral")),
                        case("liked", likeState = "TOOLBAR_LIKE_STATE_LIKED", surface = votes("liked")),
                        case("disliked", likeState = "TOOLBAR_LIKE_STATE_DISLIKED", surface = votes("disliked")),
                        case("empty_commands", surface = empty),
                        case("state_missing", likeState = null, surface = votes("state_missing")),
                        case("like_only", surface = votes("like_only", listOf("like"))),
                        case("signed_out_surface", surface = signedOut),
                        case("unknown_state", likeState = "TOOLBAR_LIKE_STATE_NEW", surface = votes("unknown_state")),
                    ),
                ),
                first = false,
            )
        val n = Vote.NEUTRAL
        val want =
            listOf(
                Triple("neutral", n, listOf(CommentAction.LIKE, CommentAction.DISLIKE)),
                Triple("liked", Vote.LIKED, listOf(CommentAction.UNLIKE, CommentAction.DISLIKE)),
                Triple("disliked", Vote.DISLIKED, listOf(CommentAction.LIKE, CommentAction.UNDISLIKE)),
                Triple("empty_commands", n, emptyList()),
                Triple("state_missing", null, emptyList()),
                Triple("like_only", n, listOf(CommentAction.LIKE)),
                Triple("signed_out_surface", n, emptyList()),
                Triple("unknown_state", null, emptyList()),
            )
        for ((id, vote, offered) in want) {
            val c = p.comment(id)
            assertEquals(vote to offered, c.vote to c.actions, id)
        }
        assertEquals("tok-dislike-liked", p.comment("liked").votes[CommentAction.DISLIKE])
        assertFalse("tok-" in p.comment("neutral").votes.toString(), "no token in toString")
        // Both counts as sent; the shown one follows the vote and swaps, never adds.
        val neutral = p.comment("neutral")
        assertEquals(Triple("41", "42", "41"), Triple(neutral.likeCountNotLiked, neutral.likeCountLiked, neutral.shownLikes))
        assertEquals("42", neutral.copy(vote = Vote.LIKED).shownLikes)
        assertEquals("42", p.comment("liked").likeCount)
    }

    // --- signed in: writes ----------------------------------------------------------------------

    private fun replySurface(
        id: String,
        menu: String? = null,
        apiUrl: String? = null,
    ): String {
        val meta = apiUrl?.let { """"commandMetadata":{"webCommandMetadata":{"apiUrl":"$it"}},""" } ?: ""
        val reply =
            """"replyCommand":{"innertubeCommand":{"createCommentReplyDialogEndpoint":{"dialog":{"commentReplyDialogRenderer":{
            "placeholderText":{"runs":[{"text":"Add a reply..."}]},"replyButton":{"buttonRenderer":{"serviceEndpoint":{$meta
            "createCommentReplyEndpoint":{"createReplyParams":"reply-params-$id"}}}}}}}}}"""
        return votes(id).dropLast(1) + ",$reply" + (menu?.let { ""","menuCommand":{"innertubeCommand":{"menuEndpoint":{"menu":{"menuRenderer":{"items":$it}}}}}""" } ?: "") + "}"
    }

    private fun ownMenu(id: String) =
        """[{"menuNavigationItemRenderer":{"navigationEndpoint":{"updateCommentDialogEndpoint":{"dialog":{"commentDialogRenderer":{
        "editableText":{"runs":[{"text":"old "},{"text":"text"}]},"submitButton":{"buttonRenderer":{"serviceEndpoint":{
        "commandMetadata":{"webCommandMetadata":{"apiUrl":"/youtubei/v1/comment/update_comment"}},"updateCommentEndpoint":{"updateCommentParams":"edit-params-$id"}}}}}}}}}},
        {"menuNavigationItemRenderer":{"navigationEndpoint":{"confirmDialogEndpoint":{"content":{"confirmDialogRenderer":{"confirmButton":{"buttonRenderer":{
        "serviceEndpoint":{"performCommentActionEndpoint":{"action":"delete-token-$id"}}}}}}}}}}]"""

    private fun replyEditMenu(id: String) =
        """[{"menuNavigationItemRenderer":{"navigationEndpoint":{"updateCommentReplyDialogEndpoint":{"dialog":{"commentReplyDialogRenderer":{
        "editableText":{"simpleText":"old reply"},"replyButton":{"buttonRenderer":{"serviceEndpoint":{"updateCommentReplyEndpoint":{"updateReplyParams":"edit-reply-params-$id"}}}}}}}}}}]"""

    private val composerHeader =
        """{"createRenderer":{"commentSimpleboxRenderer":{"placeholderText":{"runs":[{"text":"Add a comment..."}]},
        "submitButton":{"buttonRenderer":{"serviceEndpoint":{"createCommentEndpoint":{"createCommentParams":"create-params"}}}}}}}"""

    @Test
    fun writesAreTheCommandsTheReadCarriedAndEditDeleteOnlyOnOwnComments() {
        val p =
            parseCommentsPage(
                page(
                    listOf(
                        case("own_full", own = true, surface = replySurface("own_full", ownMenu("own_full"))),
                        case("other", surface = replySurface("other", ownMenu("other"))),
                        case("own_bare", own = true, surface = replySurface("own_bare")),
                        case("no_reply", surface = votes("no_reply")),
                        case("own_reply", own = true, surface = replySurface("own_reply", replyEditMenu("own_reply"), "/youtubei/v1/comment/reply_v2")),
                        case("hostile", surface = replySurface("hostile", apiUrl = "https://evil.example/youtubei/v1/comment/x")),
                    ),
                    header = composerHeader,
                ),
                first = true,
            )
        val composer = assertNotNull(p.header?.composer)
        assertEquals("Add a comment...", composer.placeholder)
        composer.command.let { assertEndpoint(it, COMMENT_CREATE_PATH, "createCommentParams", "create-params", TEXT_FIELD) }

        val own = p.comment("own_full")
        assertEndpoint(own.reply, COMMENT_REPLY_PATH, "createReplyParams", "reply-params-own_full", TEXT_FIELD)
        assertEndpoint(own.edit, "comment/update_comment", "updateCommentParams", "edit-params-own_full", TEXT_FIELD)
        assertEquals("old text", own.editText)
        assertEquals("delete-token-own_full", assertIs<WriteCommand.Action>(own.delete).token)
        assertEquals("Add a reply...", own.replyPlaceholder)

        // Someone else's comment with the same menu: reply only.
        val other = p.comment("other")
        assertNotNull(other.reply)
        assertNull(other.edit)
        assertNull(other.delete)
        assertNull(p.comment("own_bare").edit)
        assertNull(p.comment("no_reply").reply)

        val reply = p.comment("own_reply")
        assertEndpoint(reply.reply, "comment/reply_v2", "createReplyParams", "reply-params-own_reply", TEXT_FIELD)
        assertEndpoint(reply.edit, COMMENT_UPDATE_REPLY_PATH, "updateReplyParams", "edit-reply-params-own_reply", REPLY_EDIT_TEXT_FIELD)
        assertEquals("old reply", reply.editText)
        // A path that is not a plain comment path is never used: the constant stands in.
        assertEndpoint(p.comment("hostile").reply, COMMENT_REPLY_PATH, "createReplyParams", "reply-params-hostile", TEXT_FIELD)
        assertFalse("params" in own.reply.toString(), "no params in toString")
    }

    private fun assertEndpoint(
        command: WriteCommand?,
        path: String,
        field: String,
        params: String,
        textField: String,
    ) {
        val e = assertIs<WriteCommand.Endpoint>(command)
        assertEquals(listOf(path, field, params, textField), listOf(e.path, e.paramsField, e.params, e.textField))
    }

    @Test
    fun aWrittenCommentIsTheAnswersThread() {
        val (item, muts) = case("mine", own = true, surface = replySurface("mine", ownMenu("mine")))
        val answer = load("""{"actions":[{"createCommentAction":{"contents":$item}}],"frameworkUpdates":{"entityBatchUpdate":{"mutations":[${muts.joinToString(",")}]}}}""")
        val written = assertNotNull(parseWrittenComment(answer))
        assertEquals("mine", written.comment.id)
        assertNotNull(written.comment.delete, "can be deleted at once")
        assertNull(parseWrittenComment(load("""{"actionResult":{"status":"STATUS_SUCCEEDED"}}""")))
    }

    @Test
    fun onlyPlainCommentPathsAreSent() {
        assertEquals("comment/create_comment_reply", commentPath("/youtubei/v1/comment/create_comment_reply"))
        for (bad in listOf(
            "/youtubei/v1/browse",
            "/youtubei/v1/comment/",
            "/youtubei/v1/comment",
            "/youtubei/v1/comment//x",
            "/youtubei/v1/comment/x/",
            "/youtubei/v1/comment/../browse",
            "/youtubei/v1/comment/X",
            "/youtubei/v1/comment/a?b=c",
            "https://evil.example/youtubei/v1/comment/x",
            "//evil.example/youtubei/v1/comment/x",
            "/youtubei/v1/comment/%2e%2e/browse",
            "/youtubei/v1/comment/x@evil.example",
            "/youtubei/v1/comment/x y",
            "/youtubei/v1/comment/é",
            "/youtubei/v1//comment/x",
            "/youtubei/v1/comment/x.json",
            "comment/x",
            "",
        )) {
            assertNull(commentPath(bad), bad)
        }
    }

    @Test
    fun answersSayWhetherTheyWereTaken() {
        assertEquals(Verdict.SUCCEEDED, answerVerdict(load("""{"actionResults":[{"status":"STATUS_SUCCEEDED"}]}""")))
        assertEquals(Verdict.SUCCEEDED, answerVerdict(load("""{"actionResult":{"status":"STATUS_SUCCEEDED"}}""")))
        assertEquals(Verdict.REJECTED, answerVerdict(load("""{"actionResults":[{"status":"STATUS_FAILED"}]}""")))
        assertEquals(Verdict.REJECTED, answerVerdict(load("""{"error":{},"actionResults":[{"status":"STATUS_SUCCEEDED"}]}""")))
        assertEquals(Verdict.MISSING, answerVerdict(load("{}")))
    }
}
