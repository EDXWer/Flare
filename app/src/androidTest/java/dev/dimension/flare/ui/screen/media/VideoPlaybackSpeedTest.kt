package dev.dimension.flare.ui.screen.media

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.SystemClock
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.media3.common.C
import androidx.test.platform.app.InstrumentationRegistry
import dev.dimension.flare.R
import dev.dimension.flare.data.model.ProxyRef
import dev.dimension.flare.data.model.appearance.GlobalAppearance
import dev.dimension.flare.data.model.appearance.TimelineAppearance
import dev.dimension.flare.data.repository.SettingsRepository
import dev.dimension.flare.di.koinGet
import dev.dimension.flare.ui.component.LocalGlobalAppearance
import dev.dimension.flare.ui.component.LocalTimelineAppearance
import dev.dimension.flare.ui.component.SurfaceBindingManager
import dev.dimension.flare.ui.component.VideoPlayer
import dev.dimension.flare.ui.model.UiMedia
import dev.dimension.flare.ui.model.UiState
import dev.dimension.flare.ui.theme.FlareTheme
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import kotlin.math.abs

@OptIn(ExperimentalComposeUiApi::class)
class VideoPlaybackSpeedTest {
    init {
        ComposeUiFlags.isMediaQueryIntegrationEnabled = true
    }

    @get:Rule val compose = createComposeRule()

    @Test
    fun viewerRemembersSpeedAndLongPressRestoresThePausedSelection() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val repository = koinGet<SettingsRepository>()
        val manager = koinGet<SurfaceBindingManager>()
        val previousSpeed = runBlocking { repository.appSettings.first().videoPlaybackSpeed }
        val file = File(context.cacheDir, "video-playback-speed.mp4")
        instrumentation.context.assets
            .open(file.name)
            .use { source -> file.outputStream().use { source.copyTo(it) } }
        val preview = File(context.cacheDir, "video-playback-speed.png")
        MediaMetadataRetriever().use { retriever ->
            retriever.setDataSource(file.absolutePath)
            retriever.frameAtTime!!.let { frame ->
                preview.outputStream().use { frame.compress(Bitmap.CompressFormat.PNG, 100, it) }
                frame.recycle()
            }
        }
        var media by mutableStateOf(
            UiMedia.Video(
                file.toURI().toString(),
                preview.toURI().toString(),
                "Fixture video",
                180f,
                320f,
                proxy = ProxyRef.Unbound,
            ),
        )
        var visible by mutableStateOf(true)
        var mounted by mutableStateOf(true)

        fun awaitSpeed(rate: Float) {
            compose.waitUntil(10_000) {
                var matches = false
                instrumentation.runOnMainSync { matches = manager.playerFor(media)?.playbackParameters?.speed == rate }
                matches
            }
        }

