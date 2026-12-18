package it.mdovideo.trading

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Theme-derived surfaces: no palette, persistence, or theme selection changes. */
@Composable
internal fun Modifier.prismaFluid(
    radius: Dp = 22.dp,
    base: Color = MaterialTheme.colorScheme.surfaceContainer,
    hero: Boolean = false
): Modifier {
    val cs = MaterialTheme.colorScheme
    val dark = cs.background.luminance() < .4f
    val upper = lerp(base, cs.primary, if (hero) { if (dark) .22f else .10f } else { if (dark) .065f else .025f })
    val lower = lerp(base, cs.background, if (hero) .12f else .18f)
    val shape = RoundedCornerShape(radius)
    return this.clip(shape)
        .background(Brush.linearGradient(listOf(upper, lower)))
        .border(1.dp, Brush.linearGradient(listOf(
            lerp(cs.outlineVariant, cs.primary, if (hero) .3f else .08f),
            cs.outlineVariant.copy(alpha = .5f)
        )), shape)
}

@Composable
internal fun PrismaHeroPanel(
    modifier: Modifier = Modifier,
    radius: Dp = 22.dp,
    hero: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) {
    Box(modifier.prismaFluid(radius = radius, hero = hero)) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            content()
        }
    }
}
