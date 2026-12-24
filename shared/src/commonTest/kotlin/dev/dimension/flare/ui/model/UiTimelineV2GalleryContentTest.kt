package dev.dimension.flare.ui.model

import dev.dimension.flare.data.model.PostMediaLayout
import dev.dimension.flare.model.AccountType
import dev.dimension.flare.ui.render.toUi
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.protobuf.ProtoBuf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.time.Instant

class UiTimelineV2GalleryContentTest {
    @Test
    fun preferredShowGalleryContentDefaultsToFalseAndInvalidatesPostAndFeedRenderHashes() {
        val postFalse = createSamplePost(id = "post-1")
        assertFalse(postFalse.preferredShowGalleryContent)

        val postTrue = postFalse.copy(preferredShowGalleryContent = true)
        assertTrue(postTrue.preferredShowGalleryContent)
        assertNotEquals(postFalse.renderHash, postTrue.renderHash)

        val outerBase = createSamplePost(id = "outer-1")
        val itemWithFalseRepost =
            UiTimelineV2.TimelinePostItem(
                post = outerBase,
                presentation = UiTimelineV2.PostPresentation(repost = postFalse),
            )
        val itemWithTrueRepost =
            UiTimelineV2.TimelinePostItem(
                post = outerBase,
                presentation = UiTimelineV2.PostPresentation(repost = postTrue),
            )
        assertNotEquals(itemWithFalseRepost.renderHash, itemWithTrueRepost.renderHash)

        val feedFalse = createSampleFeed()
        assertFalse(feedFalse.preferredShowGalleryContent)

        val feedTrue = feedFalse.copy(preferredShowGalleryContent = true)
        assertTrue(feedTrue.preferredShowGalleryContent)
        assertNotEquals(feedFalse.renderHash, feedTrue.renderHash)
    }

    @OptIn(ExperimentalSerializationApi::class)
    @Test
    fun protoBufRoundTripAndLegacyPayloadDefaultToFalse() {
        val postFalse =
            createSamplePost(id = "post-false")
                .copy(preferredMediaLayout = PostMediaLayout.Carousel, preferredShowGalleryContent = false)
        val postTrue =
            postFalse.copy(preferredShowGalleryContent = true)

        val decodedPostFalse =
            assertIs<UiTimelineV2.Post>(
                ProtoBuf.decodeFromByteArray(
                    UiTimelineV2.serializer(),
                    ProtoBuf.encodeToByteArray(UiTimelineV2.serializer(), postFalse),
                ),
            )
        assertFalse(decodedPostFalse.preferredShowGalleryContent)
        assertEquals(PostMediaLayout.Carousel, decodedPostFalse.preferredMediaLayout)

        val decodedPostTrue =
            assertIs<UiTimelineV2.Post>(
                ProtoBuf.decodeFromByteArray(
                    UiTimelineV2.serializer(),
                    ProtoBuf.encodeToByteArray(UiTimelineV2.serializer(), postTrue),
                ),
            )
        assertTrue(decodedPostTrue.preferredShowGalleryContent)
        assertEquals(PostMediaLayout.Carousel, decodedPostTrue.preferredMediaLayout)

        val feedFalse = createSampleFeed(pluginId = "test.plugin").copy(preferredShowGalleryContent = false)
        val feedTrue = feedFalse.copy(preferredShowGalleryContent = true)

        val decodedFeedFalse =
            assertIs<UiTimelineV2.Feed>(
                ProtoBuf.decodeFromByteArray(
                    UiTimelineV2.serializer(),
                    ProtoBuf.encodeToByteArray(UiTimelineV2.serializer(), feedFalse),
                ),
            )
        assertFalse(decodedFeedFalse.preferredShowGalleryContent)
        assertEquals("test.plugin", decodedFeedFalse.pluginId)

        val decodedFeedTrue =
            assertIs<UiTimelineV2.Feed>(
                ProtoBuf.decodeFromByteArray(
                    UiTimelineV2.serializer(),
                    ProtoBuf.encodeToByteArray(UiTimelineV2.serializer(), feedTrue),
                ),
            )
        assertTrue(decodedFeedTrue.preferredShowGalleryContent)
        assertEquals("test.plugin", decodedFeedTrue.pluginId)
    }

    private fun createSampleFeed(pluginId: String? = "test.plugin"): UiTimelineV2.Feed =
        UiTimelineV2.Feed(
            title = "Sample feed",
            description = "Feed description",
            url = "https://example.test/post/1",
            createdAt = Instant.fromEpochSeconds(1_700_000_000L).toUi(),
            source = UiTimelineV2.Feed.Source(name = "Example", icon = null),
            accountType = AccountType.Guest,
            pluginId = pluginId,
        )
}
