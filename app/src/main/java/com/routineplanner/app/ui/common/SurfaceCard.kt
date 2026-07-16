package com.routineplanner.app.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.dp

/**
 * Shared visual tokens so cards, corners and spacing stay consistent app-wide.
 */
object Tokens {
    val cardCorner = 18.dp
    val chipCorner = 50.dp
    val cardPadding = 14.dp
    val screenPadding = 16.dp
    val gap = 12.dp
    val gapSmall = 8.dp
}

/**
 * A gently elevated surface card. In light mode it floats on a soft shadow with
 * no border (clean, like the reference); in dark mode a hairline border adds
 * definition since shadows read weakly on dark surfaces.
 */
@Composable
fun SurfaceCard(
    modifier: Modifier = Modifier,
    padding: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    Column(
        modifier
            .shadow(if (dark) 1.dp else 3.dp, RoundedCornerShape(Tokens.cardCorner), clip = false)
            .clip(RoundedCornerShape(Tokens.cardCorner))
            .background(MaterialTheme.colorScheme.surface)
            .then(
                if (dark) Modifier.border(
                    1.dp,
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                    RoundedCornerShape(Tokens.cardCorner)
                ) else Modifier
            )
            .then(if (padding) Modifier.padding(Tokens.cardPadding) else Modifier),
        content = content
    )
}
