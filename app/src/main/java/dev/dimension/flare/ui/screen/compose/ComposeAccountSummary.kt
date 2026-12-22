package dev.dimension.flare.ui.screen.compose

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import compose.icons.FontAwesomeIcons
import compose.icons.fontawesomeicons.Solid
import compose.icons.fontawesomeicons.solid.CaretDown
import dev.dimension.flare.R
import dev.dimension.flare.model.MicroBlogKey
import dev.dimension.flare.ui.component.AvatarComponent
import dev.dimension.flare.ui.component.FAIcon
import dev.dimension.flare.ui.component.RichText
import dev.dimension.flare.ui.component.TabIcon
import dev.dimension.flare.ui.model.UiHandle
import dev.dimension.flare.ui.model.UiProfile
import dev.dimension.flare.ui.theme.segmentedShapes2
import kotlinx.coroutines.launch

internal const val MAX_VISIBLE_ACCOUNT_AVATARS = 3

internal object ComposeAccountPickerTags {
    const val PICKER_LIST = "compose_account_picker_list"
    const val OVERFLOW_BADGE = "compose_account_overflow_badge"

    fun rowTag(key: MicroBlogKey): String = "compose_account_row_$key"

    fun checkboxTag(key: MicroBlogKey): String = "compose_account_checkbox_$key"
}

internal data class ComposeAccountSummary(
    val visibleAvatars: List<UiProfile>,
    val overflowCount: Int,
    val label: String,
)

internal val UiHandle.shortComposeLabel: String
    get() {
        val rawUsername = normalizedRaw
        if (rawUsername.isBlank()) return display
        val trimmedDisplay = display.trim()
        val atCount = trimmedDisplay.count { it == '@' }
        return if (atCount == 1 && trimmedDisplay.startsWith("@") && trimmedDisplay.contains('.')) {
            trimmedDisplay
        } else {
            "@$rawUsername"
        }
    }

internal fun formatComposeAccountSummary(
    selectedProfiles: List<UiProfile>,
    selectAccountsFallback: String,
    multiSummaryFormat: (firstHandle: String, totalCount: Int) -> String,
): ComposeAccountSummary {
    if (selectedProfiles.isEmpty()) {
        return ComposeAccountSummary(
            visibleAvatars = emptyList(),
            overflowCount = 0,
            label = selectAccountsFallback,
        )
    }
    val visibleAvatars = selectedProfiles.take(MAX_VISIBLE_ACCOUNT_AVATARS)
    val overflowCount = (selectedProfiles.size - MAX_VISIBLE_ACCOUNT_AVATARS).coerceAtLeast(0)
    val label =
        when (selectedProfiles.size) {
            1 -> {
                selectedProfiles.first().handle.display
            }

            2 -> {
                val first = selectedProfiles[0].handle
                val second = selectedProfiles[1].handle
                val firstShort = first.shortComposeLabel
                val secondShort = second.shortComposeLabel
                if (firstShort.equals(secondShort, ignoreCase = true)) {
                    "${first.display} · ${second.display}"
                } else {
                    "$firstShort · $secondShort"
                }
            }

            else -> {
                multiSummaryFormat(
                    selectedProfiles.first().handle.shortComposeLabel,
                    selectedProfiles.size,
                )
            }
        }
    return ComposeAccountSummary(
        visibleAvatars = visibleAvatars,
        overflowCount = overflowCount,
        label = label,
    )
}

internal fun orderAccountsForPicker(
    accounts: List<UiProfile>,
    initialSelectedKeys: Set<MicroBlogKey>,
): List<UiProfile> {
    val selected = accounts.filter { it.key in initialSelectedKeys }
    val unselected = accounts.filterNot { it.key in initialSelectedKeys }
    return selected + unselected
}

internal fun applySingleAccountSelection(
    targetKey: MicroBlogKey,
    currentSelectedKeys: Set<MicroBlogKey>,
    toggleAccount: (MicroBlogKey) -> Unit,
) {
    if (targetKey !in currentSelectedKeys) {
        toggleAccount(targetKey)
    }
    for (key in currentSelectedKeys) {
        if (key != targetKey) {
            toggleAccount(key)
        }
    }
}

internal fun applySelectAllAccounts(
    allKeys: List<MicroBlogKey>,
    currentSelectedKeys: Set<MicroBlogKey>,
    toggleAccount: (MicroBlogKey) -> Unit,
) {
    for (key in allKeys) {
        if (key !in currentSelectedKeys) {
            toggleAccount(key)
        }
    }
}

internal fun applyKeepFirstAccount(
    currentSelectedKeys: List<MicroBlogKey>,
    toggleAccount: (MicroBlogKey) -> Unit,
) {
    if (currentSelectedKeys.size <= 1) return
    for (key in currentSelectedKeys.drop(1)) {
        toggleAccount(key)
    }
}

