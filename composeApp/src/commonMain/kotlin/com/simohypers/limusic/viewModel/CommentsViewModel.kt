package com.simohypers.limusic.viewModel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewModelScope
import com.simohypers.limusic.domain.data.model.comments.Comment
import com.simohypers.limusic.domain.data.model.comments.CommentAction
import com.simohypers.limusic.domain.data.model.comments.CommentSortKey
import com.simohypers.limusic.domain.data.model.comments.CommentThread
import com.simohypers.limusic.domain.data.model.comments.CommentsException
import com.simohypers.limusic.domain.data.model.comments.CommentsException.Kind
import com.simohypers.limusic.domain.data.model.comments.CommentsHeader
import com.simohypers.limusic.domain.data.model.comments.CommentsPage
import com.simohypers.limusic.domain.data.model.comments.CommentsRead
import com.simohypers.limusic.domain.data.model.comments.CommentsState
import com.simohypers.limusic.domain.repository.CommentsRepository
import com.simohypers.limusic.viewModel.base.BaseViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import limusic.composeapp.generated.resources.Res
import limusic.composeapp.generated.resources.comment_action_failed
import limusic.composeapp.generated.resources.comment_action_rejected
import limusic.composeapp.generated.resources.comment_delete_failed
import limusic.composeapp.generated.resources.comment_gone
import limusic.composeapp.generated.resources.comment_posted
import limusic.composeapp.generated.resources.comment_write_failed
import limusic.composeapp.generated.resources.comment_write_rejected
import limusic.composeapp.generated.resources.comment_write_unconfirmed
import limusic.composeapp.generated.resources.could_not_load_comments
import org.jetbrains.compose.resources.StringResource

/** A thread, and what the sheet is doing with its replies. */
data class ThreadView(
    val comment: Comment,
    /** Replies loaded so far, nested levels already flattened. */
    val replies: List<Comment>,
    /** The next page of replies; null when there is nothing (more) to fetch. */
    val repliesToken: String?,
    val open: Boolean = false,
    val loading: Boolean = false,
    val error: Boolean = false,
)

/** `ERROR` is a failed request (retry), `RELOAD` a sign-in change under the comments; disabled and empty are answers. */
enum class CommentsStatus { IDLE, LOADING, READY, ERROR, RELOAD }

/** What the one composer at the foot of the sheet writes. */
sealed interface DraftTarget {
    data object New : DraftTarget

    data class Reply(
        val comment: Comment,
    ) : DraftTarget

    data class Edit(
        val comment: Comment,
    ) : DraftTarget
}

data class CommentsUiState(
    /** The track the comments on screen belong to. */
    val videoId: String? = null,
    /** Its title, for the line shown while the sheet is held on it. */
    val title: String = "",
    /** Another track plays while a draft holds the sheet on [videoId]. */
    val held: Boolean = false,
    val status: CommentsStatus = CommentsStatus.IDLE,
    val state: CommentsState = CommentsState.OK,
    val header: CommentsHeader? = null,
    val read: CommentsRead = CommentsRead(null),
    val threads: List<ThreadView> = emptyList(),
    val continuation: String? = null,
    val loadingMore: Boolean = false,
    val moreError: Boolean = false,
    /** Comments with a vote in flight. */
    val acting: Set<String> = emptySet(),
    /** Comments hidden since their deletion was confirmed (back if it fails). */
    val hidden: Set<String> = emptySet(),
    val confirmDelete: Comment? = null,
    val target: DraftTarget = DraftTarget.New,
    /** A post, reply or edit waiting for its answer. */
    val sending: Boolean = false,
)

/**
 * Desktop's comments store (ui/src/lib/comments.svelte.ts) for the phone's comments sheet: one track's
 * comments, kept while the sheet closes and opens again on the same track and the same sign-in. An
 * answer is applied only if [gen] (every load and sort switch) is still the one it was asked under; a
 * write only if [session] (every load) is. Desktop's two composers are one here, at the foot of the
 * sheet, aimed at the track, a comment to reply to, or one of the viewer's own to edit.
 */
