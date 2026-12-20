package dev.dimension.flare.ui.model

import dev.dimension.flare.data.datasource.microblog.PostEvent
import dev.dimension.flare.model.MicroBlogKey
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class UiPollTest {
    @Test
    fun onVoteUsesSelectedOptionIndexesWhenBuildingDeeplink() {
        val accountKey = MicroBlogKey(id = "account", host = "test.social")
        val postKey = MicroBlogKey(id = "post", host = "test.social")
        val poll =
            UiPoll(
                id = "poll",
                options =
                    persistentListOf(
                        UiPoll.Option(title = "A", votesCount = 1, percentage = 0.5f),
                        UiPoll.Option(title = "B", votesCount = 1, percentage = 0.5f),
                    ),
                multiple = true,
                ownVotes = persistentListOf(),
                voteEvent =
                    PostEvent.Misskey.Vote(
                        accountKey = accountKey,
                        postKey = postKey,
                        options = persistentListOf(),
                    ),
                expiresAt = null,
            )

        var launchedUrl: String? = null
        // Pass a plain List<Int> (matching Kotlin/Native NSArrayAsKList bridging on Apple).
        poll.onVote.invoke(
            ClickContext(launcher = { launchedUrl = it }),
            listOf(1),
        )

        val deeplink = assertNotNull(launchedUrl)
        val event = assertNotNull(DeeplinkEvent.parse(deeplink))
        val voteEvent = assertNotNull(event.postEvent as? PostEvent.Misskey.Vote)
        assertEquals(listOf(1), voteEvent.options)
    }

    @Test
    fun onVoteIgnoresEmptySelection() {
        val accountKey = MicroBlogKey(id = "account", host = "test.social")
        val postKey = MicroBlogKey(id = "post", host = "test.social")
        val poll =
            UiPoll(
                id = "poll",
                options =
                    persistentListOf(
                        UiPoll.Option(title = "A", votesCount = 0, percentage = 0f),
                        UiPoll.Option(title = "B", votesCount = 0, percentage = 0f),
                    ),
                multiple = false,
                ownVotes = persistentListOf(),
                voteEvent =
                    PostEvent.Misskey.Vote(
                        accountKey = accountKey,
                        postKey = postKey,
                        options = persistentListOf(),
                    ),
                expiresAt = null,
            )

        var launchedUrl: String? = null
        poll.onVote.invoke(
            ClickContext(launcher = { launchedUrl = it }),
            emptyList(),
        )

        assertNull(launchedUrl)
    }

    @Test
    fun expiredAndCanVoteReflectPassageOfTime() {
        val expiresAt = Instant.fromEpochMilliseconds(1_700_000_000_000L)
        val poll =
            UiPoll(
                id = "poll",
                options =
                    persistentListOf(
                        UiPoll.Option(title = "A", votesCount = 1, percentage = 1f),
                    ),
                multiple = false,
                ownVotes = persistentListOf(),
                voteEvent = null,
                expiresAt = expiresAt,
            )

        val beforeExpiry = expiresAt - 1.seconds
        val afterExpiry = expiresAt + 1.seconds

        assertFalse(poll.isExpiredAt(beforeExpiry))
        assertTrue(poll.canVoteAt(beforeExpiry))
        assertFalse(poll.isExpiredAt(expiresAt))
        assertTrue(poll.canVoteAt(expiresAt))
        assertTrue(poll.isExpiredAt(afterExpiry))
        assertFalse(poll.canVoteAt(afterExpiry))
    }

    @Test
    fun withVotesAppliedUpdatesCountsPercentagesAndRejectsInvalidIndexes() {
        val poll =
            UiPoll(
                id = "",
                options =
                    persistentListOf(
                        UiPoll.Option(title = "A", votesCount = 0, percentage = 0f),
                        UiPoll.Option(title = "B", votesCount = 0, percentage = 0f),
                    ),
                multiple = true,
                ownVotes = persistentListOf(),
                voteEvent = null,
                expiresAt = null,
            )

        assertNull(poll.withVotesApplied(emptyList()))
        assertNull(poll.withVotesApplied(listOf(-1, 5)))

        val voted = assertNotNull(poll.withVotesApplied(listOf(0, 0, 99)))
        assertEquals(listOf(0), voted.ownVotes)
        assertEquals(listOf(1L, 0L), voted.options.map { it.votesCount })
        assertEquals(listOf(1f, 0f), voted.options.map { it.percentage })

        // Applying already-recorded votes is idempotent.
        assertEquals(voted, voted.withVotesApplied(listOf(0)))
    }
}
