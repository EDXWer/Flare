package dev.dimension.flare.ui.screen.media

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerControlHelperTest {
    @Test
    fun pendingVideoSeekHoldsUntilPlayerReachesTargetOrLoopsOrTimesOut() {
        val midSeek =
            PendingVideoSeek(
                targetPositionMs = 10_000L,
                previousPositionMs = 2_000L,
                startedAtMs = 1_000L,
                isPlaying = true,
            )

        // Still at stale pre-seek position before timeout -> keep holding pending seek target.
        assertFalse(
            hasPendingVideoSeekSettled(
                playerPositionMs = 2_000L,
                pendingSeek = midSeek,
                durationMs = 15_000L,
                nowMs = 1_032L,
            ),
        )

        // Player reached within tolerance of target -> settled.
        assertTrue(
            hasPendingVideoSeekSettled(
                playerPositionMs = 9_850L,
                pendingSeek = midSeek,
                durationMs = 15_000L,
                nowMs = 1_048L,
            ),
        )

        // Seeking to the end while playing from past 500 ms and ExoPlayer already wrapped to ~0 -> settled.
        val playingEndSeek =
            PendingVideoSeek(
                targetPositionMs = 15_000L,
                previousPositionMs = 5_000L,
                startedAtMs = 2_000L,
                isPlaying = true,
            )
        assertTrue(
            hasPendingVideoSeekSettled(
                playerPositionMs = 80L,
                pendingSeek = playingEndSeek,
                durationMs = 15_000L,
                nowMs = 2_032L,
            ),
        )

        // Seeking from 0:00 to the end while paused must NOT falsely treat stale 0:00 as looped.
        val pausedFromZeroEndSeek =
            PendingVideoSeek(
                targetPositionMs = 15_000L,
                previousPositionMs = 0L,
                startedAtMs = 3_000L,
                isPlaying = false,
            )
        assertFalse(
            hasPendingVideoSeekSettled(
                playerPositionMs = 0L,
                pendingSeek = pausedFromZeroEndSeek,
                durationMs = 15_000L,
                nowMs = 3_032L,
            ),
        )

        // Seeking from <= 500 ms while playing also must NOT falsely treat stale 200 ms as already looped.
        val playingFromNearStartEndSeek =
            PendingVideoSeek(
                targetPositionMs = 15_000L,
                previousPositionMs = 200L,
                startedAtMs = 4_000L,
                isPlaying = true,
            )
        assertFalse(
            hasPendingVideoSeekSettled(
                playerPositionMs = 200L,
                pendingSeek = playingFromNearStartEndSeek,
                durationMs = 15_000L,
                nowMs = 4_032L,
            ),
        )

        // Timeout fallback prevents sticking indefinitely if ExoPlayer snaps to an earlier keyframe.
        assertTrue(
            hasPendingVideoSeekSettled(
                playerPositionMs = 2_000L,
                pendingSeek = midSeek,
                durationMs = 15_000L,
                nowMs = 1_350L,
            ),
        )
    }
}