        fun awaitAudio(enabled: Boolean) {
            compose.waitUntil(10_000) {
                var selected = false
                instrumentation.runOnMainSync {
                    selected =
                        manager.player.currentTracks.groups
                            .any { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
                }
                selected == enabled
            }
        }

        fun awaitControl(description: String) {
            compose.waitUntil(10_000) {
                compose.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty()
            }
        }

        fun screenshot(name: String) {
            val bitmap = instrumentation.uiAutomation.takeScreenshot()
            File(context.externalCacheDir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
        try {
            runBlocking { repository.updateAppSettings { copy(videoPlaybackSpeed = 1f) } }
            compose.setContent {
                if (!mounted) return@setContent
                CompositionLocalProvider(
                    LocalGlobalAppearance provides GlobalAppearance(),
                    LocalTimelineAppearance provides TimelineAppearance(),
                ) {
                    FlareTheme(darkTheme = true, dynamicColor = false) {
                        if (visible) {
                            MediaViewerScreen(
                                medias = UiState.Success(persistentListOf<UiMedia>(media)),
                                initialIndex = 0,
                                preview = null,
                                previewProxy = ProxyRef.Unbound,
                                onDismiss = { visible = false },
                                toAltText = {},
                                uriHandler =
                                    object : UriHandler {
                                        override fun openUri(uri: String) = Unit
                                    },
                                fileName = { "fixture.mp4" },
                                fileNames = { emptyMap() },
                            )
                        } else {
                            Box {
                                VideoPlayer(media, "Timeline video", modifier = Modifier.fillMaxSize())
                                TextButton(onClick = { visible = true }) { Text("Open video") }
                            }
                        }
                    }
                }
            }
            awaitSpeed(1f)
            instrumentation.runOnMainSync { manager.player.pause() }
            awaitControl(context.getString(R.string.media_playback_speed))
            awaitAudio(true)
            compose.onNodeWithText(" / ", substring = true).assertIsDisplayed()
            val speedButton = compose.onNodeWithContentDescription(context.getString(R.string.media_playback_speed))
            for ((rate, label) in listOf(4f to "4×", 8f to "8×", 16f to "16×")) {
                speedButton.performClick()
                compose.onNodeWithText(label).performScrollTo().performClick()
                awaitSpeed(rate)
                awaitAudio(rate != 16f)
            }
            instrumentation.runOnMainSync { manager.player.play() }
            SystemClock.sleep(500)
            instrumentation.runOnMainSync {
                assertEquals(16f, manager.player.playbackParameters.speed)
                assertEquals(null, manager.player.playerError)
                manager.player.pause()
            }
            awaitControl(context.getString(R.string.media_play))
            compose.onNodeWithText("16×").assertIsDisplayed()
            screenshot("android-video-speed-control")
            speedButton.performClick()
            compose.onNodeWithText("0.75×").assertIsDisplayed()
            screenshot("android-video-speed-menu")
            compose
                .onAllNodesWithText("16×")
                .onLast()
                .performScrollTo()
                .performClick()

            compose.onNodeWithContentDescription(context.getString(R.string.navigate_back)).performClick()
            awaitSpeed(1f)
            awaitAudio(true)
            assertEquals(16f, runBlocking { repository.appSettings.first().videoPlaybackSpeed })
            compose.onNodeWithText("Open video").performClick()
            awaitSpeed(16f)
            instrumentation.runOnMainSync { manager.player.pause() }
            awaitControl(context.getString(R.string.media_play))
            compose.runOnIdle { assertEquals(false, manager.player.playWhenReady) }
            val sliderBoundsBeforeFast =
                compose
                    .onNodeWithContentDescription(context.getString(R.string.media_playback_position))
                    .getUnclippedBoundsInRoot()
            val speedButtonBoundsBeforeFast =
                compose
                    .onNodeWithContentDescription(context.getString(R.string.media_playback_speed))
                    .getUnclippedBoundsInRoot()
            compose.onAllNodesWithContentDescription("Fixture video").onFirst().performTouchInput { down(center) }
            awaitSpeed(2f)
            awaitAudio(true)
            val sliderBounds =
                compose
                    .onNodeWithContentDescription(context.getString(R.string.media_playback_position))
                    .getUnclippedBoundsInRoot()
            val fastBadgeBounds =
                compose
                    .onNodeWithText("2×")
                    .assertIsDisplayed()
                    .getUnclippedBoundsInRoot()
            compose.onNodeWithText("16×").assertDoesNotExist()
            assertTrue(
                "Expected 2x indicator ($fastBadgeBounds) to sit to the right of slider ($sliderBounds)",
                fastBadgeBounds.left >= sliderBounds.right,
            )
            assertTrue(
                "Expected slider right edge ($sliderBounds) to remain stable when entering 2x ($sliderBoundsBeforeFast)",
                abs(sliderBounds.right.value - sliderBoundsBeforeFast.right.value) <= 1f,
            )
            val badgeWidth = fastBadgeBounds.right.value - fastBadgeBounds.left.value
            val speedButtonWidth = speedButtonBoundsBeforeFast.right.value - speedButtonBoundsBeforeFast.left.value
            assertTrue(
                "Expected 2x badge width ($badgeWidth) to match speed button width ($speedButtonWidth)",
                abs(badgeWidth - speedButtonWidth) <= 1f,
            )
            val sliderCenterY = (sliderBounds.top.value + sliderBounds.bottom.value) / 2f
            val badgeCenterY = (fastBadgeBounds.top.value + fastBadgeBounds.bottom.value) / 2f
            assertTrue(
                "Expected 2x indicator ($fastBadgeBounds) to align vertically with slider ($sliderBounds)",
                abs(badgeCenterY - sliderCenterY) <= (sliderBounds.bottom.value - sliderBounds.top.value),
            )
            compose.onAllNodesWithContentDescription("Fixture video").onFirst().performTouchInput { up() }
            awaitSpeed(16f)
            awaitAudio(false)
            compose.onNodeWithText("16×").assertIsDisplayed()
            compose.onNodeWithText("2×").assertDoesNotExist()
            compose.runOnIdle { assertEquals(false, manager.player.playWhenReady) }
            assertEquals(16f, runBlocking { repository.appSettings.first().videoPlaybackSpeed })
            for (kind in listOf(UiMedia.Video.Kind.Gif, UiMedia.Video.Kind.LivePhoto)) {
                compose.runOnIdle { media = media.copy(kind = kind) }
                awaitSpeed(1f)
                instrumentation.runOnMainSync { manager.player.pause() }
                awaitControl(context.getString(R.string.media_play))
                speedButton.assertDoesNotExist()
                compose.onAllNodesWithContentDescription("Fixture video").onFirst().performTouchInput { down(center) }
                awaitSpeed(2f)
                val animatedSliderBounds =
                    compose
                        .onNodeWithContentDescription(context.getString(R.string.media_playback_position))
                        .getUnclippedBoundsInRoot()
                val animatedBadgeBounds =
                    compose
                        .onNodeWithText("2×")
                        .assertIsDisplayed()
                        .getUnclippedBoundsInRoot()
                assertTrue(animatedBadgeBounds.left >= animatedSliderBounds.right)
                compose.onAllNodesWithContentDescription("Fixture video").onFirst().performTouchInput { up() }
                awaitSpeed(1f)
                speedButton.assertDoesNotExist()
                awaitAudio(true)
                assertEquals(16f, runBlocking { repository.appSettings.first().videoPlaybackSpeed })
            }
        } finally {
            try {
                // Drain Media3 listener cleanup on the UI thread before Compose test teardown.
                compose.runOnUiThread { mounted = false }
                compose.waitForIdle()
            } finally {
                runBlocking { repository.updateAppSettings { copy(videoPlaybackSpeed = previousSpeed) } }
            }
        }
    }
}
