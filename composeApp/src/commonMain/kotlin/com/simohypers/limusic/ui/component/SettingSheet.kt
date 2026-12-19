package com.simohypers.limusic.ui.component

import com.simohypers.limusic.ui.theme.rounded
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.simohypers.limusic.ui.theme.AppThemeContent
import com.simohypers.limusic.ui.theme.typo

/**
 * The settings pages' bottom sheet: the app's menu card colour, 20dp corners, a handle and a title,
 * the same frame as the Edit playlist sheet. [content] gets the sheet's colours.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingSheet(
    title: String,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.(SurfaceDarkColors) -> Unit,
) {
    AppThemeContent {
        val colors = rememberSurfaceDarkColors()
        val ime = WindowInsets.ime.getBottom(LocalDensity.current).toFloat()
        val lift by animateFloatAsState(
            ime,
            // The keyboard drops faster than it rises, speeding up; a slower fall opens a gap under the sheet.
            if (ime > 0f) tween(285, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)) else tween(90, easing = FastOutLinearInEasing),
        )
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            // Ride the keyboard. Padding would resize the sheet, which only re-anchors after the
            // keyboard has finished, so it trailed behind. The sheet's window gets the keyboard
            // height in one step, so the lift copies the system keyboard curve.
            modifier = Modifier.graphicsLayer { translationY = -lift },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.Transparent,
            contentColor = Color.Transparent,
            dragHandle = null,
            scrimColor = Color.Black.copy(alpha = .5f),
            contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        ) {
            Card(
                modifier = Modifier.fillMaxWidth().wrapContentHeight(),
                shape = rounded(topStart = 20.dp, topEnd = 20.dp),
                colors = CardDefaults.cardColors().copy(containerColor = colors.container),
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Spacer(Modifier.height(5.dp))
                    Card(
                        modifier = Modifier.align(Alignment.CenterHorizontally).width(60.dp).height(4.dp),
                        colors = CardDefaults.cardColors().copy(containerColor = colors.handle),
                        shape = RoundedCornerShape(50),
                    ) {}
                    Text(title, style = typo().titleMedium, color = colors.content)
                    content(colors)
                    EndOfModalBottomSheet()
                }
            }
        }
    }
}
