package com.simohypers.limusic.ui.component.comments

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.simohypers.limusic.domain.data.model.comments.Comment
import com.simohypers.limusic.domain.data.model.comments.CommentAction
import com.simohypers.limusic.domain.data.model.comments.CommentAuthor
import com.simohypers.limusic.domain.data.model.comments.CommentSortKey
import com.simohypers.limusic.domain.data.model.comments.CommentsState
import com.simohypers.limusic.domain.data.model.comments.Vote
import com.simohypers.limusic.ui.component.LimusicLoader
import com.simohypers.limusic.ui.component.SettingSheet
import com.simohypers.limusic.ui.component.SurfaceDarkColors
import com.simohypers.limusic.ui.component.rememberSurfaceDarkColors
import com.simohypers.limusic.ui.icon.Close
import com.simohypers.limusic.ui.icon.Comment
import com.simohypers.limusic.ui.icon.Delete
import com.simohypers.limusic.ui.icon.Edit
import com.simohypers.limusic.ui.icon.Favorite
import com.simohypers.limusic.ui.icon.KeyboardArrowDown
import com.simohypers.limusic.ui.icon.LimusicIcons
import com.simohypers.limusic.ui.icon.TrendingUp
import com.simohypers.limusic.ui.icon.Update
import com.simohypers.limusic.ui.icon.MoreVert
import com.simohypers.limusic.ui.icon.PushPin
import com.simohypers.limusic.ui.icon.Send
import com.simohypers.limusic.ui.icon.ThumbDown
import com.simohypers.limusic.ui.icon.ThumbDownOutlined
import com.simohypers.limusic.ui.icon.ThumbUpFilled
import com.simohypers.limusic.ui.icon.ThumbUpOutlined
import com.simohypers.limusic.ui.icon.Verified
import com.simohypers.limusic.ui.theme.AppThemeContent
import com.simohypers.limusic.ui.theme.rounded
import com.simohypers.limusic.ui.theme.typo
import com.simohypers.limusic.viewModel.CommentsStatus
import com.simohypers.limusic.viewModel.CommentsUiState
import com.simohypers.limusic.viewModel.CommentsViewModel
import com.simohypers.limusic.viewModel.DraftTarget
import com.simohypers.limusic.viewModel.ThreadView
import com.simohypers.limusic.viewModel.YouTubeAccounts
import limusic.composeapp.generated.resources.Res
import limusic.composeapp.generated.resources.cancel
import limusic.composeapp.generated.resources.comments
import limusic.composeapp.generated.resources.comments_add_placeholder
import limusic.composeapp.generated.resources.comments_artist
import limusic.composeapp.generated.resources.comments_creator
import limusic.composeapp.generated.resources.comments_delete_desc
import limusic.composeapp.generated.resources.comments_delete_title
import limusic.composeapp.generated.resources.comments_disabled
import limusic.composeapp.generated.resources.comments_dislike
import limusic.composeapp.generated.resources.comments_edit
import limusic.composeapp.generated.resources.comments_editing
import limusic.composeapp.generated.resources.comments_empty
import limusic.composeapp.generated.resources.comments_empty_signed_in
import limusic.composeapp.generated.resources.comments_follow_current
import limusic.composeapp.generated.resources.comments_hearted
import limusic.composeapp.generated.resources.comments_held
import limusic.composeapp.generated.resources.comments_hide_replies
import limusic.composeapp.generated.resources.comments_like
import limusic.composeapp.generated.resources.comments_load_failed
import limusic.composeapp.generated.resources.comments_load_more
import limusic.composeapp.generated.resources.comments_more
import limusic.composeapp.generated.resources.comments_pinned
import limusic.composeapp.generated.resources.comments_read_more
import limusic.composeapp.generated.resources.comments_reload_needed
import limusic.composeapp.generated.resources.comments_remove_dislike
import limusic.composeapp.generated.resources.comments_remove_like
import limusic.composeapp.generated.resources.comments_replies
import limusic.composeapp.generated.resources.comments_replies_one
import limusic.composeapp.generated.resources.comments_reply
import limusic.composeapp.generated.resources.comments_reply_placeholder
import limusic.composeapp.generated.resources.comments_replying_to
import limusic.composeapp.generated.resources.comments_send
import limusic.composeapp.generated.resources.comments_show_less
import limusic.composeapp.generated.resources.comments_show_more_replies
import limusic.composeapp.generated.resources.comments_show_replies
import limusic.composeapp.generated.resources.comments_sort_newest
import limusic.composeapp.generated.resources.comments_sort_top
import limusic.composeapp.generated.resources.comments_stop
import limusic.composeapp.generated.resources.comments_verified
import limusic.composeapp.generated.resources.delete
import limusic.composeapp.generated.resources.reload
import limusic.composeapp.generated.resources.retry
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

