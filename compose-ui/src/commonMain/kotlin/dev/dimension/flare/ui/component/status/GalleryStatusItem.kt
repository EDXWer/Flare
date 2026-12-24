package dev.dimension.flare.ui.component.status

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.dimension.flare.compose.ui.Res
import dev.dimension.flare.compose.ui.feed_open_article
import dev.dimension.flare.data.model.TimelineDisplayMode
import dev.dimension.flare.data.model.VideoAutoplay
import dev.dimension.flare.data.model.appearance.TimelineAppearance
import dev.dimension.flare.ui.component.AvatarComponent
import dev.dimension.flare.ui.component.AvatarScaleRole
import dev.dimension.flare.ui.component.BilingualDivider
import dev.dimension.flare.ui.component.BilingualTextDefaults
import dev.dimension.flare.ui.component.LocalPostLineSpacing
import dev.dimension.flare.ui.component.LocalTimelineAppearance
import dev.dimension.flare.ui.component.NetworkImage
import dev.dimension.flare.ui.component.RichText
import dev.dimension.flare.ui.component.asBilingualOriginal
import dev.dimension.flare.ui.component.placeholder
import dev.dimension.flare.ui.component.platform.PlatformText
import dev.dimension.flare.ui.component.scaledAvatarSize
import dev.dimension.flare.ui.model.ClickContext
import dev.dimension.flare.ui.model.TranslationDisplayState
import dev.dimension.flare.ui.model.UiMedia
import dev.dimension.flare.ui.model.UiTimelineV2
import dev.dimension.flare.ui.render.UiRichText
import dev.dimension.flare.ui.theme.PlatformTheme
import org.jetbrains.compose.resources.stringResource

private val GalleryTileShape = RoundedCornerShape(12.dp)
private const val GALLERY_TEXT_MAX_LINES = 5
private const val GALLERY_MEDIA_TEXT_MAX_LINES = 2
private const val GALLERY_FEED_TITLE_MAX_LINES = 2
private const val GALLERY_FEED_DESC_MAX_LINES = 3

internal fun resolveGalleryPostTextContent(
    post: UiTimelineV2.Post,
    appearance: TimelineAppearance,
): List<UiRichText> {
    val isTranslated = post.translationDisplayState == TranslationDisplayState.Translated
    val showOriginal = appearance.aiConfig.showOriginalWithTranslation
    val bodyTexts =
        post.content
            .visiblePostText(translated = isTranslated, showOriginal = showOriginal)
            .filter { !it.isEmpty }
    val cwTexts =
        post.contentWarning
            ?.visiblePostText(translated = isTranslated, showOriginal = showOriginal)
            ?.filter { !it.isEmpty }
            .orEmpty()
    return if (cwTexts.isNotEmpty() && (!appearance.expandContentWarning || bodyTexts.isEmpty())) {
        cwTexts
    } else {
        bodyTexts
    }
}

@Composable
public fun GalleryTimelineItem(
    item: UiTimelineV2?,
    modifier: Modifier = Modifier,
) {
    when (item) {
        is UiTimelineV2.Post -> {
            GalleryPostTile(post = item, modifier = modifier)
        }

        is UiTimelineV2.TimelinePostItem -> {
            GalleryPostTile(post = item.displayPost, modifier = modifier)
        }

        is UiTimelineV2.Feed -> {
            GalleryFeedTile(feed = item, modifier = modifier)
        }

        null -> {
            GalleryPlaceholderTile(modifier = modifier)
        }

        else -> {
            // Unsupported types in gallery mode — fall back to the regular renderer inside the tile.
            Box(
                modifier =
                    modifier
                        .fillMaxWidth()
                        .clip(GalleryTileShape)
                        .background(PlatformTheme.colorScheme.card),
            ) {
                CompositionLocalProvider(LocalEffectiveTimelineDisplayMode provides TimelineDisplayMode.Gallery) {
                    StatusItem(item = item)
                }
            }
        }
    }
}

