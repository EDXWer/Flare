package dev.dimension.flare.ui.screen.compose

import dev.dimension.flare.model.MicroBlogKey
import dev.dimension.flare.ui.model.UiHandle
import dev.dimension.flare.ui.model.UiProfile

internal const val MAX_VISIBLE_ACCOUNT_AVATARS = 3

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