// Side room for a thread's avatar column and a reply's indent under it.
private val EDGE = 16.dp
private val AVATAR = 36.dp
private val REPLY_AVATAR = 24.dp
private val REPLY_INDENT = EDGE + AVATAR + 12.dp

/**
 * The comments on the track playing (desktop's comments panel), in a tall sheet over the player:
 * Top / Newest, replies under their thread, votes, timecodes that seek, and, signed in, one composer
 * at the foot aimed at the track, a comment to reply to, or one of the viewer's own to edit. While
 * something is typed the sheet stays on the track it was written for. [onSeek] takes seconds.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentsSheet(
    videoId: String,
    title: String,
    durationMs: Long,
    onSeek: (Int) -> Unit,
    onDismiss: () -> Unit,
    viewModel: CommentsViewModel = koinInject(),
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val composing = viewModel.text.isNotBlank() || ui.sending
    // Again once the draft empties: then the sheet follows the track playing.
    LaunchedEffect(videoId, composing) { viewModel.follow(videoId, title) }

    AppThemeContent {
        val colors = rememberSurfaceDarkColors()
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.container,
            contentColor = colors.content,
            shape = rounded(topStart = 20.dp, topEnd = 20.dp),
            dragHandle = {
                Box(Modifier.padding(top = 8.dp, bottom = 4.dp).width(36.dp).height(4.dp).clip(CircleShape).background(colors.handle))
            },
            scrimColor = Color.Black.copy(alpha = .5f),
            contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.92f)
                    .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars).only(WindowInsetsSides.Bottom)),
            ) {
                Header(ui, colors, onSort = viewModel::setSort)
                AnimatedVisibility(ui.held) {
                    HeldBanner(ui.title, colors, enabled = !ui.sending) { viewModel.follow(videoId, title, force = true) }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    // A timecode only jumps on the track playing, and only if it fits in it.
                    val maxSecs = if (ui.videoId == videoId) (durationMs / 1000).toInt() else -1
                    Body(ui, viewModel, colors, maxSecs, onSeek)
                }
                val composer = ui.header?.composer
                if (composer != null && (ui.status == CommentsStatus.READY || ui.status == CommentsStatus.LOADING)) {
                    ComposerBar(ui, viewModel, colors, composer.placeholder)
                }
            }
        }
        ui.confirmDelete?.let {
            SettingSheet(title = stringResource(Res.string.comments_delete_title), onDismiss = viewModel::cancelDelete) { sheet ->
                Text(stringResource(Res.string.comments_delete_desc), style = typo().bodySmall, color = sheet.subtitle)
                Button(
                    onClick = viewModel::confirmDelete,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(Res.string.delete)) }
            }
        }
    }
}

/** "Comments 1.2K" and the Top / Newest switch. */
@Composable
private fun Header(
    ui: CommentsUiState,
    colors: SurfaceDarkColors,
    onSort: (CommentSortKey) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 4.dp, bottom = 10.dp).heightIn(min = 36.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Weighted so the switch is measured first: at large font sizes the title gives way, not "Newest".
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(Res.string.comments),
                style = typo().titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            ui.header?.countText?.let {
                Text(it, style = typo().titleMedium, color = colors.subtitle, maxLines = 1, modifier = Modifier.padding(start = 8.dp, end = 8.dp))
            }
        }
        val sorts = ui.header?.sorts.orEmpty()
        if (sorts.size == 2) {
            Row(Modifier.clip(CircleShape).background(colors.content.copy(alpha = .07f)).padding(3.dp)) {
                sorts.forEach { sort ->
                    val bg by animateColorAsState(if (sort.selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent, label = "sort")
                    val fg = if (sort.selected) MaterialTheme.colorScheme.onSecondaryContainer else colors.subtitle
                    val top = sort.key == CommentSortKey.TOP
                    Row(
                        Modifier
                            .clip(CircleShape)
                            .background(bg)
                            .clickable(role = Role.Tab) { onSort(sort.key) }
                            .padding(start = 10.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(if (top) LimusicIcons.TrendingUp else LimusicIcons.Update, null, tint = fg, modifier = Modifier.size(16.dp))
                        Text(
                            stringResource(if (top) Res.string.comments_sort_top else Res.string.comments_sort_newest),
                            style = typo().labelLarge,
                            fontWeight = if (sort.selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = fg,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

/** Shown while a draft holds the sheet on a track that is no longer playing. */
@Composable
private fun HeldBanner(
    title: String,
    colors: SurfaceDarkColors,
    enabled: Boolean,
    onFollow: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(rounded(12.dp)).background(colors.content.copy(alpha = .06f)).padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(Res.string.comments_held, title),
            style = typo().bodySmall,
            color = colors.subtitle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            stringResource(Res.string.comments_follow_current),
            style = typo().labelLarge,
            color = MaterialTheme.colorScheme.primary.copy(alpha = if (enabled) 1f else .4f),
            modifier = Modifier.clickable(enabled = enabled, onClick = onFollow).padding(horizontal = 14.dp, vertical = 12.dp),
        )
    }
}

@Composable
private fun Body(
    ui: CommentsUiState,
    viewModel: CommentsViewModel,
    colors: SurfaceDarkColors,
    maxSecs: Int,
    onSeek: (Int) -> Unit,
) {
    val videoId = ui.videoId
    when {
        ui.status == CommentsStatus.IDLE || ui.status == CommentsStatus.LOADING -> Skeletons(colors)
        ui.status == CommentsStatus.RELOAD ->
            Message(stringResource(Res.string.comments_reload_needed), colors, stringResource(Res.string.reload)) { videoId?.let { viewModel.load(it, force = true) } }
        ui.status == CommentsStatus.ERROR ->
            Message(stringResource(Res.string.comments_load_failed), colors, stringResource(Res.string.retry)) { videoId?.let { viewModel.load(it, force = true) } }
        ui.state == CommentsState.DISABLED -> Message(stringResource(Res.string.comments_disabled), colors)
        ui.threads.none { it.comment.id !in ui.hidden } ->
            Message(stringResource(if (ui.header?.composer != null) Res.string.comments_empty_signed_in else Res.string.comments_empty), colors)
        else -> CommentList(ui, viewModel, colors, maxSecs, onSeek)
    }
}

@Composable
private fun CommentList(
    ui: CommentsUiState,
    viewModel: CommentsViewModel,
    colors: SurfaceDarkColors,
    maxSecs: Int,
    onSeek: (Int) -> Unit,
) {
    val targetId =
        when (val t = ui.target) {
            is DraftTarget.Reply -> t.comment.id
            is DraftTarget.Edit -> t.comment.id
            DraftTarget.New -> null
        }
    // A new comment of one's own lands on top: show it.
    val state = rememberLazyListState()
    val first = ui.threads.firstOrNull()?.comment?.id
    LaunchedEffect(first) { if (state.firstVisibleItemIndex <= 1) state.animateScrollToItem(0) }
    val row = @Composable { c: Comment, reply: Boolean ->
        CommentRow(
            comment = c,
            reply = reply,
            colors = colors,
            acting = c.id in ui.acting,
            targeted = c.id == targetId,
            canWrite = !ui.sending,
            maxSecs = maxSecs,
            onSeek = onSeek,
            onVote = { viewModel.act(c, it) },
            onReply = { viewModel.startReply(c) },
            onEdit = { viewModel.startEdit(c) },
            onDelete = { viewModel.requestDelete(c) },
        )
    }
    LazyColumn(state = state, contentPadding = PaddingValues(bottom = 16.dp), modifier = Modifier.fillMaxSize()) {
        items(ui.threads.filter { it.comment.id !in ui.hidden }, key = { it.comment.id }) { v ->
            Column {
                row(v.comment, false)
                Replies(v, ui.hidden, colors, onToggle = { viewModel.toggleReplies(v.comment.id) }, onMore = { viewModel.loadMoreReplies(v.comment.id) }) {
                    row(it, true)
                }
            }
        }
        item(key = "foot") {
            Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                when {
                    ui.loadingMore -> LimusicLoader(Modifier.size(28.dp))
                    ui.moreError -> FilledTonalButton(onClick = viewModel::loadMore) { Text(stringResource(Res.string.comments_load_more)) }
                    // Composed as it nears the screen; again after each page, since one that stays in view never leaves it.
                    ui.continuation != null -> LaunchedEffect(ui.threads.size) { viewModel.loadMore() }
                }
            }
        }
    }
}

/** A thread's "12 replies" switch and, open, its replies and the way to more. */
@Composable
private fun Replies(
    v: ThreadView,
    hidden: Set<String>,
    colors: SurfaceDarkColors,
    onToggle: () -> Unit,
    onMore: () -> Unit,
    row: @Composable (Comment) -> Unit,
) {
    if (v.replies.isEmpty() && v.repliesToken == null) return
    val primary = MaterialTheme.colorScheme.primary
    val turn by animateFloatAsState(if (v.open) 180f else 0f, label = "replies")
    val count = v.comment.replyCount
    Row(
        Modifier.padding(start = REPLY_INDENT - 10.dp, top = 2.dp).clip(CircleShape).clickable(onClick = onToggle).padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(LimusicIcons.KeyboardArrowDown, contentDescription = null, tint = primary, modifier = Modifier.size(20.dp).rotate(turn))
        Spacer(Modifier.width(4.dp))
        Text(
            when {
                v.open -> stringResource(Res.string.comments_hide_replies)
                count == null -> stringResource(Res.string.comments_show_replies)
                count == "1" -> stringResource(Res.string.comments_replies_one)
                else -> stringResource(Res.string.comments_replies, count)
            },
            style = typo().labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = primary,
        )
    }
    AnimatedVisibility(v.open, enter = expandVertically(tween(220)) + fadeIn(tween(220)), exit = shrinkVertically(tween(180)) + fadeOut(tween(120))) {
        Column {
            v.replies.filter { it.id !in hidden }.forEach { row(it) }
            Box(Modifier.padding(start = REPLY_INDENT - 4.dp)) {
                when {
                    v.loading -> LimusicLoader(Modifier.padding(8.dp).size(22.dp))
                    v.error -> TextLink(stringResource(Res.string.retry), primary, onMore)
                    v.repliesToken != null -> TextLink(stringResource(Res.string.comments_show_more_replies), primary, onMore)
                }
            }
        }
    }
}

@Composable
private fun TextLink(
    text: String,
    color: Color,
    onClick: () -> Unit,
) = Text(
    text,
    style = typo().labelLarge,
    fontWeight = FontWeight.SemiBold,
    color = color,
    modifier = Modifier.clip(CircleShape).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 8.dp),
)

/**
 * One comment. Its text is someone else's: shown as text, a link in it just characters, except a
 * timecode, which jumps the track. Long text folds to five lines with Read more.
 */
@Composable
private fun CommentRow(
    comment: Comment,
    reply: Boolean,
    colors: SurfaceDarkColors,
    acting: Boolean,
    targeted: Boolean,
    canWrite: Boolean,
    maxSecs: Int,
    onSeek: (Int) -> Unit,
    onVote: (CommentAction) -> Unit,
    onReply: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val highlight by animateColorAsState(if (targeted) MaterialTheme.colorScheme.primary.copy(alpha = .08f) else Color.Transparent, label = "target")
    Row(
        Modifier
            .fillMaxWidth()
            .background(highlight)
            .padding(start = if (reply) REPLY_INDENT else EDGE, end = 4.dp, top = 12.dp),
    ) {
        Avatar(comment.author, if (reply) REPLY_AVATAR else AVATAR, colors)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            if (comment.pinned) {
                Row(Modifier.padding(bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(LimusicIcons.PushPin, contentDescription = null, tint = colors.subtitle, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(Res.string.comments_pinned), style = typo().labelSmall, color = colors.subtitle)
                }
            }
            AuthorLine(comment, colors)
            CommentText(comment.text, colors, maxSecs, onSeek)
            ActionRow(comment, colors, acting, canWrite, onVote, onReply, onEdit, onDelete)
        }
    }
}

@Composable
private fun Avatar(
    author: CommentAuthor,
    size: Dp,
    colors: SurfaceDarkColors,
) {
    Box(Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
        Text(
            author.name.removePrefix("@").take(1).uppercase(),
            style = if (size < AVATAR) typo().labelSmall else typo().labelLarge,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        author.avatar?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
    }
}

/** "@name ✓ [Artist] · 3 years ago". */
@Composable
private fun AuthorLine(
    comment: Comment,
    colors: SurfaceDarkColors,
) {
    val author = comment.author
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            author.name,
            style = typo().labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = colors.content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (author.verified) {
            val verified = stringResource(Res.string.comments_verified)
            Icon(
                LimusicIcons.Verified,
                contentDescription = verified,
                tint = colors.subtitle,
                modifier = Modifier.padding(start = 4.dp).size(13.dp),
            )
        }
        if (author.isCreator) Badge(stringResource(Res.string.comments_creator), colors)
        if (author.isArtist) Badge(stringResource(Res.string.comments_artist), colors)
        comment.published?.let {
            Text(" · $it", style = typo().labelSmall, color = colors.subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Badge(
    text: String,
    colors: SurfaceDarkColors,
) = Text(
    text,
    style = typo().labelSmall,
    color = colors.subtitle,
    maxLines = 1,
    modifier = Modifier.padding(start = 6.dp).clip(rounded(4.dp)).background(colors.content.copy(alpha = .08f)).padding(horizontal = 5.dp, vertical = 1.dp),
)

@Composable
private fun CommentText(
    text: String,
    colors: SurfaceDarkColors,
    maxSecs: Int,
    onSeek: (Int) -> Unit,
) {
    var expanded by rememberSaveable(text) { mutableStateOf(false) }
    var folds by remember(text) { mutableStateOf(false) }
    val seek by rememberUpdatedState(onSeek)
    val link = MaterialTheme.colorScheme.primary
    val annotated =
        remember(text, maxSecs, link) {
            val spans = if (maxSecs < 0) listOf(TimeSpan(text)) else splitTimecodes(text, maxSecs)
            buildAnnotatedString {
                spans.forEach { span ->
                    val secs = span.secs
                    if (secs == null) {
                        append(span.text)
                    } else {
                        withLink(LinkAnnotation.Clickable("t$secs", TextLinkStyles(SpanStyle(color = link, fontWeight = FontWeight.Medium))) { seek(secs) }) {
                            append(span.text)
                        }
                    }
                }
            }
        }
    Text(
        annotated,
        style = typo().bodyMedium,
        color = colors.content,
        maxLines = if (expanded) Int.MAX_VALUE else 5,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { if (!expanded) folds = it.hasVisualOverflow },
        modifier = Modifier.padding(top = 2.dp, end = 12.dp),
    )
    if (folds || expanded) {
        Text(
            stringResource(if (expanded) Res.string.comments_show_less else Res.string.comments_read_more),
            style = typo().labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = colors.subtitle,
            modifier = Modifier.clickable { expanded = !expanded }.padding(vertical = 4.dp),
        )
    }
}

/**
 * Like with its count, dislike, Reply, the creator's heart, and an own comment's ⋮. Signed out, or
 * with no vote to offer, the count shows on its own.
 */
@Composable
private fun ActionRow(
    comment: Comment,
    colors: SurfaceDarkColors,
    acting: Boolean,
    canWrite: Boolean,
    onVote: (CommentAction) -> Unit,
    onReply: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val liked = comment.vote == Vote.LIKED
    val disliked = comment.vote == Vote.DISLIKED
    val likeAction = if (liked) CommentAction.UNLIKE else CommentAction.LIKE
    val dislikeAction = if (disliked) CommentAction.UNDISLIKE else CommentAction.DISLIKE
    Row(Modifier.offset(x = (-8).dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        if (comment.actions.isNotEmpty()) {
            VoteButton(
                icon = if (liked) LimusicIcons.ThumbUpFilled else LimusicIcons.ThumbUpOutlined,
                on = liked,
                label = comment.shownLikes,
                description = stringResource(if (liked) Res.string.comments_remove_like else Res.string.comments_like),
                enabled = !acting && likeAction in comment.actions,
                colors = colors,
            ) { onVote(likeAction) }
            VoteButton(
                icon = if (disliked) LimusicIcons.ThumbDown else LimusicIcons.ThumbDownOutlined,
                on = disliked,
                label = null,
                description = stringResource(if (disliked) Res.string.comments_remove_dislike else Res.string.comments_dislike),
                enabled = !acting && dislikeAction in comment.actions,
                colors = colors,
            ) { onVote(dislikeAction) }
        } else {
            comment.shownLikes?.let {
                Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(LimusicIcons.ThumbUpOutlined, contentDescription = null, tint = colors.subtitle, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(it, style = typo().labelMedium, color = colors.subtitle)
                }
            }
        }
        if (comment.reply != null) {
            Text(
                stringResource(Res.string.comments_reply),
                style = typo().labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.subtitle.copy(alpha = if (canWrite) 1f else .5f),
                modifier = Modifier.clip(CircleShape).clickable(enabled = canWrite, onClick = onReply).padding(horizontal = 10.dp, vertical = 10.dp),
            )
        }
        if (comment.hearted) {
            val hearted = stringResource(Res.string.comments_hearted)
            Icon(LimusicIcons.Favorite, contentDescription = hearted, tint = primary, modifier = Modifier.padding(horizontal = 8.dp).size(15.dp))
        }
        Spacer(Modifier.weight(1f))
        if (comment.edit != null || comment.delete != null) {
            var open by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { open = true }, enabled = canWrite, modifier = Modifier.size(40.dp)) {
                    Icon(LimusicIcons.MoreVert, contentDescription = stringResource(Res.string.comments_more), tint = colors.subtitle, modifier = Modifier.size(18.dp))
                }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }, shape = rounded(12.dp)) {
                    if (comment.edit != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(Res.string.comments_edit)) },
                            leadingIcon = { Icon(LimusicIcons.Edit, contentDescription = null, modifier = Modifier.size(20.dp)) },
                            onClick = {
                                open = false
                                onEdit()
                            },
                        )
                    }
                    if (comment.delete != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(Res.string.delete), color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Icon(LimusicIcons.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp)) },
                            onClick = {
                                open = false
                                onDelete()
                            },
                        )
                    }
                }
            }
        }
    }
}

