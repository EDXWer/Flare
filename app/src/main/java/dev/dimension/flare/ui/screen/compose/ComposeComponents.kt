package dev.dimension.flare.ui.screen.compose

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import compose.icons.FontAwesomeIcons
import compose.icons.fontawesomeicons.Solid
import compose.icons.fontawesomeicons.solid.Check
import compose.icons.fontawesomeicons.solid.Eye
import compose.icons.fontawesomeicons.solid.EyeSlash
import compose.icons.fontawesomeicons.solid.Plus
import compose.icons.fontawesomeicons.solid.TriangleExclamation
import compose.icons.fontawesomeicons.solid.Xmark
import dev.dimension.flare.R
import dev.dimension.flare.data.datasource.microblog.ComposeReplyRestriction
import dev.dimension.flare.data.model.PostActionStyle
import dev.dimension.flare.ui.component.ComposeReplyRestrictionMenu
import dev.dimension.flare.ui.component.FAIcon
import dev.dimension.flare.ui.component.FlareDropdownMenu
import dev.dimension.flare.ui.component.LocalTimelineAppearance
import dev.dimension.flare.ui.component.NetworkImage
import dev.dimension.flare.ui.component.status.CommonStatusComponent
import dev.dimension.flare.ui.component.status.LocalStatusBackgroundColor
import dev.dimension.flare.ui.component.status.StatusComponentDefaults
import dev.dimension.flare.ui.model.UiTimelineV2
import dev.dimension.flare.ui.model.toUiImage
import kotlinx.collections.immutable.ImmutableList

@Composable
internal fun ExpressiveToolToggleButton(
    checked: Boolean,
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selectable: Boolean = true,
    stateDescription: String? = null,
    checkedContainerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    checkedContentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    uncheckedContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    content: @Composable () -> Unit,
) {
    val cornerRadius by animateDpAsState(
        targetValue = if (checked) 12.dp else 20.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "ExpressiveToolCorner",
    )
    val containerColor = if (checked) checkedContainerColor else Color.Transparent
    val contentColor =
        when {
            !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
            checked -> checkedContentColor
            else -> uncheckedContentColor
        }
    Box(
        modifier =
            modifier
                .minimumInteractiveComponentSize()
                .size(40.dp)
                .clip(RoundedCornerShape(cornerRadius))
                .background(containerColor)
                .clickable(
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                ).semantics {
                    this.contentDescription = contentDescription
                    if (selectable) {
                        this.selected = checked
                    }
                    if (stateDescription != null) {
                        this.stateDescription = stateDescription
                    }
                },
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            content()
        }
    }
}

@Composable
internal fun ComposeCharacterCounter(
    remaining: Int,
    maxLength: Int?,
    modifier: Modifier = Modifier,
) {
    val isWarning = remaining <= 20
    val progress = composeCharacterProgress(remaining = remaining, maxLength = maxLength)
    val trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val arcColor =
        if (isWarning) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.primary
        }
    val textColor =
        if (isWarning) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (progress != null) {
            Canvas(modifier = Modifier.size(22.dp)) {
                val strokeWidthPx = 2.5.dp.toPx()
                val inset = strokeWidthPx / 2f
                val arcTopLeft = Offset(inset, inset)
                val arcSize = Size(size.width - strokeWidthPx, size.height - strokeWidthPx)
                val stroke = Stroke(width = strokeWidthPx, cap = StrokeCap.Round)
                drawArc(
                    color = trackColor,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = stroke,
                )
                if (progress > 0f) {
                    drawArc(
                        color = arcColor,
                        startAngle = -90f,
                        sweepAngle = 360f * progress,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = stroke,
                    )
                }
            }
        }
        Text(
            text = remaining.toString(),
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            color = textColor,
        )
    }
}

