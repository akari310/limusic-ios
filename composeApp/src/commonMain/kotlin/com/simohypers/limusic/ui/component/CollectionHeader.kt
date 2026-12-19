package com.simohypers.limusic.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import com.simohypers.limusic.ui.icon.Close
import limusic.composeapp.generated.resources.search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.simohypers.limusic.extension.artworkScrimBrush
import com.simohypers.limusic.extension.getScreenSizeInfo
import com.simohypers.limusic.ui.icon.ArrowBackIosNew
import com.simohypers.limusic.ui.icon.Pause
import com.simohypers.limusic.ui.icon.PlayArrow
import com.simohypers.limusic.ui.icon.Shuffle
import com.simohypers.limusic.ui.icon.Check
import com.simohypers.limusic.ui.icon.DynamicShuffle
import com.simohypers.limusic.ui.icon.LimusicIcons
import com.simohypers.limusic.ui.theme.rounded
import com.simohypers.limusic.ui.theme.typo
import com.simohypers.limusic.domain.mediaservice.handler.ShuffleMode
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import limusic.composeapp.generated.resources.Res
import limusic.composeapp.generated.resources.dynamic_shuffle
import limusic.composeapp.generated.resources.dynamic_shuffle_hint
import limusic.composeapp.generated.resources.pause
import limusic.composeapp.generated.resources.play
import limusic.composeapp.generated.resources.shuffle
import limusic.composeapp.generated.resources.shuffle_hint

/**
 * The top of an album or playlist page: SimpMusic's edge-to-edge cover, fading into the page's own
 * background like desktop's art wash, with [content] (the title block) over its foot. Back floats
 * top left, [actions] (download, like, ⋮) top right.
 */
@Composable
fun CollectionHero(
    thumbnail: String?,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    placeholder: Painter = rememberHolderPainter(),
    // Drawn in place of [thumbnail], filling the hero: a list with no cover of its own makes one.
    art: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val screen = getScreenSizeInfo()
    // Half the screen, as SimpMusic had it; the floor keeps room for the title block in landscape.
    Box(Modifier.fillMaxWidth().height(max((screen.hDP / 2).dp, 320.dp))) {
        if (art != null) {
            art()
        } else {
            AsyncImage(
                model = thumbnail,
                placeholder = placeholder,
                error = placeholder,
                fallback = placeholder,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        // 70% of the cover: a short ramp is steep, and a steep ramp reads as an edge.
        Box(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.7f)
                .align(Alignment.BottomCenter)
                .background(artworkScrimBrush(MaterialTheme.colorScheme.background)),
        )
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            content = content,
        )
        Row(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PillIconButton(LimusicIcons.ArrowBackIosNew, tint = MaterialTheme.colorScheme.onSurface, onClick = onBack)
            Spacer(Modifier.weight(1f))
            actions()
        }
    }
}

/**
 * Desktop's title block: a small uppercase kicker ("ALBUM • 2024") over the big title, with a round
 * Shuffle and Play (Pause while this list plays) at the title's right. Icons only: a "Play" label
 * takes ~50dp more and wraps most titles to three lines.
 */
@Composable
fun CollectionTitle(
    kicker: String,
    title: String,
    playing: Boolean,
    // Null hides both buttons: an empty list has nothing to play.
    onPlay: (() -> Unit)?,
    onShuffle: (() -> Unit)?,
    // The mode the queue plays this page in while it's the one playing, null when it isn't.
    shuffleMode: ShuffleMode? = null,
    // Dynamic shuffle is on offer: Shuffle opens a menu of the two modes instead of [onShuffle].
    onShuffleIn: ((ShuffleMode) -> Unit)? = null,
    kickerBadge: String? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = kicker.uppercase(),
            style = typo().bodySmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (kickerBadge != null) {
            Text(
                text = kickerBadge.uppercase(),
                style = typo().labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.6.sp),
                color = MaterialTheme.colorScheme.primary,
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f))
                        .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
    }
    TitleRow(
        title = { CollectionTitleText(title) },
    ) {
        if (onPlay != null) {
            if (onShuffle != null) ShuffleButton(shuffleMode, onShuffle, onShuffleIn)
            RoundAccentButton(
                if (playing) LimusicIcons.Pause else LimusicIcons.PlayArrow,
                stringResource(if (playing) Res.string.pause else Res.string.play),
                onPlay,
            )
        }
    }
}

/** The big title with its round buttons at its right, centred on it. */
@Composable
fun TitleRow(
    title: @Composable () -> Unit,
    buttons: @Composable RowScope.() -> Unit,
) {
    Row(
        Modifier.padding(top = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f).padding(end = 4.dp)) { title() }
        buttons()
    }
}

