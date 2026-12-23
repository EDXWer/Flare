package dev.dimension.flare.ui.component

import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.scene.OverlayScene
import androidx.navigation3.scene.SceneStrategyScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
    fun returnsNullWhenOnlySingleEntryOnStack() {
        val strategy = FullScreenDialogSceneStrategy<String>()
        val entries =
            listOf(
                entry("compose", metadata = FullScreenDialogSceneStrategy.fullScreenDialog()),
            )

        val scene = with(strategy) { SceneStrategyScope<String>().calculateScene(entries) }

        assertNull(scene)
    }

    @Test
    fun returnsNullWhenLastEntryLacksFullScreenDialogMetadata() {
        val strategy = FullScreenDialogSceneStrategy<String>()
        val entries = listOf(entry("home"), entry("detail"))

        val scene = with(strategy) { SceneStrategyScope<String>().calculateScene(entries) }

        assertNull(scene)
    }

    @Test
    fun returnsOverlaySceneWhenAnnotatedWithUnderlyingEntry() {
        val strategy = FullScreenDialogSceneStrategy<String>()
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
        val strategy = FullScreenDialogSceneStrategy<String>()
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

    @Test
    fun defaultPropertiesLeaveSharedBoundsKeyNullAndFabMetadataSetsSharedKey() {
        val defaultMetadata = FullScreenDialogSceneStrategy.fullScreenDialog()
        val defaultProperties =
            defaultMetadata[FullScreenDialogSceneStrategy.FULL_SCREEN_DIALOG_KEY] as FullScreenDialogProperties
        assertNull(defaultProperties.sharedBoundsKey)

        val fabMetadata = composeFabContainerTransformMetadata()
        val fabProperties =
            fabMetadata[FullScreenDialogSceneStrategy.FULL_SCREEN_DIALOG_KEY] as FullScreenDialogProperties
        assertEquals(COMPOSE_FAB_SHARED_KEY, fabProperties.sharedBoundsKey)
    }

    @Test
    fun scenesDifferWhenPropertiesOverlaidEntriesOrContentKeyChange() {
        val strategy = FullScreenDialogSceneStrategy<String>()
        val base =
            with(strategy) {
                SceneStrategyScope<String>().calculateScene(
                    listOf(
                        entry("home"),
                        entry("compose", metadata = FullScreenDialogSceneStrategy.fullScreenDialog()),
                    ),
                )
            }
        val differentProps =
            with(strategy) {
                SceneStrategyScope<String>().calculateScene(
                    listOf(
                        entry("home"),
                        entry(
                            "compose",
                            metadata =
                                FullScreenDialogSceneStrategy.fullScreenDialog(
                                    sharedBoundsKey = COMPOSE_FAB_SHARED_KEY,
                                ),
                        ),
                    ),
                )
            }
        val differentUnderlying =
            with(strategy) {
                SceneStrategyScope<String>().calculateScene(
                    listOf(
                        entry("notifications"),
                        entry("compose", metadata = FullScreenDialogSceneStrategy.fullScreenDialog()),
                    ),
                )
            }
        val differentKey =
            with(strategy) {
                SceneStrategyScope<String>().calculateScene(
                    listOf(
                        entry("home"),
                        entry("compose_reply", metadata = FullScreenDialogSceneStrategy.fullScreenDialog()),
                    ),
                )
            }

        assertNotEquals(base, differentProps)
        assertNotEquals(base, differentUnderlying)
        assertNotEquals(base, differentKey)
    }

    @Test
    fun emphasizedEasingMatchesMaterial3TwoSegmentCurve() {
        assertEquals(0f, M3EmphasizedEasing.transform(0f), 1e-4f)
        assertEquals(1f, M3EmphasizedEasing.transform(1f), 1e-4f)
        // Inflection point of M3 emphasized path: (0.166666, 0.4)
        assertEquals(0.4f, M3EmphasizedEasing.transform(0.166666f), 0.01f)
        // Gentle acceleration out of resting FAB (unlike EmphasizedDecelerate which jumps > 0.7 by 0.10)
        assertTrue(M3EmphasizedEasing.transform(0.05f) < 0.03f)
        assertTrue(M3EmphasizedEasing.transform(0.10f) < 0.15f)
        // Rapid mid-sweep followed by long deceleration
        assertTrue(M3EmphasizedEasing.transform(0.25f) > 0.70f)
        assertTrue(M3EmphasizedEasing.transform(0.50f) > 0.90f)
        // Strictly monotonic across [0, 1]
        var prev = -1f
        for (i in 0..100) {
            val y = M3EmphasizedEasing.transform(i / 100f)
            assertTrue("Expected monotonic curve at $i: $y >= $prev", y >= prev)
            prev = y
        }
    }
}
