package com.cinetv.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import com.cinetv.ui.theme.CineRed

/**
 * Controls that work with BOTH a TV remote (D-pad focus + OK) and touch screens.
 * Foundation's clickable handles taps and the Enter/D-pad-center key on the focused item.
 */
@Composable
fun Pressable(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(8.dp),
    background: Color = Color(0xFF2A2A33),
    focusedBackground: Color = Color.White,
    focusedScale: Float = 1.05f,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) focusedScale else 1f, label = "focusScale")
    Box(
        modifier
            .scale(scale)
            .clip(shape)
            .background(if (focused) focusedBackground else background)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.CenterStart,
    ) {
        CompositionLocalProvider(LocalContentColor provides if (focused && focusedBackground == Color.White) Color.Black else Color.White) {
            content(focused)
        }
    }
}

@Composable
fun Button(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    Pressable(onClick, modifier.alpha(if (enabled) 1f else 0.4f), enabled, RoundedCornerShape(50)) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.tv.material3.ProvideTextStyle(MaterialTheme.typography.labelLarge) { content() }
        }
    }
}

@Composable
fun FilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Pressable(
        onClick, modifier, shape = RoundedCornerShape(50),
        background = if (selected) CineRed else Color(0xFF2A2A33),
        focusedScale = 1.08f,
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (selected) androidx.tv.material3.Text("✓ ")
            androidx.tv.material3.ProvideTextStyle(MaterialTheme.typography.labelLarge) { content() }
        }
    }
}

@Composable
fun ListItem(
    selected: Boolean,
    onClick: () -> Unit,
    headlineContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    supportingContent: @Composable () -> Unit = {},
) {
    Pressable(onClick, modifier, background = Color(0xFF1A1A22), focusedScale = 1.02f) { focused ->
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp)) {
            androidx.tv.material3.ProvideTextStyle(MaterialTheme.typography.titleMedium) { headlineContent() }
            CompositionLocalProvider(LocalContentColor provides if (focused) Color.DarkGray else Color(0xFFB3B3B3)) {
                androidx.tv.material3.ProvideTextStyle(MaterialTheme.typography.bodyMedium) { supportingContent() }
            }
        }
    }
}

/** Poster card: white border + zoom when focused, tappable. */
@Composable
fun PosterCard(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.08f else 1f, label = "posterScale")
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier
            .scale(scale)
            .clip(shape)
            .border(if (focused) BorderStroke(3.dp, Color.White) else BorderStroke(0.dp, Color.Transparent), shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        content = content,
    )
}