class CommentsViewModel(
    private val repository: CommentsRepository,
) : BaseViewModel() {
    private val _ui = MutableStateFlow(CommentsUiState())
    val ui: StateFlow<CommentsUiState> = _ui

    /** The composer's text. Snapshot state, not the flow: a text field has to see its own edits at once. */
    var text by mutableStateOf("")

    /** Who was signed in when the comments were loaded: a change means everything here belongs to someone else. */
    private var loadedAs: String? = null
    private var gen = 0
    private var session = 0

    /** A draft or a send holds the sheet on the track it was written for. */
    private fun composing() = text.isNotBlank() || _ui.value.sending

    /**
     * Follow the playing track [videoId]. While a draft holds the sheet, it stays on the comments it
     * shows and only notes it is held; [force] is "Show current track", which drops the draft.
     */
    fun follow(
        videoId: String,
        title: String,
        force: Boolean = false,
    ) {
        val s = _ui.value
        if (force && s.sending) return
        val sameSignIn = loadedAs == repository.identity()
        if (!force && sameSignIn && s.videoId != null && s.videoId != videoId && composing()) {
            _ui.update { it.copy(held = true) }
            return
        }
        _ui.update { it.copy(held = false, title = title) }
        load(videoId, force)
    }

    /** A track's comments. Nothing is sent when they are loaded already for it under the same sign-in; [force] retries. */
    fun load(
        videoId: String,
        force: Boolean = false,
    ) {
        val s = _ui.value
        val settled = s.status != CommentsStatus.ERROR && s.status != CommentsStatus.RELOAD && s.status != CommentsStatus.IDLE
        if (!force && s.videoId == videoId && settled && loadedAs == repository.identity()) return
        val g = ++gen
        session++
        loadedAs = repository.identity()
        text = ""
        _ui.value = CommentsUiState(videoId = videoId, title = s.title, status = CommentsStatus.LOADING)
        viewModelScope.launch {
            try {
                val page = repository.comments(videoId)
                if (g != gen) return@launch
                _ui.update { applyPage(it, page).copy(read = page.read) }
            } catch (e: CommentsException) {
                if (g != gen) return@launch
                readFailed(e) { _ui.update { it.copy(status = CommentsStatus.ERROR) } }
            }
        }
    }

    private fun applyPage(
        s: CommentsUiState,
        page: CommentsPage,
    ) = s.copy(
        status = CommentsStatus.READY,
        state = page.state,
        header = page.header ?: s.header,
        threads = page.threads.distinctBy { it.comment.id }.map(::view),
        continuation = page.continuation,
        loadingMore = false,
        moreError = false,
        acting = emptySet(),
    )

    private fun view(t: CommentThread) = ThreadView(t.comment, t.replies, t.repliesToken)

    /** A read failed: the reload screen when the sign-in changed, else [other] and a toast. */
    private fun readFailed(
        e: CommentsException,
        other: () -> Unit,
    ) {
        if (e.kind == Kind.ACCOUNT_CHANGED) {
            _ui.update { it.copy(status = CommentsStatus.RELOAD) }
        } else {
            other()
            toast(Res.string.could_not_load_comments)
        }
    }

    /** The next page of top-level comments. An empty page is the end of the list. */
    fun loadMore() {
        val s = _ui.value
        val token = s.continuation ?: return
        if (s.loadingMore || s.status != CommentsStatus.READY) return
        val g = gen
        _ui.update { it.copy(loadingMore = true, moreError = false) }
        viewModelScope.launch {
            try {
                val page = repository.more(token, s.read)
                if (g != gen || _ui.value.continuation != token) return@launch
                _ui.update { cur ->
                    val seen = cur.threads.mapTo(HashSet()) { it.comment.id }
                    cur.copy(
                        threads = cur.threads + page.threads.filter { seen.add(it.comment.id) }.map(::view),
                        continuation = page.continuation.takeIf { page.threads.isNotEmpty() },
                        loadingMore = false,
                    )
                }
            } catch (e: CommentsException) {
                if (g != gen) return@launch
                // Stop loading by itself and offer a retry: a visible end of list would spin otherwise.
                _ui.update { it.copy(loadingMore = false) }
                readFailed(e) { _ui.update { it.copy(moreError = true) } }
            }
        }
    }

    /** The comments in the other order: the header's sort entries carry their own tokens. */
    fun setSort(key: CommentSortKey) {
        val s = _ui.value
        val sort = s.header?.sorts?.firstOrNull { it.key == key } ?: return
        // Never while a write is out: its answer would land on a list that is being replaced.
        if (sort.selected || s.status == CommentsStatus.LOADING || s.sending) return
        val g = ++gen
        _ui.update {
            it.copy(
                status = CommentsStatus.LOADING,
                threads = emptyList(),
                continuation = null,
                loadingMore = false,
                moreError = false,
                acting = emptySet(),
                header = it.header?.copy(sorts = it.header.sorts.map { o -> o.copy(selected = o.key == key) }),
            )
        }
        viewModelScope.launch {
            try {
                val page = repository.more(sort.token, s.read)
                if (g != gen) return@launch
                _ui.update { cur ->
                    // An answer without a header keeps the old entries, so the selection was flipped above.
                    applyPage(cur, page)
                }
            } catch (e: CommentsException) {
                if (g != gen) return@launch
                // The old order is still the truth. Only the list goes back: the composer and deletes
                // moved on meanwhile, and the reads and votes it had out were dropped with ++gen.
                readFailed(e) {
                    _ui.update {
                        it.copy(
                            status = s.status,
                            state = s.state,
                            header = s.header,
                            threads = s.threads.map { v -> v.copy(loading = false) },
                            continuation = s.continuation,
                        )
                    }
                }
            }
        }
    }

    /** Show or hide a thread's replies, fetching the first page the first time. */
    fun toggleReplies(id: String) {
        val v = _ui.value.threads.firstOrNull { it.comment.id == id } ?: return
        updateThread(id) { it.copy(open = !it.open) }
        if (!v.open && v.replies.isEmpty() && v.repliesToken != null) loadMoreReplies(id)
    }

    /** The next page of a thread's replies. */
    fun loadMoreReplies(id: String) {
        val s = _ui.value
        val v = s.threads.firstOrNull { it.comment.id == id } ?: return
        val token = v.repliesToken ?: return
        if (v.loading) return
        val g = gen
        updateThread(id) { it.copy(loading = true, error = false) }
        viewModelScope.launch {
            try {
                val page = repository.replies(token, s.read)
                if (g != gen) return@launch
                updateThread(id) { cur ->
                    if (cur.repliesToken != token) return@updateThread cur
                    val seen = cur.replies.mapTo(HashSet()) { it.id }
                    // An empty page ends the replies, whatever token it carries.
                    cur.copy(
                        replies = cur.replies + page.replies.filter { seen.add(it.id) },
                        repliesToken = page.continuation.takeIf { page.replies.isNotEmpty() },
                        loading = false,
                    )
                }
            } catch (e: CommentsException) {
                if (g != gen) return@launch
                updateThread(id) { it.copy(loading = false) }
                readFailed(e) { updateThread(id) { it.copy(error = true) } }
            }
        }
    }

    private fun updateThread(
        id: String,
        change: (ThreadView) -> ThreadView,
    ) = _ui.update { s -> s.copy(threads = s.threads.map { if (it.comment.id == id) change(it) else it }) }

    /** Change one comment wherever it is on screen, as a thread or a reply. */
    private fun updateComment(
        id: String,
        change: (Comment) -> Comment,
    ) = _ui.update { s ->
        s.copy(
            threads =
                s.threads.map { v ->
                    v.copy(
                        comment = if (v.comment.id == id) change(v.comment) else v.comment,
                        replies = v.replies.map { if (it.id == id) change(it) else it },
                    )
                },
        )
    }

    // --- the viewer's vote ----------------------------------------------------------------------

    /**
     * Like, unlike, dislike or undislike: the vote changes at once and a failure puts it back. One
     * request per comment at a time; the buttons wait meanwhile.
     */
    fun act(
        comment: Comment,
        action: CommentAction,
    ) {
        val s = _ui.value
        if (comment.id in s.acting || action !in comment.actions) return
        val g = gen
        _ui.update { it.copy(acting = it.acting + comment.id) }
        updateComment(comment.id) { it.copy(vote = action.resultingVote) }
        viewModelScope.launch {
            try {
                repository.act(comment, action, s.read)
            } catch (e: CommentsException) {
                if (g != gen) return@launch
                when (e.kind) {
                    Kind.ACCOUNT_CHANGED -> _ui.update { it.copy(status = CommentsStatus.RELOAD) }
                    Kind.GONE -> dropGone(comment.id)
                    else -> {
                        updateComment(comment.id) { it.copy(vote = comment.vote) }
                        toast(if (e.kind == Kind.REJECTED) Res.string.comment_action_rejected else Res.string.comment_action_failed)
                    }
                }
            } finally {
                if (g == gen) _ui.update { it.copy(acting = it.acting - comment.id) }
            }
        }
    }

    // --- writing --------------------------------------------------------------------------------
    //
    // A post, reply or edit waits for its answer and keeps its text on failure; a delete hides the
    // row at once and puts it back on failure. Nothing reloads after a write: reads lag behind writes.

    fun startReply(comment: Comment) {
        if (_ui.value.sending) return
        // From an edit the box held the old text, which is not a reply.
        if (_ui.value.target is DraftTarget.Edit) text = ""
        _ui.update { it.copy(target = DraftTarget.Reply(comment)) }
    }

    fun startEdit(comment: Comment) {
        if (_ui.value.sending) return
        text = comment.editText ?: comment.text
        _ui.update { it.copy(target = DraftTarget.Edit(comment)) }
    }

    /** Back to a new comment. An edit's text goes with it; a reply's stays for the new comment. */
    fun stopTarget() {
        if (_ui.value.sending) return
        if (_ui.value.target is DraftTarget.Edit) text = ""
        _ui.update { it.copy(target = DraftTarget.New) }
    }

    /** Send what is in the composer, to where it is aimed. */
    fun send() {
        val s = _ui.value
        val body = text.trim()
        if (body.isEmpty() || s.sending || s.status != CommentsStatus.READY) return
        val sess = session
        _ui.update { it.copy(sending = true) }
        viewModelScope.launch {
            try {
                when (val target = s.target) {
                    DraftTarget.New -> {
                        val composer = s.header?.composer ?: return@launch
                        val posted = repository.post(composer, body, s.read)
                        if (sess != session) return@launch
                        text = ""
                        if (posted == null) return@launch toast(Res.string.comment_posted)
                        // A read since may have carried it already.
                        _ui.update {
                            it.copy(
                                threads = if (it.threads.any { v -> v.comment.id == posted.comment.id }) it.threads else listOf(view(posted)) + it.threads,
                                state = CommentsState.OK,
                            )
                        }
                    }
                    is DraftTarget.Reply -> {
                        val posted = repository.reply(target.comment, body, s.read)
                        if (sess != session) return@launch
                        text = ""
                        _ui.update { it.copy(target = DraftTarget.New) }
                        if (posted == null) return@launch toast(Res.string.comment_posted)
                        // Under its thread, open.
                        _ui.update { cur ->
                            cur.copy(
                                threads =
                                    cur.threads.map { v ->
                                        if (v.comment.id != target.comment.id && v.replies.none { it.id == target.comment.id }) return@map v
                                        v.copy(replies = if (v.replies.any { it.id == posted.id }) v.replies else v.replies + posted, open = true)
                                    },
                            )
                        }
                    }
                    is DraftTarget.Edit -> {
                        repository.edit(target.comment, body, s.read)
                        if (sess != session) return@launch
                        // The text YouTube took is the text that was sent.
                        updateComment(target.comment.id) { it.copy(text = body, editText = body) }
                        text = ""
                        _ui.update { it.copy(target = DraftTarget.New) }
                    }
                }
            } catch (e: CommentsException) {
                if (sess != session) return@launch
                when (e.kind) {
                    Kind.ACCOUNT_CHANGED -> _ui.update { it.copy(status = CommentsStatus.RELOAD) }
                    Kind.GONE -> (s.target as? DraftTarget.Reply ?: s.target as? DraftTarget.Edit)?.let { dropGone(targetId(it)) }
                    Kind.UNCERTAIN -> toast(Res.string.comment_write_unconfirmed)
                    Kind.REJECTED -> toast(Res.string.comment_write_rejected)
                    else -> toast(Res.string.comment_write_failed)
                }
            } finally {
                if (sess == session) _ui.update { it.copy(sending = false) }
            }
        }
    }

    private fun targetId(t: DraftTarget) =
        when (t) {
            is DraftTarget.Reply -> t.comment.id
            is DraftTarget.Edit -> t.comment.id
            DraftTarget.New -> ""
        }

    fun requestDelete(comment: Comment) = _ui.update { it.copy(confirmDelete = comment) }

    fun cancelDelete() = _ui.update { it.copy(confirmDelete = null) }

    /** Confirmed: hide the row, send the delete, and put the row back if it fails. */
    fun confirmDelete() {
        val s = _ui.value
        val comment = s.confirmDelete ?: return
        val sess = session
        _ui.update { it.copy(confirmDelete = null, hidden = it.hidden + comment.id) }
        if (targetId(s.target) == comment.id) stopTarget()
        viewModelScope.launch {
            try {
                repository.delete(comment, s.read)
                if (sess == session) removeComment(comment.id)
            } catch (e: CommentsException) {
                if (sess != session) return@launch
                _ui.update { it.copy(hidden = it.hidden - comment.id) }
                if (e.kind == Kind.ACCOUNT_CHANGED) _ui.update { it.copy(status = CommentsStatus.RELOAD) } else toast(Res.string.comment_delete_failed)
            }
        }
    }

    /** YouTube says the comment is gone: drop it, and the composer if it was aimed at it. */
    private fun dropGone(id: String) {
        removeComment(id)
        if (targetId(_ui.value.target) == id) {
            text = ""
            _ui.update { it.copy(target = DraftTarget.New) }
        }
        toast(Res.string.comment_gone)
    }

    /** Take a comment (and a top-level one's loaded replies) off the screen. */
    private fun removeComment(id: String) =
        _ui.update { s ->
            s.copy(
                hidden = s.hidden + id,
                threads = s.threads.filter { it.comment.id != id }.map { v -> v.copy(replies = v.replies.filter { it.id != id }) },
            )
        }

    private fun toast(message: StringResource) = makeToast(getString(message))
}