internal fun composeCharacterProgress(
    remaining: Int,
    maxLength: Int?,
): Float? {
    if (maxLength == null || maxLength <= 0) return null
    return ((maxLength - remaining).toFloat() / maxLength.toFloat()).coerceIn(0f, 1f)
}

@Composable
internal fun ComposeAccountBadgeAvatar(
    user: UiProfile,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val fallbackInitial =
        remember(user.handle.normalizedRaw, user.handle.display) {
            user.handle.normalizedRaw
                .firstOrNull()
                ?.uppercaseChar()
                ?.toString()
                ?: user.handle.display
                    .removePrefix("@")
                    .firstOrNull()
                    ?.uppercaseChar()
                    ?.toString()
                ?: "?"
        }
    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.BottomEnd,
    ) {
        Box(
            modifier =
                Modifier
                    .size(size)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .clearAndSetSemantics {},
            contentAlignment = Alignment.Center,
        ) {
            if (user.avatar != null) {
                AvatarComponent(user.avatar, size = size)
            } else {
                Text(
                    text = fallbackInitial,
                    style = MaterialTheme.typography.titleSmallEmphasized,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                )
            }
        }
        Box(
            modifier =
                Modifier
                    .size(size * 0.42f)
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest, CircleShape)
                    .padding(2.dp),
            contentAlignment = Alignment.Center,
        ) {
            TabIcon(
                icon = user.platformIcon,
                contentDescription = null,
                size = size * 0.24f,
            )
        }
    }
}

