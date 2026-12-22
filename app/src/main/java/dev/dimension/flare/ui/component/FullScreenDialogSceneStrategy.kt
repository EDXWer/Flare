package dev.dimension.flare.ui.component

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.rememberLifecycleOwner
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.scene.OverlayScene
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SceneStrategyScope

internal data class FullScreenDialogProperties(
    val dialogProperties: DialogProperties =
        DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
)

private class FullScreenDialogScene<T : Any>(
    override val key: Any,
    override val previousEntries: List<NavEntry<T>>,
    override val overlaidEntries: List<NavEntry<T>>,
    private val entry: NavEntry<T>,
    private val properties: FullScreenDialogProperties,
    private val onBack: () -> Unit,
) : OverlayScene<T> {
    override val entries: List<NavEntry<T>> = listOf(entry)

    override val content: @Composable (() -> Unit) = {
        val lifecycleOwner = rememberLifecycleOwner()
        Dialog(
            onDismissRequest = onBack,
            properties = properties.dialogProperties,
        ) {
            CompositionLocalProvider(
                LocalLifecycleOwner provides lifecycleOwner,
            ) {
                BackHandler(onBack = onBack)
                Box(modifier = Modifier.padding(24.dp).imePadding()) {
                    entry.Content()
                }
            }
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other == null || this::class != other::class) return false

        other as FullScreenDialogScene<*>

        return key == other.key &&
            previousEntries.map { it.contentKey } == other.previousEntries.map { it.contentKey } &&
            overlaidEntries.map { it.contentKey } == other.overlaidEntries.map { it.contentKey } &&
            entry.contentKey == other.entry.contentKey &&
            properties == other.properties
    }

    override fun hashCode(): Int {
        var result = key.hashCode()
        result = 31 * result + previousEntries.map { it.contentKey }.hashCode()
        result = 31 * result + overlaidEntries.map { it.contentKey }.hashCode()
        result = 31 * result + entry.contentKey.hashCode()
        result = 31 * result + properties.hashCode()
        return result
    }
}

internal class FullScreenDialogSceneStrategy<T : Any>(
    private val isCompact: Boolean,
) : SceneStrategy<T> {
    override fun SceneStrategyScope<T>.calculateScene(entries: List<NavEntry<T>>): Scene<T>? {
        if (isCompact || entries.size <= 1) return null
        val lastEntry = entries.lastOrNull() ?: return null
        val properties = lastEntry.metadata[FULL_SCREEN_DIALOG_KEY] as? FullScreenDialogProperties ?: return null
        val underlyingEntries = entries.dropLast(1)
        return FullScreenDialogScene(
            key = lastEntry.contentKey,
            previousEntries = underlyingEntries,
            overlaidEntries = underlyingEntries,
            entry = lastEntry,
            properties = properties,
            onBack = onBack,
        )
    }

    companion object {
        internal const val FULL_SCREEN_DIALOG_KEY = "full_screen_dialog"

        fun fullScreenDialog(
            dialogProperties: DialogProperties =
                DialogProperties(
                    dismissOnBackPress = false,
                    dismissOnClickOutside = false,
                    usePlatformDefaultWidth = false,
                ),
        ): Map<String, Any> =
            mapOf(
                FULL_SCREEN_DIALOG_KEY to FullScreenDialogProperties(dialogProperties),
            )
    }
}