@Composable
fun CollectionTitleText(
    title: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = title,
        style = typo().headlineLarge.copy(fontSize = 28.sp, lineHeight = 32.sp),
        color = MaterialTheme.colorScheme.onBackground,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/**
 * A playlist or album page's Shuffle. Where dynamic shuffle is on offer ([onPick]) it opens a menu
 * of Shuffle and Dynamic shuffle with the mode this page plays in ticked; elsewhere a tap is
 * [onShuffle], straight away. Lit while the queue plays this page shuffled ([mode]), with the
 * dynamic glyph while that's dynamic.
 */
@Composable
private fun ShuffleButton(
    mode: ShuffleMode?,
    onShuffle: () -> Unit,
    onPick: ((ShuffleMode) -> Unit)?,
) {
    val scheme = MaterialTheme.colorScheme
    val lit = mode == ShuffleMode.On || mode == ShuffleMode.Dynamic
    var open by remember { mutableStateOf(false) }
    Box {
        Box(
            Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(if (lit) scheme.primary.copy(alpha = 0.15f) else Color.Transparent)
                .clickable { if (onPick != null) open = true else onShuffle() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (mode == ShuffleMode.Dynamic) LimusicIcons.DynamicShuffle else LimusicIcons.Shuffle,
                stringResource(Res.string.shuffle),
                Modifier.size(26.dp),
                if (lit) scheme.primary else scheme.onSurface,
            )
        }
        if (onPick != null) {
            DropdownMenu(expanded = open, onDismissRequest = { open = false }, shape = rounded(16.dp)) {
                for ((option, icon, title, hint) in listOf(
                    ShuffleOption(ShuffleMode.On, LimusicIcons.Shuffle, Res.string.shuffle, Res.string.shuffle_hint),
                    ShuffleOption(ShuffleMode.Dynamic, LimusicIcons.DynamicShuffle, Res.string.dynamic_shuffle, Res.string.dynamic_shuffle_hint),
                )) {
                    val checked = mode == option
                    val tint = if (checked) scheme.primary else scheme.onSurface
                    DropdownMenuItem(
                        leadingIcon = { Icon(icon, null, Modifier.size(22.dp), tint) },
                        text = {
                            Column {
                                Text(stringResource(title), style = typo().titleSmall, color = tint)
                                Text(stringResource(hint), style = typo().bodySmall, color = scheme.onSurfaceVariant)
                            }
                        },
                        trailingIcon = if (checked) ({ Icon(LimusicIcons.Check, null, Modifier.size(20.dp), scheme.primary) }) else null,
                        onClick = {
                            open = false
                            onPick(option)
                        },
                        modifier = Modifier.semantics { selected = checked },
                    )
                }
            }
        }
    }
}

private data class ShuffleOption(
    val mode: ShuffleMode,
    val icon: ImageVector,
    val title: StringResource,
    val hint: StringResource,
)

/** 52dp, borderless: Shuffle beside an album's Play, Radio beside an artist's Shuffle. */
@Composable
fun RoundIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(52.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, Modifier.size(26.dp), MaterialTheme.colorScheme.onSurface)
    }
}

/** 52dp, filled with the accent: the page's main action (Play, an artist's Shuffle). */
@Composable
fun RoundAccentButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(52.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, Modifier.size(28.dp), MaterialTheme.colorScheme.onPrimary)
    }
}

/**
 * Desktop's artist line under the title: the round picture and the name (tappable when [onClick]
 * is given), then the [meta] parts ("20 songs", "1 hour, 4 minutes"), blanks left out.
 */
@Composable
fun CollectionAuthorLine(
    name: String,
    thumbnail: String?,
    meta: List<String>,
    onClick: (() -> Unit)?,
    thumbnails: List<String> = listOfNotNull(thumbnail),
) {
    val avatars = thumbnails.filter { it.isNotBlank() }.ifEmpty { listOfNotNull(thumbnail) }
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier
                    .clip(RoundedCornerShape(50))
                    .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                    .padding(end = 6.dp),
        ) {
            if (avatars.size > 1) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy((-8).dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    avatars.take(3).forEach { src ->
                        AsyncImage(
                            model = src,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier =
                                Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .border(1.5.dp, MaterialTheme.colorScheme.background, CircleShape),
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
            } else if (avatars.size == 1) {
                AsyncImage(
                    model = avatars.first(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(32.dp).clip(CircleShape),
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = name,
                style = typo().titleSmall.copy(fontSize = 14.sp),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
            )
        }
        Text(
            text = meta.filter { it.isNotBlank() }.joinToString(" • ", prefix = "• "),
            style = typo().bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * A list's search field in place of its top bar: back closes it, and so does ✕ unless [onClear]
 * gives ✕ its own job. Focused as it opens, so the keyboard is up without a second tap.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionSearchRow(
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onClear: () -> Unit = onClose,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        RippleIconButton(imageVector = LimusicIcons.ArrowBackIosNew, tint = ink, onClick = onClose)
        SearchBar(
            modifier = Modifier.height(50.dp).padding(horizontal = 12.dp).weight(1f),
            colors = SearchBarDefaults.colors().copy(containerColor = Color.Transparent),
            inputField = {
                CompositionLocalProvider(LocalTextStyle provides typo().bodySmall) {
                    SearchBarDefaults.InputField(
                        query = query,
                        onQueryChange = onQueryChange,
                        onSearch = {},
                        expanded = false,
                        onExpandedChange = {},
                        placeholder = { Text(stringResource(Res.string.search), style = typo().bodyMedium) },
                        modifier = Modifier.focusRequester(focus),
                    )
                }
            },
            expanded = false,
            onExpandedChange = {},
            windowInsets = WindowInsets(0, 0, 0, 0),
        ) {}
        IconButton(onClick = onClear) { Icon(LimusicIcons.Close, null, tint = ink) }
    }
}
