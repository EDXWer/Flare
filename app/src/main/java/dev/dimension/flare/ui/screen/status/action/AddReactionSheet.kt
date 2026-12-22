package dev.dimension.flare.ui.screen.status.action

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import compose.icons.FontAwesomeIcons
import compose.icons.fontawesomeicons.Solid
import compose.icons.fontawesomeicons.solid.FaceSmile
import dev.dimension.flare.R
import dev.dimension.flare.model.AccountType
import dev.dimension.flare.model.MicroBlogKey
import dev.dimension.flare.ui.component.EmojiDismissButton
import dev.dimension.flare.ui.component.EmojiPicker
import dev.dimension.flare.ui.component.EmojiPickerDismissAction
import dev.dimension.flare.ui.component.LocalBottomSheetExpandRequest
import dev.dimension.flare.ui.component.platform.LocalWindowSizeClass
import dev.dimension.flare.ui.component.platform.WindowSizeClass
import dev.dimension.flare.ui.component.status.ListEmptyView
import dev.dimension.flare.ui.model.UiState
import dev.dimension.flare.ui.presenter.invoke
import dev.dimension.flare.ui.presenter.status.action.AddReactionPresenter
import moe.tlaster.precompose.molecule.producePresenter

@Composable
internal fun AddReactionSheet(
    statusKey: MicroBlogKey,
    accountType: AccountType,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by producePresenter("AddReactionSheet_${accountType}_$statusKey") {
        presenter(
            statusKey = statusKey,
            accountType = accountType,
        )
    }
    val isExpandedLayout = LocalWindowSizeClass.current != WindowSizeClass.Compact
    val onRequestExpand = LocalBottomSheetExpandRequest.current

    when (val emojis = state.emojis) {
        is UiState.Loading -> {
            ReactionStateContainer(
                isExpandedLayout = isExpandedLayout,
                onBack = onBack,
                modifier = modifier,
            ) {
                ContainedLoadingIndicator()
            }
        }

        is UiState.Error -> {
            ReactionStateContainer(
                isExpandedLayout = isExpandedLayout,
                onBack = onBack,
                modifier = modifier,
            ) {
                ListEmptyView(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    text = stringResource(R.string.empty_emojis),
                    icon = FontAwesomeIcons.Solid.FaceSmile,
                )
            }
        }

        is UiState.Success -> {
            EmojiPicker(
                data = emojis.data.data,
                accountType = emojis.data.accountType,
                onEmojiSelected = { emoji ->
                    state.select(emoji)
                    onBack()
                },
                dismissAction =
                    if (isExpandedLayout) {
                        EmojiPickerDismissAction.Close(onBack)
                    } else {
                        EmojiPickerDismissAction.None
                    },
                isExpandedLayout = isExpandedLayout,
                onRequestExpand = onRequestExpand,
                modifier = modifier,
            )
        }
    }
}

@Composable
private fun ReactionStateContainer(
    isExpandedLayout: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (isExpandedLayout) {
        Surface(
            modifier = modifier.widthIn(max = 520.dp).fillMaxWidth().height(320.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.background,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
            shadowElevation = 6.dp,
        ) {
            Box(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                Box(modifier = Modifier.align(Alignment.Center)) {
                    content()
                }
                EmojiDismissButton(
                    dismissAction = EmojiPickerDismissAction.Close(onBack),
                    modifier = Modifier.align(Alignment.TopEnd),
                )
            }
        }
    } else {
        Box(
            modifier = modifier.fillMaxWidth().height(240.dp),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }
}

@Composable
private fun presenter(
    statusKey: MicroBlogKey,
    accountType: AccountType,
) = run {
    remember(statusKey, accountType) {
        AddReactionPresenter(
            accountType = accountType,
            statusKey = statusKey,
        )
    }.invoke()
}
