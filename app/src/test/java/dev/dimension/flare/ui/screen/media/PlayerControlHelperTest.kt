package dev.dimension.flare.ui.screen.media

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerControlHelperTest {
    @Test
    fun pendingVideoSeekHoldsUntilPlayerReachesTargetOrLoopsOrTimesOut() {
        // Still at stale pre-seek position before timeout -> keep holding pending seek target.
        assertFalse(
            hasPendingVideoSeekSettled(
                playerPositionMs = 2_000L,
                targetPositionMs = 10_000L,
                durationMs = 15_000L,
                elapsedMs = 32L,
            ),
        )

        // Player reached within tolerance of target -> settled.
        assertTrue(
            hasPendingVideoSeekSettled(
                playerPositionMs = 9_850L,
                targetPositionMs = 10_000L,
                durationMs = 15_000L,
                elapsedMs = 48L,
            ),
        )

        // Seeking to the end of a looping video and ExoPlayer already wrapped to ~0 -> settled.
        assertTrue(
            hasPendingVideoSeekSettled(
                playerPositionMs = 80L,
                targetPositionMs = 15_000L,
                durationMs = 15_000L,
                elapsedMs = 32L,
            ),
        )

        // Timeout fallback prevents sticking indefinitely if ExoPlayer snaps to an earlier keyframe.
        assertTrue(
            hasPendingVideoSeekSettled(
                playerPositionMs = 2_000L,
                targetPositionMs = 10_000L,
                durationMs = 15_000L,
                elapsedMs = 350L,
            ),
        )
    }
}