@Composable
internal fun ComposeCappedAvatarCluster(
    visibleAvatars: List<UiProfile>,
    overflowCount: Int,
    ringColor: Color,
    modifier: Modifier = Modifier,
    avatarSize: Dp = 20.dp,
) {
    if (visibleAvatars.isEmpty()) return
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((-6).dp),
    ) {
        visibleAvatars.forEach { user ->
            val fallbackInitial =
                remember(user.handle.normalizedRaw, user.handle.display) {
                    user.handle.normalizedRaw
                        .firstOrNull()
                        ?.uppercaseChar()
                        ?.toString()
                        ?: user.handle.display
                            .removePrefix("@")
                            .firstOrNull()
                            ?.uppercaseChar()
                            ?.toString()
                        ?: "?"
                }
            Box(
                modifier =
                    Modifier
                        .size(avatarSize)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .border(1.5.dp, ringColor, CircleShape)
                        .padding(1.dp)
                        .clearAndSetSemantics {},
                contentAlignment = Alignment.Center,
            ) {
                if (user.avatar != null) {
                    AvatarComponent(user.avatar, size = avatarSize - 2.dp)
                } else {
                    Text(
                        text = fallbackInitial,
                        fontSize = 9.sp,
                        lineHeight = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                    )
                }
            }
        }
        if (overflowCount > 0) {
            Box(
                modifier =
                    Modifier
                        .testTag(ComposeAccountPickerTags.OVERFLOW_BADGE)
                        .size(avatarSize)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .border(1.5.dp, ringColor, CircleShape)
                        .clearAndSetSemantics {},
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "+$overflowCount",
                    fontSize = 9.sp,
                    lineHeight = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun ComposeAccountSubtitle(
    summary: ComposeAccountSummary,
    showChevron: Boolean,
    ringColor: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ComposeCappedAvatarCluster(
            visibleAvatars = summary.visibleAvatars,
            overflowCount = summary.overflowCount,
            ringColor = ringColor,
        )
        Text(
            text = summary.label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (showChevron) {
            FAIcon(
                imageVector = FontAwesomeIcons.Solid.CaretDown,
                contentDescription = null,
                height = 12.dp,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ComposeAccountPickerOverlay(
    accounts: List<UiProfile>,
    selectedKeys: Set<MicroBlogKey>,
    isExpandedLayout: Boolean,
    onSelectSingle: (MicroBlogKey) -> Unit,
    onToggleAccount: (MicroBlogKey) -> Unit,
    onSelectAll: () -> Unit,
    onKeepFirstOnly: () -> Unit,
    onDismiss: () -> Unit,
) {
    // Capture initial selected-first order once when the picker opens so toggling checkboxes never jumps rows.
    val initialOrderedKeys =
        remember {
            orderAccountsForPicker(accounts, selectedKeys).map { it.key }
        }
    val orderedAccounts =
        remember(accounts, initialOrderedKeys) {
            val byKey = accounts.associateBy { it.key }
            val pinned = initialOrderedKeys.mapNotNull { byKey[it] }
            val extras = accounts.filterNot { it.key in initialOrderedKeys }
            pinned + extras
        }

    var isDismissing by remember { mutableStateOf(false) }

    if (isExpandedLayout) {
        Dialog(
            onDismissRequest = {
                if (!isDismissing) {
                    isDismissing = true
                    onDismiss()
                }
            },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(modifier = Modifier.padding(24.dp).imePadding()) {
                Surface(
                    modifier =
                        Modifier
                            .widthIn(min = 280.dp, max = 420.dp)
                            .heightIn(max = 520.dp)
                            .fillMaxWidth(),
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                    shadowElevation = 6.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                ) {
                    ComposeAccountPickerContent(
                        orderedAccounts = orderedAccounts,
                        selectedKeys = selectedKeys,
                        onSelectSingle = { key ->
                            if (!isDismissing) {
                                isDismissing = true
                                onSelectSingle(key)
                                onDismiss()
                            }
                        },
                        onToggleAccount = { key ->
                            if (!isDismissing) onToggleAccount(key)
                        },
                        onSelectAll = {
                            if (!isDismissing) onSelectAll()
                        },
                        onKeepFirstOnly = {
                            if (!isDismissing) onKeepFirstOnly()
                        },
                        onDone = {
                            if (!isDismissing) {
                                isDismissing = true
                                onDismiss()
                            }
                        },
                        modifier = Modifier.padding(20.dp),
                    )
                }
            }
        }
    } else {
        val scope = rememberCoroutineScope()
        val sheetState =
            rememberBottomSheetState(
                initialValue = SheetValue.Expanded,
                enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
            )
        val dismissSheet: () -> Unit = {
            if (!isDismissing) {
                isDismissing = true
                scope.launch {
                    try {
                        sheetState.hide()
                    } finally {
                        onDismiss()
                    }
                }
            }
        }
        ModalBottomSheet(
            onDismissRequest = {
                if (!isDismissing) {
                    isDismissing = true
                    onDismiss()
                }
            },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = { BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Top) },
        ) {
            ComposeAccountPickerContent(
                orderedAccounts = orderedAccounts,
                selectedKeys = selectedKeys,
                onSelectSingle = { key ->
                    if (!isDismissing) {
                        onSelectSingle(key)
                        dismissSheet()
                    }
                },
                onToggleAccount = { key ->
                    if (!isDismissing) onToggleAccount(key)
                },
                onSelectAll = {
                    if (!isDismissing) onSelectAll()
                },
                onKeepFirstOnly = {
                    if (!isDismissing) onKeepFirstOnly()
                },
                onDone = dismissSheet,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 16.dp),
            )
        }
    }
}

@Composable
private fun ComposeAccountPickerContent(
    orderedAccounts: List<UiProfile>,
    selectedKeys: Set<MicroBlogKey>,
    onSelectSingle: (MicroBlogKey) -> Unit,
    onToggleAccount: (MicroBlogKey) -> Unit,
    onSelectAll: () -> Unit,
    onKeepFirstOnly: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f).padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text =
                        stringResource(
                            id = R.string.compose_account_picker_title,
                            selectedKeys.size,
                            orderedAccounts.size,
                        ),
                    style = MaterialTheme.typography.titleMediumEmphasized,
                )
                Text(
                    text = stringResource(id = R.string.compose_account_picker_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(
                onClick = onDone,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(text = stringResource(id = R.string.share_replies_done))
            }
        }

        if (orderedAccounts.size > 2 || selectedKeys.size > 1) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onKeepFirstOnly,
                    enabled = selectedKeys.size > 1,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = stringResource(id = R.string.compose_accounts_single_only),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                OutlinedButton(
                    onClick = onSelectAll,
                    enabled = selectedKeys.size < orderedAccounts.size,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = stringResource(id = R.string.compose_accounts_select_all, orderedAccounts.size),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        LazyColumn(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .testTag(ComposeAccountPickerTags.PICKER_LIST),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            itemsIndexed(
                items = orderedAccounts,
                key = { _, user -> user.key.toString() },
            ) { index, user ->
                val isSelected = user.key in selectedKeys
                val checkboxEnabled = !(isSelected && selectedKeys.size == 1)
                SegmentedListItem(
                    selected = isSelected,
                    onClick = { onSelectSingle(user.key) },
                    modifier = Modifier.testTag(ComposeAccountPickerTags.rowTag(user.key)),
                    shapes = ListItemDefaults.segmentedShapes2(index = index, count = orderedAccounts.size),
                    colors = ListItemDefaults.segmentedColors(),
                    leadingContent = {
                        ComposeAccountBadgeAvatar(user = user, size = 36.dp)
                    },
                    content = {
                        RichText(text = user.name, maxLines = 1)
                    },
                    supportingContent = {
                        Text(
                            text = user.handle.display,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    trailingContent = {
                        Checkbox(
                            checked = isSelected,
                            enabled = checkboxEnabled,
                            onCheckedChange = { onToggleAccount(user.key) },
                            modifier =
                                Modifier
                                    .testTag(ComposeAccountPickerTags.checkboxTag(user.key))
                                    .semantics {
                                        contentDescription = user.handle.display
                                    },
                        )
                    },
                )
            }
        }
    }
}
