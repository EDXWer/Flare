package dev.dimension.flare.ui.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import compose.icons.FontAwesomeIcons
import compose.icons.fontawesomeicons.Solid
import compose.icons.fontawesomeicons.solid.Xmark
import dev.dimension.flare.R
import dev.dimension.flare.ui.component.platform.LocalWindowSizeClass
import dev.dimension.flare.ui.component.platform.WindowSizeClass

internal object AdaptiveFullScreenDialogTags {
    const val CONTAINER = "adaptive_full_screen_dialog_container"
    const val HEADER = "adaptive_full_screen_dialog_header"
    const val BODY = "adaptive_full_screen_dialog_body"
    const val BOTTOM_BAR = "adaptive_full_screen_dialog_bottom_bar"
    const val SUBTITLE = "adaptive_full_screen_dialog_subtitle"
}

@Composable
internal fun AdaptiveFullScreenDialogScaffold(
    title: @Composable () -> Unit,
    onDismiss: () -> Unit,
    primaryAction: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    isDialog: Boolean = LocalWindowSizeClass.current != WindowSizeClass.Compact,
    dismissContentDescription: String = stringResource(id = R.string.navigate_back),
    subtitle: (@Composable () -> Unit)? = null,
    onSubtitleClick: (() -> Unit)? = null,
    subtitleContentDescription: String? = null,
    bottomBarLeading: @Composable RowScope.() -> Unit = {},
    bottomBarTrailing: @Composable RowScope.() -> Unit = {},
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLowest,
    bottomBarColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    content: @Composable ColumnScope.() -> Unit,
) {
    val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val surfaceModifier =
        if (isDialog) {
            modifier
                .widthIn(min = 280.dp, max = 560.dp)
                .heightIn(min = 360.dp, max = 600.dp)
                .fillMaxWidth()
        } else {
            modifier.fillMaxSize()
        }

    Surface(
        modifier = surfaceModifier.testTag(AdaptiveFullScreenDialogTags.CONTAINER),
        shape = if (isDialog) RoundedCornerShape(28.dp) else RectangleShape,
        color = containerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = if (isDialog) 6.dp else 0.dp,
        border =
            if (isDialog) {
                BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
            } else {
                null
            },
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            AdaptiveFullScreenDialogHeader(
                isDialog = isDialog,
                title = title,
                subtitle = subtitle,
                onSubtitleClick = onSubtitleClick,
                subtitleContentDescription = subtitleContentDescription,
                onDismiss = onDismiss,
                dismissContentDescription = dismissContentDescription,
                primaryAction = primaryAction,
            )

            HorizontalDivider(color = dividerColor)

            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag(AdaptiveFullScreenDialogTags.BODY)
                        .verticalScroll(rememberScrollState())
                        .padding(
                            horizontal = if (isDialog) 24.dp else 20.dp,
                            vertical = 16.dp,
                        ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )

            HorizontalDivider(color = dividerColor)

            Surface(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .testTag(AdaptiveFullScreenDialogTags.BOTTOM_BAR),
                color = bottomBarColor,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .let { base ->
                                if (isDialog) {
                                    base
                                } else {
                                    base.navigationBarsPadding().imePadding()
                                }
                            }.heightIn(min = if (isDialog) 68.dp else 64.dp)
                            .padding(horizontal = if (isDialog) 16.dp else 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier =
                            Modifier
                                .weight(1f)
                                .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        content = bottomBarLeading,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        bottomBarTrailing()
                        if (isDialog) {
                            primaryAction()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdaptiveFullScreenDialogHeader(
    isDialog: Boolean,
    title: @Composable () -> Unit,
    subtitle: (@Composable () -> Unit)?,
    onSubtitleClick: (() -> Unit)?,
    subtitleContentDescription: String?,
    onDismiss: () -> Unit,
    dismissContentDescription: String,
    primaryAction: @Composable () -> Unit,
) {
    val headerModifier =
        if (isDialog) {
            Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 12.dp, top = 16.dp, bottom = 12.dp)
        } else {
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .heightIn(min = 64.dp)
                .padding(start = 8.dp, end = 12.dp, top = 4.dp, bottom = 4.dp)
        }

    Row(
        modifier = headerModifier.testTag(AdaptiveFullScreenDialogTags.HEADER),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (!isDialog) {
            IconButton(onClick = onDismiss) {
                FAIcon(
                    imageVector = FontAwesomeIcons.Solid.Xmark,
                    contentDescription = dismissContentDescription,
                )
            }
        }

        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .padding(horizontal = if (isDialog) 0.dp else 4.dp, vertical = 2.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Box(modifier = Modifier.semantics { heading() }) {
                CompositionLocalProvider(
                    LocalTextStyle provides
                        if (isDialog) {
                            MaterialTheme.typography.headlineSmallEmphasized
                        } else {
                            MaterialTheme.typography.titleLargeEmphasized
                        },
                    LocalContentColor provides MaterialTheme.colorScheme.onSurface,
                ) {
                    title()
                }
            }
            if (subtitle != null) {
                val subtitleModifier =
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .let { base ->
                            if (onSubtitleClick != null) {
                                base
                                    .clickable(
                                        role = Role.Button,
                                        onClick = onSubtitleClick,
                                    ).let { clickableMod ->
                                        if (subtitleContentDescription != null) {
                                            clickableMod.semantics {
                                                contentDescription = subtitleContentDescription
                                            }
                                        } else {
                                            clickableMod
                                        }
                                    }.testTag(AdaptiveFullScreenDialogTags.SUBTITLE)
                            } else {
                                base
                            }
                        }.padding(vertical = 4.dp, horizontal = 2.dp)
                Box(modifier = subtitleModifier) {
                    CompositionLocalProvider(
                        LocalTextStyle provides MaterialTheme.typography.labelMedium,
                        LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant,
                    ) {
                        subtitle()
                    }
                }
            }
        }

        if (isDialog) {
            IconButton(onClick = onDismiss) {
                FAIcon(
                    imageVector = FontAwesomeIcons.Solid.Xmark,
                    contentDescription = dismissContentDescription,
                )
            }
        } else {
            primaryAction()
        }
    }
}