/** A thumb that fills in when it is the vote, with a small pop as it does. */
@Composable
private fun VoteButton(
    icon: ImageVector,
    on: Boolean,
    label: String?,
    description: String,
    enabled: Boolean,
    colors: SurfaceDarkColors,
    onClick: () -> Unit,
) {
    val tint = if (on) MaterialTheme.colorScheme.primary else colors.subtitle
    val pop = remember { Animatable(1f) }
    var was by remember { mutableStateOf(on) }
    LaunchedEffect(on) {
        if (on && !was) {
            pop.snapTo(.6f)
            pop.animateTo(1f, spring(dampingRatio = .35f, stiffness = 500f))
        }
        was = on
    }
    Row(
        Modifier
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(17.dp).graphicsLayer(scaleX = pop.value, scaleY = pop.value))
        label?.let {
            Spacer(Modifier.width(6.dp))
            Text(it, style = typo().labelMedium, color = if (on) tint else colors.subtitle)
        }
    }
}

/** The one text box: a new comment, a reply ("Replying to @name" above it) or an edit. */
@Composable
private fun ComposerBar(
    ui: CommentsUiState,
    viewModel: CommentsViewModel,
    colors: SurfaceDarkColors,
    placeholder: String?,
) {
    val accounts = koinInject<YouTubeAccounts>()
    val account by accounts.active.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val target = ui.target
    LaunchedEffect(target) {
        if (target != DraftTarget.New) {
            focus.requestFocus()
            keyboard?.show()
        }
    }
    val canSend = viewModel.text.isNotBlank() && !ui.sending && ui.status == CommentsStatus.READY
    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider(color = colors.content.copy(alpha = .08f))
        AnimatedVisibility(target != DraftTarget.New) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when (target) {
                        is DraftTarget.Reply -> stringResource(Res.string.comments_replying_to, target.comment.author.name)
                        is DraftTarget.Edit -> stringResource(Res.string.comments_editing)
                        DraftTarget.New -> ""
                    },
                    style = typo().labelMedium,
                    color = colors.subtitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = viewModel::stopTarget, enabled = !ui.sending, modifier = Modifier.size(36.dp)) {
                    Icon(LimusicIcons.Close, contentDescription = stringResource(Res.string.comments_stop), tint = colors.subtitle, modifier = Modifier.size(18.dp))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = EDGE, end = 10.dp, top = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.Bottom) {
            // Who is writing, beside the box; none for an edit, which is already theirs.
            if (target !is DraftTarget.Edit) {
                Box(Modifier.padding(bottom = 4.dp)) {
                    Avatar(CommentAuthor(account?.name.orEmpty(), null, account?.thumbnailUrl?.ifEmpty { null }, false, false, false), 32.dp, colors)
                }
                Spacer(Modifier.width(10.dp))
            }
            BasicTextField(
                value = viewModel.text,
                onValueChange = { viewModel.text = it },
                enabled = !ui.sending,
                textStyle = typo().bodyMedium.copy(color = colors.content),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                maxLines = 6,
                modifier = Modifier.weight(1f).focusRequester(focus),
                decorationBox = { field ->
                    Box(
                        Modifier.clip(RoundedCornerShape(20.dp)).background(colors.content.copy(alpha = .07f)).heightIn(min = 40.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (viewModel.text.isEmpty()) {
                            Text(
                                when (target) {
                                    is DraftTarget.Reply -> target.comment.replyPlaceholder ?: stringResource(Res.string.comments_reply_placeholder)
                                    else -> placeholder ?: stringResource(Res.string.comments_add_placeholder)
                                },
                                style = typo().bodyMedium,
                                color = colors.subtitle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        field()
                    }
                },
            )
            Spacer(Modifier.width(6.dp))
            val fill by animateColorAsState(if (canSend || ui.sending) MaterialTheme.colorScheme.primary else colors.content.copy(alpha = .07f), label = "send")
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(fill).clickable(enabled = canSend, role = Role.Button, onClick = viewModel::send),
                contentAlignment = Alignment.Center,
            ) {
                if (ui.sending) {
                    LimusicLoader(Modifier.size(22.dp), color = MaterialTheme.colorScheme.onPrimary)
                } else {
                    Icon(
                        LimusicIcons.Send,
                        contentDescription = stringResource(Res.string.comments_send),
                        tint = if (canSend) MaterialTheme.colorScheme.onPrimary else colors.subtitle,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

/** A line of text in the middle of the list's room, with a button when there is something to do. */
@Composable
private fun Message(
    text: String,
    colors: SurfaceDarkColors,
    action: String? = null,
    onAction: () -> Unit = {},
) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(LimusicIcons.Comment, contentDescription = null, tint = colors.subtitle.copy(alpha = .6f), modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(12.dp))
        Text(text, style = typo().bodyMedium, color = colors.subtitle, textAlign = TextAlign.Center)
        if (action != null) {
            Spacer(Modifier.height(16.dp))
            FilledTonalButton(onClick = onAction) { Text(action) }
        }
        // Sits a little above the middle, where the eye is.
        Spacer(Modifier.height(64.dp))
    }
}

/** Four rows shaped like comments, breathing while the first page loads. */
@Composable
private fun Skeletons(colors: SurfaceDarkColors) {
    val alpha by rememberInfiniteTransition(label = "skeleton").animateFloat(
        .05f,
        .11f,
        infiniteRepeatable(tween(800), RepeatMode.Reverse),
        label = "skeletonAlpha",
    )
    val fill = colors.content.copy(alpha = alpha)
    Column(Modifier.fillMaxSize()) {
        repeat(5) { i ->
            Row(Modifier.padding(start = EDGE, end = 24.dp, top = 14.dp, bottom = 6.dp)) {
                Box(Modifier.size(AVATAR).clip(CircleShape).background(fill))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.fillMaxWidth(.35f).height(10.dp).clip(rounded(4.dp)).background(fill))
                    Box(Modifier.fillMaxWidth().height(12.dp).clip(rounded(4.dp)).background(fill))
                    Box(Modifier.fillMaxWidth(if (i % 2 == 0) .7f else .5f).height(12.dp).clip(rounded(4.dp)).background(fill))
                }
            }
        }
    }
}