@Composable
private fun GalleryPostTile(
    post: UiTimelineV2.Post,
    modifier: Modifier = Modifier,
) = CompositionLocalProvider(
    LocalStatusBackgroundColor provides
        PlatformTheme.colorScheme.card.compositeOver(LocalStatusBackgroundColor.current ?: PlatformTheme.colorScheme.background),
) {
    val uriHandler = LocalUriHandler.current
    val appearance = LocalTimelineAppearance.current
    var isMenuExpanded by remember(post.itemKey) { mutableStateOf(false) }
    val hasMedia = post.images.isNotEmpty() && appearance.showMedia
    val showText = !hasMedia || appearance.galleryContentDisplay.resolve(post.preferredShowGalleryContent)
    TimelineMediaMenuBox(
        expanded = isMenuExpanded,
        onExpandedChange = { isMenuExpanded = it },
        onClick = {
            post.onClicked.invoke(
                ClickContext(launcher = { uriHandler.openUri(it) }),
            )
        },
        modifier =
            modifier
                .fillMaxWidth()
                .clip(GalleryTileShape)
                .background(PlatformTheme.colorScheme.card),
        menu = {
            StatusActionsDropdownMenu(
                items = post.actions,
                expanded = isMenuExpanded,
                onDismissRequest = { isMenuExpanded = false },
            )
        },
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (hasMedia) {
                val firstMedia = post.images.first()
                CompositionLocalProvider(
                    LocalTimelineAppearance provides
                        appearance.copy(videoAutoplay = VideoAutoplay.NEVER),
                ) {
                    TimelineMediaMenuBox(
                        expanded = isMenuExpanded,
                        onExpandedChange = { isMenuExpanded = it },
                        onClick = {
                            post.openMedia(
                                index = 0,
                                launcher = uriHandler::openUri,
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        menu = {},
                    ) {
                        MediaItem(
                            media = firstMedia,
                            keepAspectRatio = true,
                        )
                    }
                }
            }
            if (showText) {
                val nonEmptyContent = resolveGalleryPostTextContent(post, appearance)
                if (nonEmptyContent.isNotEmpty()) {
                    val isBilingual = nonEmptyContent.size > 1
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(
                                    start = StatusComponentDefaults.horizontalPadding,
                                    end = StatusComponentDefaults.horizontalPadding,
                                    top = 8.dp,
                                    bottom = if (hasMedia) 4.dp else 8.dp,
                                ),
                        verticalArrangement = Arrangement.spacedBy(if (isBilingual) BilingualTextDefaults.Spacing else 4.dp),
                    ) {
                        nonEmptyContent.forEachIndexed { index, content ->
                            val isOriginalInBilingual = isBilingual && index == 0
                            RichText(
                                text = content,
                                textStyle =
                                    if (isOriginalInBilingual) {
                                        PlatformTheme.typography.postBody.asBilingualOriginal()
                                    } else {
                                        PlatformTheme.typography.postBody
                                    },
                                color =
                                    if (isOriginalInBilingual) {
                                        StatusComponentDefaults.secondaryColor
                                    } else {
                                        StatusComponentDefaults.contentColor
                                    },
                                modifier = Modifier.fillMaxWidth(),
                                maxLines = if (hasMedia) GALLERY_MEDIA_TEXT_MAX_LINES else GALLERY_TEXT_MAX_LINES,
                                postLineSpacing = LocalPostLineSpacing.current,
                            )
                            if (isOriginalInBilingual) {
                                BilingualDivider()
                            }
                        }
                    }
                }
            }
            GalleryBottomRow(
                avatar = post.user?.avatar,
                name =
                    post.user
                        ?.name
                        ?.raw
                        .orEmpty(),
                isCircle = true,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            start = StatusComponentDefaults.horizontalPadding,
                            end = StatusComponentDefaults.horizontalPadding,
                            top = 4.dp,
                            bottom = 8.dp,
                        ),
            )
        }
    }
}

