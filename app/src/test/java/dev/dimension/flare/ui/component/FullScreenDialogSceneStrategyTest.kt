package dev.dimension.flare.ui.component

import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.scene.OverlayScene
import androidx.navigation3.scene.SceneStrategyScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FullScreenDialogSceneStrategyTest {
    private fun entry(
        key: String,
        metadata: Map<String, Any> = emptyMap(),
    ): NavEntry<String> =
        NavEntry(
            key = key,
            contentKey = "content:$key",
            metadata = metadata,
        ) {}

    @Test
    fun returnsNullOnCompactEvenWhenAnnotatedWithMultipleEntries() {
        val strategy = FullScreenDialogSceneStrategy<String>(isCompact = true)
        val entries =
            listOf(
                entry("home"),
                entry("compose", metadata = FullScreenDialogSceneStrategy.fullScreenDialog()),
            )

        val scene = with(strategy) { SceneStrategyScope<String>().calculateScene(entries) }

        assertNull(scene)
    }

    @Test
    fun returnsNullOnMediumWhenOnlySingleEntryOnStack() {
        val strategy = FullScreenDialogSceneStrategy<String>(isCompact = false)
        val entries =
            listOf(
                entry("compose", metadata = FullScreenDialogSceneStrategy.fullScreenDialog()),
            )

        val scene = with(strategy) { SceneStrategyScope<String>().calculateScene(entries) }

        assertNull(scene)
    }

    @Test
    fun returnsNullOnMediumWhenLastEntryLacksFullScreenDialogMetadata() {
        val strategy = FullScreenDialogSceneStrategy<String>(isCompact = false)
        val entries = listOf(entry("home"), entry("detail"))

        val scene = with(strategy) { SceneStrategyScope<String>().calculateScene(entries) }

        assertNull(scene)
    }

    @Test
    fun returnsOverlaySceneOnMediumWhenAnnotatedWithUnderlyingEntry() {
        val strategy = FullScreenDialogSceneStrategy<String>(isCompact = false)
        val home = entry("home")
        val compose = entry("compose", metadata = FullScreenDialogSceneStrategy.fullScreenDialog())

        val scene = with(strategy) { SceneStrategyScope<String>().calculateScene(listOf(home, compose)) }

        assertNotNull(scene)
        assertTrue(scene is OverlayScene<String>)
        val overlay = scene as OverlayScene<String>
        assertEquals(compose.contentKey, overlay.key)
        assertEquals(listOf(compose), overlay.entries)
        assertEquals(listOf(home), overlay.previousEntries)
        assertEquals(listOf(home), overlay.overlaidEntries)
    }

    @Test
    fun sceneEqualityUsesContentKeysRatherThanNavEntryIdentity() {
        val strategy = FullScreenDialogSceneStrategy<String>(isCompact = false)
        val firstEntries =
            listOf(
                entry("home"),
                entry("compose", metadata = FullScreenDialogSceneStrategy.fullScreenDialog()),
            )
        val recreatedEntries =
            listOf(
                entry("home"),
                entry("compose", metadata = FullScreenDialogSceneStrategy.fullScreenDialog()),
            )

        val firstScene = with(strategy) { SceneStrategyScope<String>().calculateScene(firstEntries) }
        val secondScene = with(strategy) { SceneStrategyScope<String>().calculateScene(recreatedEntries) }

        assertEquals(firstScene, secondScene)
        assertEquals(firstScene.hashCode(), secondScene.hashCode())
    }
}
