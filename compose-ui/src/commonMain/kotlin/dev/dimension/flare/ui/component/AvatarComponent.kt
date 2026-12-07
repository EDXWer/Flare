package dev.dimension.flare.ui.component

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.dimension.flare.data.model.AvatarShape
import dev.dimension.flare.ui.model.UiMedia
import dev.dimension.flare.ui.theme.PlatformTheme
import dev.dimension.flare.ui.theme.PlatformTypography
import kotlin.math.roundToInt

@Composable
public fun AvatarComponent(
    data: UiMedia.Image?,
    modifier: Modifier = Modifier,
    size: Dp = AvatarComponentDefaults.size,
    contentDescription: String? = null,
) {
    val appearanceSettings = LocalTimelineAppearance.current
    NetworkImage(
        model = data,
        contentDescription = contentDescription,
        modifier =
            Modifier
                .size(size)
                .clip(
                    when (appearanceSettings.avatarShape) {
                        AvatarShape.CIRCLE -> {
                            CircleShape
                        }

                        AvatarShape.SQUARE -> {
                            RoundedCornerShape(4.dp)
                        }
                    },
                ).then(modifier),
    )
}

public object AvatarComponentDefaults {
    public val size: Dp = 44.dp
    public val compatSize: Dp = 20.dp
}

public enum class AvatarScaleRole(
    public val baseSize: Dp,
    public val damping: Float,
    public val minSize: Dp,
    public val maxSize: Dp,
) {
    Post(baseSize = 48.dp, damping = 0.45f, minSize = 40.dp, maxSize = 60.dp),
    Standard(baseSize = 44.dp, damping = 0.45f, minSize = 36.dp, maxSize = 56.dp),
    InlineMedium(baseSize = 24.dp, damping = 0.65f, minSize = 20.dp, maxSize = 36.dp),
    Inline(baseSize = 20.dp, damping = 0.7f, minSize = 16.dp, maxSize = 32.dp),
}

public fun AvatarScaleRole.scaledSize(fontScale: Float): Dp {
    val safeScale = if (fontScale.isFinite() && fontScale > 0f) fontScale else 1f
    val dampedScale = 1f + (safeScale - 1f) * damping
    val raw = baseSize.value * dampedScale
    val clamped = raw.coerceIn(minSize.value, maxSize.value)
    return clamped.roundToInt().dp
}

@Composable
public fun effectivePostFontScale(): Float {
    val density = LocalDensity.current
    val postBodySize = PlatformTheme.typography.postBody.fontSize
    return if (postBodySize.isSp) {
        with(density) { postBodySize.toDp().value } / PlatformTypography.baselinePostBodyFontSize
    } else {
        density.fontScale
    }
}

@Composable
public fun scaledAvatarSize(role: AvatarScaleRole): Dp = role.scaledSize(effectivePostFontScale())