@Composable
private fun GalleryFeedTile(
    feed: UiTimelineV2.Feed,
    modifier: Modifier = Modifier,
) {
    val uriHandler = LocalUriHandler.current
    val appearance = LocalTimelineAppearance.current
    val openArticleLabel = stringResource(Res.string.feed_open_article)
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(GalleryTileShape)
                .background(PlatformTheme.colorScheme.card)
                .clickable(onClickLabel = openArticleLabel) {
                    feed.onClicked.invoke(
                        ClickContext(launcher = { uriHandler.openUri(it) }),
                    )
                },
    ) {
        val media = feed.media
        val hasMedia = media != null && appearance.showMedia
        val showText = !hasMedia || appearance.galleryContentDisplay.resolve(feed.preferredShowGalleryContent)
        val showOriginal = appearance.aiConfig.showOriginalWithTranslation
        if (hasMedia) {
            MediaItem(
                media = media,
                modifier = Modifier.fillMaxWidth(),
                keepAspectRatio = true,
            )
        }
        if (hasMedia && showText) {
            val mediaTextTitle = feed.visibleTitle(showOriginal)?.takeIf { it.isNotBlank() }
            val mediaTextDescription = feed.visibleDescription(showOriginal)?.takeIf { it.isNotBlank() }
            if (mediaTextTitle != null || mediaTextDescription != null) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (mediaTextTitle != null) {
                        PlatformText(
                            text = mediaTextTitle,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = GALLERY_FEED_TITLE_MAX_LINES,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else if (mediaTextDescription != null) {
                        PlatformText(
                            text = mediaTextDescription,
                            style = PlatformTheme.typography.caption,
                            color = PlatformTheme.colorScheme.caption,
                            maxLines = GALLERY_MEDIA_TEXT_MAX_LINES,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        } else if (!hasMedia) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                feed.visibleTitle(showOriginal)?.takeIf { it.isNotBlank() }?.let {
                    PlatformText(
                        text = it,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = GALLERY_FEED_TITLE_MAX_LINES,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                feed.visibleDescription(showOriginal)?.takeIf { it.isNotBlank() }?.let {
                    PlatformText(
                        text = it,
                        style = PlatformTheme.typography.caption,
                        color = PlatformTheme.colorScheme.caption,
                        maxLines = GALLERY_FEED_DESC_MAX_LINES,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        GalleryBottomRow(
            avatar = feed.source.media,
            name = feed.source.name,
            isCircle = false,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 8.dp),
        )
    }
}

@Composable
private fun GalleryBottomRow(
    avatar: UiMedia.Image?,
    name: String,
    isCircle: Boolean,
    modifier: Modifier = Modifier,
) {
    val avatarSize = scaledAvatarSize(AvatarScaleRole.InlineMedium)
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isCircle) {
            AvatarComponent(
                data = avatar,
                size = avatarSize,
            )
        } else {
            NetworkImage(
                model = avatar,
                contentDescription = null,
                modifier =
                    Modifier
                        .size(avatarSize)
                        .clip(RoundedCornerShape(4.dp)),
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        PlatformText(
            text = name,
            style = if (isCircle) PlatformTheme.typography.postBody else PlatformTheme.typography.caption,
            fontWeight = if (isCircle) FontWeight.Bold else null,
            color = if (isCircle) StatusComponentDefaults.contentColor else Color.Unspecified,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun GalleryPlaceholderTile(modifier: Modifier = Modifier) {
    val avatarSize = scaledAvatarSize(AvatarScaleRole.InlineMedium)
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(GalleryTileShape)
                .background(PlatformTheme.colorScheme.card),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(120.dp)
                    .placeholder(true),
        )
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier =
                    Modifier
                        .size(avatarSize)
                        .clip(RoundedCornerShape(50))
                        .placeholder(true),
            )
            Spacer(modifier = Modifier.width(6.dp))
            PlatformText(
                text = "username",
                style = PlatformTheme.typography.caption,
                modifier = Modifier.placeholder(true),
            )
        }
    }
}
