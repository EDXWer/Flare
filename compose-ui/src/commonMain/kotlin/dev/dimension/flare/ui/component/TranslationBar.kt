package dev.dimension.flare.ui.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import compose.icons.FontAwesomeIcons
import compose.icons.fontawesomeicons.Solid
import compose.icons.fontawesomeicons.solid.Language
import compose.icons.fontawesomeicons.solid.TriangleExclamation
import dev.dimension.flare.compose.ui.Res
import dev.dimension.flare.compose.ui.translation_bar_failed_retry
import dev.dimension.flare.compose.ui.translation_bar_show
import dev.dimension.flare.compose.ui.translation_bar_translated_fallback
import dev.dimension.flare.compose.ui.translation_bar_translated_from
import dev.dimension.flare.compose.ui.translation_bar_translating
import dev.dimension.flare.ui.component.platform.PlatformCircularProgressIndicator
import dev.dimension.flare.ui.component.platform.PlatformText
import dev.dimension.flare.ui.component.status.StatusComponentDefaults
import dev.dimension.flare.ui.model.ClickContext
import dev.dimension.flare.ui.model.TranslationBarState
import dev.dimension.flare.ui.model.onClicked
import dev.dimension.flare.ui.theme.PlatformTheme
import org.jetbrains.compose.resources.stringResource

/**
 * Compact, leading-aligned translation affordance bar rendered for a [TranslationBarState].
 */
@Composable
public fun TranslationBar(
    state: TranslationBarState,
    modifier: Modifier = Modifier,
) {
    val uriHandler = LocalUriHandler.current
    TranslationBar(
        state = state,
        onClick = { state.clickEvent.onClicked(ClickContext(launcher = uriHandler::openUri)) },
        modifier = modifier,
    )
}

/**
 * Compact, leading-aligned translation affordance bar with an explicit [onClick] callback.
 */
@Composable
public fun TranslationBar(
    state: TranslationBarState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val status = state.status
    val isClickable = status != TranslationBarState.Status.Translating
    val tintColor =
        when (status) {
            TranslationBarState.Status.Idle,
            TranslationBarState.Status.Translated,
            -> PlatformTheme.colorScheme.primary

            TranslationBarState.Status.Translating -> StatusComponentDefaults.secondaryColor

            TranslationBarState.Status.Failed -> PlatformTheme.colorScheme.error
        }
    val label =
        when (status) {
            TranslationBarState.Status.Idle -> stringResource(Res.string.translation_bar_show)
            TranslationBarState.Status.Translating -> stringResource(Res.string.translation_bar_translating)
            TranslationBarState.Status.Translated -> translatedLabel(state.sourceLanguageDisplayName)
            TranslationBarState.Status.Failed -> stringResource(Res.string.translation_bar_failed_retry)
        }
    val interactiveModifier =
        if (isClickable) {
            modifier
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(role = Role.Button, onClick = onClick)
        } else {
            modifier
                .semantics(mergeDescendants = true) { disabled() }
                .pointerInput(Unit) {
                    detectTapGestures {}
                }
        }

    Row(
        modifier = interactiveModifier.padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (status) {
            TranslationBarState.Status.Translating -> {
                PlatformCircularProgressIndicator(
                    modifier = Modifier.size(12.dp),
                    color = tintColor,
                )
            }

            TranslationBarState.Status.Idle,
            TranslationBarState.Status.Translated,
            -> {
                FAIcon(
                    imageVector = FontAwesomeIcons.Solid.Language,
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = tintColor,
                )
            }

            TranslationBarState.Status.Failed -> {
                FAIcon(
                    imageVector = FontAwesomeIcons.Solid.TriangleExclamation,
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = tintColor,
                )
            }
        }
        PlatformText(
            text = label,
            color = tintColor,
            style = PlatformTheme.typography.caption,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun translatedLabel(sourceLanguageDisplayName: String?): String =
    if (!sourceLanguageDisplayName.isNullOrBlank()) {
        stringResource(Res.string.translation_bar_translated_from, sourceLanguageDisplayName)
    } else {
        stringResource(Res.string.translation_bar_translated_fallback)
    }