@Composable
internal fun ComposeCwCard(
    visible: Boolean,
    textFieldState: TextFieldState,
    keyboardOptions: KeyboardOptions,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(visible = visible, modifier = modifier) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FAIcon(
                    imageVector = FontAwesomeIcons.Solid.TriangleExclamation,
                    contentDescription = null,
                    height = 16.dp,
                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                TextField(
                    state = textFieldState,
                    keyboardOptions = keyboardOptions,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    contentPadding = PaddingValues(vertical = 8.dp),
                    modifier =
                        Modifier
                            .weight(1f)
                            .focusRequester(focusRequester),
                    textStyle = MaterialTheme.typography.bodyMedium,
                    colors =
                        TextFieldDefaults.colors(
                            focusedTextColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            unfocusedTextColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            disabledIndicatorColor = Color.Transparent,
                            errorIndicatorColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            focusedPlaceholderColor = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.7f),
                            unfocusedPlaceholderColor = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.7f),
                        ),
                    placeholder = {
                        Text(text = stringResource(id = R.string.compose_content_warning_hint))
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ComposeMediaStrip(
    medias: ImmutableList<MediaData>,
    enableAltText: Boolean,
    altTextMaxLength: Int,
    canSensitive: Boolean,
    isMediaSensitive: Boolean,
    keyboardOptions: KeyboardOptions,
    attachmentReceiver: ReceiveContentListener,
    onRemoveMedia: (android.net.Uri) -> Unit,
    onSensitiveChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val editAltTextLabel = stringResource(R.string.compose_edit_alt_text)
    AnimatedVisibility(visible = medias.isNotEmpty(), modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .contentReceiver(attachmentReceiver),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                medias.forEach { media ->
                    key(media.uri) {
                        val hasAltText = media.textState.text.isNotBlank()
                        val mediaDescription =
                            media.textState.text
                                .toString()
                                .takeIf { it.isNotBlank() }
                                ?: stringResource(
                                    id =
                                        if (media.isVideo) {
                                            R.string.compose_video_no_alt
                                        } else {
                                            R.string.compose_image_no_alt
                                        },
                                )
                        var showEditDialog by rememberSaveable(media.uri.toString()) { mutableStateOf(false) }

                        Box(
                            modifier =
                                Modifier
                                    .size(width = 128.dp, height = 112.dp)
                                    .clip(RoundedCornerShape(20.dp)),
                        ) {
                            NetworkImage(
                                model = media.url.toUiImage(),
                                contentDescription = mediaDescription,
                                modifier = Modifier.matchParentSize(),
                            )
                            if (enableAltText) {
                                Surface(
                                    onClick = { showEditDialog = true },
                                    modifier =
                                        Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(8.dp)
                                            .semantics { contentDescription = editAltTextLabel },
                                    shape = CircleShape,
                                    color =
                                        if (hasAltText) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            Color.Black.copy(alpha = 0.78f)
                                        },
                                    contentColor =
                                        if (hasAltText) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            Color.White
                                        },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        if (hasAltText) {
                                            FAIcon(
                                                imageVector = FontAwesomeIcons.Solid.Check,
                                                contentDescription = null,
                                                height = 10.dp,
                                            )
                                        }
                                        Text(
                                            text = if (hasAltText) "ALT" else stringResource(id = R.string.compose_alt_add),
                                            style = MaterialTheme.typography.labelSmallEmphasized,
                                        )
                                    }
                                }
                            }
                            IconButton(
                                onClick = { onRemoveMedia(media.uri) },
                                modifier = Modifier.align(Alignment.TopEnd),
                            ) {
                                Box(
                                    modifier =
                                        Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.68f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    FAIcon(
                                        imageVector = FontAwesomeIcons.Solid.Xmark,
                                        contentDescription = stringResource(id = R.string.compose_remove_media),
                                        height = 12.dp,
                                        tint = Color.White,
                                    )
                                }
                            }
                        }

                        if (showEditDialog) {
                            AlertDialog(
                                onDismissRequest = { showEditDialog = false },
                                confirmButton = {
                                    TextButton(onClick = { showEditDialog = false }) {
                                        Text(stringResource(android.R.string.ok))
                                    }
                                },
                                icon = {
                                    NetworkImage(
                                        model = media.url.toUiImage(),
                                        contentDescription = mediaDescription,
                                        modifier =
                                            Modifier
                                                .size(128.dp)
                                                .clip(RoundedCornerShape(16.dp)),
                                    )
                                },
                                title = {
                                    Text(text = stringResource(id = R.string.media_alt_text))
                                },
                                text = {
                                    OutlinedTextField(
                                        state = media.textState,
                                        keyboardOptions = keyboardOptions,
                                        trailingIcon = {
                                            val remainingLength = altTextMaxLength - media.textState.text.length
                                            Text(
                                                text = remainingLength.toString(),
                                                color =
                                                    if (remainingLength > 10) {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    } else {
                                                        MaterialTheme.colorScheme.error
                                                    },
                                            )
                                        },
                                    )
                                },
                            )
                        }
                    }
                }
            }

            if (canSensitive) {
                ToggleButton(
                    checked = isMediaSensitive,
                    onCheckedChange = onSensitiveChanged,
                    shapes =
                        ToggleButtonShapes(
                            shape = CircleShape,
                            pressedShape = RoundedCornerShape(12.dp),
                            checkedShape = RoundedCornerShape(10.dp),
                        ),
                    colors =
                        ToggleButtonDefaults.colors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            checkedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            checkedContentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        ),
                    border =
                        if (isMediaSensitive) {
                            null
                        } else {
                            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    FAIcon(
                        imageVector =
                            if (isMediaSensitive) {
                                FontAwesomeIcons.Solid.EyeSlash
                            } else {
                                FontAwesomeIcons.Solid.Eye
                            },
                        contentDescription = null,
                        height = 14.dp,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(id = R.string.compose_media_sensitive),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}

@Composable
internal fun ComposePollCard(
    visible: Boolean,
    allowsMultiple: Boolean,
    pollSingleChoice: Boolean,
    isSupported: Boolean,
    maxOptions: Int,
    maxOptionLength: Int?,
    canAddPollOption: Boolean,
    options: ImmutableList<TextFieldState>,
    expiredAt: PollExpiration,
    showExpirationMenu: Boolean,
    keyboardOptions: KeyboardOptions,
    onSelectSingleChoice: (Boolean) -> Unit,
    onAddOption: () -> Unit,
    onRemoveOption: (Int) -> Unit,
    onShowExpirationMenu: (Boolean) -> Unit,
    onSelectExpiration: (PollExpiration) -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(visible = visible, modifier = modifier) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    if (allowsMultiple) {
                        Row(
                            modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                        ) {
                            ToggleButton(
                                checked = pollSingleChoice,
                                onCheckedChange = { if (it) onSelectSingleChoice(true) },
                                shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = stringResource(id = R.string.compose_poll_single_choice),
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            ToggleButton(
                                checked = !pollSingleChoice,
                                onCheckedChange = { if (it) onSelectSingleChoice(false) },
                                shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = stringResource(id = R.string.compose_poll_multiple_choice),
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    } else {
                        Spacer(modifier = Modifier.width(1.dp))
                    }
                    FilledTonalIconButton(
                        onClick = onAddOption,
                        enabled = canAddPollOption,
                    ) {
                        FAIcon(
                            imageVector = FontAwesomeIcons.Solid.Plus,
                            contentDescription = stringResource(id = R.string.compose_add_poll_option),
                            height = 14.dp,
                        )
                    }
                }

                if (!isSupported) {
                    Text(
                        text = stringResource(R.string.compose_poll_unsupported_accounts),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                maxOptionLength?.let { limit ->
                    Text(
                        text = stringResource(R.string.compose_poll_option_limits, maxOptions, limit),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                    options.forEachIndexed { index, textFieldState ->
                        val shape =
                            when {
                                options.size <= 1 -> {
                                    RoundedCornerShape(16.dp)
                                }

                                index == 0 -> {
                                    RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 4.dp, bottomEnd = 4.dp)
                                }

                                index == options.lastIndex -> {
                                    RoundedCornerShape(
                                        topStart = 4.dp,
                                        topEnd = 4.dp,
                                        bottomStart = 16.dp,
                                        bottomEnd = 16.dp,
                                    )
                                }

                                else -> {
                                    RoundedCornerShape(4.dp)
                                }
                            }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = shape,
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        ) {
                            TextField(
                                state = textFieldState,
                                keyboardOptions = keyboardOptions,
                                lineLimits = TextFieldLineLimits.SingleLine,
                                modifier = Modifier.fillMaxWidth(),
                                placeholder = {
                                    Text(text = stringResource(id = R.string.compose_poll_option_hint, index + 1))
                                },
                                trailingIcon = {
                                    IconButton(
                                        onClick = { onRemoveOption(index) },
                                        enabled = index > 1,
                                    ) {
                                        FAIcon(
                                            imageVector = FontAwesomeIcons.Solid.Xmark,
                                            contentDescription =
                                                stringResource(
                                                    id = R.string.compose_remove_poll_option,
                                                    index + 1,
                                                ),
                                            height = 14.dp,
                                        )
                                    }
                                },
                                colors =
                                    TextFieldDefaults.colors(
                                        focusedContainerColor = Color.Transparent,
                                        unfocusedContainerColor = Color.Transparent,
                                        disabledIndicatorColor = Color.Transparent,
                                        errorIndicatorColor = Color.Transparent,
                                        focusedIndicatorColor = Color.Transparent,
                                        unfocusedIndicatorColor = Color.Transparent,
                                    ),
                            )
                        }
                    }
                }

                Box(modifier = Modifier.align(Alignment.End)) {
                    FilledTonalButton(
                        onClick = { onShowExpirationMenu(true) },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(),
                    ) {
                        Text(
                            text =
                                stringResource(
                                    id = R.string.compose_poll_expiration_at,
                                    stringResource(id = expiredAt.textId),
                                ),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    FlareDropdownMenu(
                        expanded = showExpirationMenu,
                        onDismissRequest = { onShowExpirationMenu(false) },
                        properties = PopupProperties(focusable = false),
                    ) {
                        PollExpiration.entries.forEach { expiration ->
                            val isSelected = expiration == expiredAt
                            DropdownMenuItem(
                                onClick = {
                                    onSelectExpiration(expiration)
                                    onShowExpirationMenu(false)
                                },
                                text = {
                                    Text(text = stringResource(id = expiration.textId))
                                },
                                trailingIcon =
                                    if (isSelected) {
                                        {
                                            FAIcon(
                                                imageVector = FontAwesomeIcons.Solid.Check,
                                                contentDescription = null,
                                                height = 14.dp,
                                            )
                                        }
                                    } else {
                                        null
                                    },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ComposeReplyCard(
    post: UiTimelineV2.Post,
    modifier: Modifier = Modifier,
) {
    val containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        CompositionLocalProvider(
            LocalStatusBackgroundColor provides containerColor,
            LocalTimelineAppearance provides
                LocalTimelineAppearance.current.copy(
                    showMedia = false,
                    expandMediaSize = false,
                    showLinkPreview = false,
                    postActionStyle = PostActionStyle.Hidden,
                ),
        ) {
            CommonStatusComponent(
                item = post,
                modifier =
                    Modifier
                        .padding(StatusComponentDefaults.quotePadding)
                        .fillMaxWidth(),
                isQuote = true,
                isClickable = false,
            )
        }
    }
}

@Composable
internal fun ComposeReplyRestrictionTool(
    restriction: ComposeReplyRestriction,
    onSelect: (ComposeReplyRestriction) -> Unit,
    modifier: Modifier = Modifier,
) {
    ComposeReplyRestrictionMenu(
        restriction = restriction,
        onSelect = onSelect,
        modifier = modifier,
        trigger = { icon, contentDescription, currentLabel, expanded, onClick ->
            ExpressiveToolToggleButton(
                checked = restriction != ComposeReplyRestriction.Everyone || expanded,
                onClick = onClick,
                contentDescription = contentDescription,
                stateDescription = currentLabel,
            ) {
                FAIcon(
                    imageVector = icon,
                    contentDescription = null,
                )
            }
        },
    )
}
