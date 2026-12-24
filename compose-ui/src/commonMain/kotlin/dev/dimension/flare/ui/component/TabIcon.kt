package dev.dimension.flare.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.NullRequestData
import dev.dimension.flare.compose.ui.Res
import dev.dimension.flare.compose.ui.account_edit_add_field
import dev.dimension.flare.compose.ui.account_edit_avatar
import dev.dimension.flare.compose.ui.account_edit_banner
import dev.dimension.flare.compose.ui.account_edit_bio
import dev.dimension.flare.compose.ui.account_edit_choose_image
import dev.dimension.flare.compose.ui.account_edit_discard_confirm
import dev.dimension.flare.compose.ui.account_edit_discard_message
import dev.dimension.flare.compose.ui.account_edit_discard_title
import dev.dimension.flare.compose.ui.account_edit_display_name
import dev.dimension.flare.compose.ui.account_edit_enter_image_url
import dev.dimension.flare.compose.ui.account_edit_error_blank
import dev.dimension.flare.compose.ui.account_edit_error_invalid_date
import dev.dimension.flare.compose.ui.account_edit_error_invalid_url
import dev.dimension.flare.compose.ui.account_edit_error_too_long
import dev.dimension.flare.compose.ui.account_edit_none
import dev.dimension.flare.compose.ui.account_edit_reset
import dev.dimension.flare.compose.ui.account_edit_retry
import dev.dimension.flare.compose.ui.account_edit_save_failed
import dev.dimension.flare.compose.ui.account_edit_field_always_mark_nsfw
import dev.dimension.flare.compose.ui.account_edit_field_birthday
import dev.dimension.flare.compose.ui.account_edit_field_bot
import dev.dimension.flare.compose.ui.account_edit_field_cat
import dev.dimension.flare.compose.ui.account_edit_field_custom_fields
import dev.dimension.flare.compose.ui.account_edit_field_default_privacy
import dev.dimension.flare.compose.ui.account_edit_field_default_sensitive
import dev.dimension.flare.compose.ui.account_edit_field_discoverable
import dev.dimension.flare.compose.ui.account_edit_field_explorable
import dev.dimension.flare.compose.ui.account_edit_field_hide_online_status
import dev.dimension.flare.compose.ui.account_edit_field_key_placeholder
import dev.dimension.flare.compose.ui.account_edit_field_location
import dev.dimension.flare.compose.ui.account_edit_field_locked
import dev.dimension.flare.compose.ui.account_edit_field_lud16
import dev.dimension.flare.compose.ui.account_edit_field_name
import dev.dimension.flare.compose.ui.account_edit_field_nip05
import dev.dimension.flare.compose.ui.account_edit_field_pronouns
import dev.dimension.flare.compose.ui.account_edit_field_protected
import dev.dimension.flare.compose.ui.account_edit_field_value_placeholder
import dev.dimension.flare.compose.ui.account_edit_field_website
import dev.dimension.flare.compose.ui.account_edit_privacy_private
import dev.dimension.flare.compose.ui.account_edit_privacy_public
import dev.dimension.flare.compose.ui.account_edit_privacy_unlisted
import dev.dimension.flare.compose.ui.account_edit_profile
import dev.dimension.flare.compose.ui.account_edit_remove_image
import dev.dimension.flare.compose.ui.account_edit_save
import dev.dimension.flare.compose.ui.account_edit_section_account_options
import dev.dimension.flare.compose.ui.account_edit_section_account_settings
import dev.dimension.flare.compose.ui.account_edit_section_identity_links
import dev.dimension.flare.compose.ui.account_edit_section_posting_defaults
import dev.dimension.flare.compose.ui.account_edit_section_privacy
import dev.dimension.flare.compose.ui.account_edit_section_profile_fields
import dev.dimension.flare.compose.ui.account_edit_section_profile_info
import dev.dimension.flare.compose.ui.account_edit_title
import dev.dimension.flare.compose.ui.account_settings_title
import dev.dimension.flare.compose.ui.all_rss_feeds_title
import dev.dimension.flare.compose.ui.antenna_title
import dev.dimension.flare.compose.ui.bluesky_login_auth_factor_token_hint
import dev.dimension.flare.compose.ui.bluesky_login_fix_delegation_scopes_button
import dev.dimension.flare.compose.ui.bluesky_login_oauth_button
import dev.dimension.flare.compose.ui.bluesky_login_password_hint
import dev.dimension.flare.compose.ui.bluesky_login_use_password_button
import dev.dimension.flare.compose.ui.bluesky_login_username_hint
import dev.dimension.flare.compose.ui.cancel_button
import dev.dimension.flare.compose.ui.channel_title
import dev.dimension.flare.compose.ui.dm_list_title
import dev.dimension.flare.compose.ui.fanbox_recommended_creators_title
import dev.dimension.flare.compose.ui.fanbox_supported_title
import dev.dimension.flare.compose.ui.home_tab_bookmarks_title
import dev.dimension.flare.compose.ui.home_tab_discover_title
import dev.dimension.flare.compose.ui.home_tab_favorite_title
import dev.dimension.flare.compose.ui.home_tab_featured_title
import dev.dimension.flare.compose.ui.home_tab_feeds_title
import dev.dimension.flare.compose.ui.home_tab_following_title
import dev.dimension.flare.compose.ui.home_tab_for_you_title
import dev.dimension.flare.compose.ui.home_tab_home_title
import dev.dimension.flare.compose.ui.home_tab_list_title
import dev.dimension.flare.compose.ui.home_tab_me_title
import dev.dimension.flare.compose.ui.home_tab_notifications_title
import dev.dimension.flare.compose.ui.home_tab_popular_title
import dev.dimension.flare.compose.ui.illustrations_title
import dev.dimension.flare.compose.ui.liked_title
import dev.dimension.flare.compose.ui.login_button
import dev.dimension.flare.compose.ui.manga_title
import dev.dimension.flare.compose.ui.mastodon_tab_local_title
import dev.dimension.flare.compose.ui.mastodon_tab_public_title
import dev.dimension.flare.compose.ui.media_title
import dev.dimension.flare.compose.ui.mixed_timeline_title
import dev.dimension.flare.compose.ui.nostr_login_account_hint
import dev.dimension.flare.compose.ui.nostr_login_amber_button
import dev.dimension.flare.compose.ui.nostr_login_qr_button
import dev.dimension.flare.compose.ui.nostr_login_title
import dev.dimension.flare.compose.ui.nostr_manage_relays
import dev.dimension.flare.compose.ui.pixiv_private_favourites_title
import dev.dimension.flare.compose.ui.pixiv_private_following_title
import dev.dimension.flare.compose.ui.pixiv_ranking_day_ai_title
import dev.dimension.flare.compose.ui.pixiv_ranking_day_female_title
import dev.dimension.flare.compose.ui.pixiv_ranking_day_male_title
import dev.dimension.flare.compose.ui.pixiv_ranking_day_manga_title
import dev.dimension.flare.compose.ui.pixiv_ranking_day_r18_ai_title
import dev.dimension.flare.compose.ui.pixiv_ranking_day_r18_title
import dev.dimension.flare.compose.ui.pixiv_ranking_month_title
import dev.dimension.flare.compose.ui.pixiv_ranking_week_original_title
import dev.dimension.flare.compose.ui.pixiv_ranking_week_r18_title
import dev.dimension.flare.compose.ui.pixiv_ranking_week_rookie_title
import dev.dimension.flare.compose.ui.pixiv_ranking_week_title
import dev.dimension.flare.compose.ui.plugin_login_qr_new_code
import dev.dimension.flare.compose.ui.plugin_login_qr_retry_save
import dev.dimension.flare.compose.ui.posts_title
import dev.dimension.flare.compose.ui.posts_with_replies_title
import dev.dimension.flare.compose.ui.profile_tab_articles
import dev.dimension.flare.compose.ui.profile_tab_clips
import dev.dimension.flare.compose.ui.profile_tab_gallery
import dev.dimension.flare.compose.ui.profile_tab_highlights
import dev.dimension.flare.compose.ui.profile_tab_novels
import dev.dimension.flare.compose.ui.profile_tab_original
import dev.dimension.flare.compose.ui.profile_tab_pages
import dev.dimension.flare.compose.ui.profile_tab_plans
import dev.dimension.flare.compose.ui.profile_tab_starter_packs
import dev.dimension.flare.compose.ui.profile_tab_videos
import dev.dimension.flare.compose.ui.rss_title
import dev.dimension.flare.compose.ui.search_filter_latest
import dev.dimension.flare.compose.ui.search_filter_realtime
import dev.dimension.flare.compose.ui.search_filter_top
import dev.dimension.flare.compose.ui.search_tab_creators
import dev.dimension.flare.compose.ui.search_tab_hashtags
import dev.dimension.flare.compose.ui.search_tab_users
import dev.dimension.flare.compose.ui.service_select_next_button
import dev.dimension.flare.compose.ui.settings_title
import dev.dimension.flare.compose.ui.social_title
import dev.dimension.flare.compose.ui.status_detail_all_reactions
import dev.dimension.flare.compose.ui.status_detail_by_popularity
import dev.dimension.flare.compose.ui.status_detail_by_time
import dev.dimension.flare.compose.ui.status_detail_comments
import dev.dimension.flare.compose.ui.status_detail_liked_by
import dev.dimension.flare.compose.ui.status_detail_likes
import dev.dimension.flare.compose.ui.status_detail_oldest
import dev.dimension.flare.compose.ui.status_detail_quotes
import dev.dimension.flare.compose.ui.status_detail_reactions
import dev.dimension.flare.compose.ui.status_detail_recency
import dev.dimension.flare.compose.ui.status_detail_relevance
import dev.dimension.flare.compose.ui.status_detail_replies
import dev.dimension.flare.compose.ui.status_detail_reposted_by
import dev.dimension.flare.compose.ui.tab_settings_default
import dev.dimension.flare.compose.ui.tab_settings_filter_repost
import dev.dimension.flare.compose.ui.weibo_friends_circle_title
import dev.dimension.flare.compose.ui.weibo_private_following_title
import dev.dimension.flare.data.model.IconType
import dev.dimension.flare.data.model.ProxyRef
import dev.dimension.flare.data.model.tab.UiTimelineTabItem
import dev.dimension.flare.model.AccountType
import dev.dimension.flare.ui.component.platform.PlatformText
import dev.dimension.flare.ui.component.platform.PlatformTextStyle
import dev.dimension.flare.ui.model.UiIcon
import dev.dimension.flare.ui.model.UiStrings
import dev.dimension.flare.ui.model.UiText
import dev.dimension.flare.ui.model.onLoading
import dev.dimension.flare.ui.model.onSuccess
import dev.dimension.flare.ui.model.toUiImage
import dev.dimension.flare.ui.presenter.home.FavIconPresenter
import dev.dimension.flare.ui.presenter.home.UserPresenter
import dev.dimension.flare.ui.presenter.invoke
import dev.dimension.flare.ui.theme.PlatformContentColor
import dev.dimension.flare.ui.theme.PlatformTheme
import moe.tlaster.precompose.molecule.producePresenter
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private val FavIconShape = RoundedCornerShape(4.dp)

public val LocalExternalTextResolver: androidx.compose.runtime.ProvidableCompositionLocal<(UiText.ExternalRef) -> String> =
    staticCompositionLocalOf { { text: UiText.ExternalRef -> text.fallbackText() } }

@Composable
public fun UiText.resolveText(): String =
    when (this) {
        is UiText.Localized -> stringResource(string.res)
        is UiText.Raw -> string
        is UiText.ExternalRef -> LocalExternalTextResolver.current(this)
    }

@Composable
public fun Text(
    text: UiText,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    style: TextStyle = PlatformTextStyle.current,
) {
    PlatformText(
        text =
            text.resolveText(),
        modifier = modifier,
        color = color,
        fontSize = fontSize,
        style = style,
        maxLines = 1,
    )
}

@Composable
public fun TabIcon(
    tabItem: UiTimelineTabItem,
    icon: IconType = tabItem.icon,
    title: UiText = tabItem.title,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    iconOnly: Boolean = false,
    color: Color = PlatformContentColor.current,
) {
    TabIcon(
        icon = icon,
        title = title,
        modifier = modifier,
        size = size,
        iconOnly = iconOnly,
        color = color,
    )
}

@Composable
public fun TabIcon(
    icon: IconType,
    title: UiText,
    modifier: Modifier = Modifier,
    iconOnly: Boolean = false,
    color: Color = PlatformContentColor.current,
    size: Dp = 24.dp,
) {
    TabIcon(icon, title.resolveText(), modifier, iconOnly, color, size)
}

@Composable
public fun TabIcon(
    icon: IconType,
    contentDescription: String? = null,
    modifier: Modifier = Modifier,
    iconOnly: Boolean = false,
    color: Color = PlatformContentColor.current,
    size: Dp = 24.dp,
    fitHeight: Boolean = false,
) {
    when (icon) {
        is IconType.Avatar -> {
            val userState by producePresenter(key = "avatar:${icon.accountKey}") {
                remember(icon.accountKey) {
                    UserPresenter(
                        AccountType.Specific(icon.accountKey),
                        icon.accountKey,
                    )
                }.invoke()
            }
            userState.user
                .onSuccess {
                    AvatarComponent(it.avatar, size = size, modifier = modifier)
                }.onLoading {
                    AvatarComponent(null, size = size, modifier = modifier.placeholder(true))
                }
        }

        is IconType.Material -> {
            TabMaterialIcon(
                icon = icon.icon,
                contentDescription = contentDescription,
                size = size,
                fitHeight = fitHeight,
                color = color,
                modifier = modifier,
            )
        }

        is IconType.Mixed -> {
            if (iconOnly) {
                TabMaterialIcon(
                    icon = icon.icon,
                    contentDescription = contentDescription,
                    size = size,
                    fitHeight = fitHeight,
                    color = color,
                    modifier = modifier,
                )
            } else {
                val userState by producePresenter(key = "avatar:${icon.accountKey}") {
                    remember(icon.accountKey) {
                        UserPresenter(
                            AccountType.Specific(icon.accountKey),
                            icon.accountKey,
                        )
                    }.invoke()
                }
                Box(
                    modifier = modifier,
                ) {
                    userState.user
                        .onSuccess {
                            AvatarComponent(it.avatar, size = size)
                        }.onLoading {
                            AvatarComponent(
                                null,
                                size = size,
                                modifier = Modifier.placeholder(true),
                            )
                        }
                    FAIcon(
                        imageVector = icon.icon.toImageVector(),
                        contentDescription = contentDescription,
                        modifier =
                            Modifier
                                .size(size / 2)
                                .align(Alignment.BottomEnd)
                                .background(PlatformTheme.colorScheme.card, shape = CircleShape)
                                .padding(2.dp),
                    )
                }
            }
        }

        is IconType.Url -> {
            val media =
                if (icon.pluginId == null) {
                    remember(icon) { icon.image }
                } else {
                    key(icon) { remember { icon.observeImage() }.collectAsState(initial = null).value }
                }
            val fallback = icon.fallback
            if (fallback == null) {
                NetworkImage(
                    media,
                    contentDescription = contentDescription,
                    modifier =
                        modifier
                            .size(size)
                            .clip(FavIconShape),
                    contentScale = ContentScale.Fit,
                )
            } else {
                val allowHardware = LocalNetworkImageAllowHardware.current
                val shareObserver = shareImageObserver(media?.url)
                val placeholderColor = PlatformTheme.colorScheme.outline
                val request = rememberMediaImageRequest(media, crossfade = allowHardware && shareObserver == null)
                var failed by remember(icon.url, request) { mutableStateOf(false) }
                if (failed || media == null) {
                    TabMaterialIcon(
                        icon = fallback,
                        contentDescription = contentDescription,
                        size = size,
                        fitHeight = fitHeight,
                        color = color,
                        modifier = modifier,
                    )
                } else {
                    AsyncImage(
                        onLoading = shareObserver,
                        onSuccess = shareObserver,
                        onError = { state ->
                            if (state.result.request.data != NullRequestData) {
                                failed = true
                            }
                            shareObserver?.invoke(state)
                        },
                        model = request,
                        contentDescription = contentDescription,
                        contentScale = ContentScale.Crop,
                        placeholder = remember(placeholderColor) { ColorPainter(placeholderColor) },
                        modifier =
                            modifier
                                .size(size)
                                .clip(FavIconShape),
                    )
                }
            }
        }

        is IconType.FavIcon -> {
            FavIcon(icon.host, modifier, contentDescription?.let(UiText::Raw), size)
        }
    }
}

@Composable
private fun TabMaterialIcon(
    icon: UiIcon,
    contentDescription: String?,
    size: Dp,
    fitHeight: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
) {
    if (fitHeight) {
        FAIcon(
            imageVector = icon.toImageVector(),
            contentDescription = contentDescription,
            height = size,
            modifier = modifier,
            tint = color,
        )
    } else {
        FAIcon(
            imageVector = icon.toImageVector(),
            contentDescription = contentDescription,
            modifier = modifier.size(size),
            tint = color,
        )
    }
}

@Composable
public fun FavIcon(
    host: String,
    modifier: Modifier = Modifier,
    title: UiText? = null,
    size: Dp = 24.dp,
) {
    val iconState by producePresenter(key = "fav:$host") {
        remember(host) {
            FavIconPresenter(
                host,
            )
        }.invoke()
    }
    iconState
        .onSuccess {
            NetworkImage(
                it.toUiImage(proxy = ProxyRef.Global),
                contentDescription = title?.resolveText(),
                modifier =
                    modifier
                        .size(size)
                        .clip(FavIconShape),
                contentScale = ContentScale.Fit,
            )
        }.onLoading {
            Box(
                modifier =
                    modifier
                        .size(size)
                        .clip(FavIconShape)
                        .placeholder(true),
            ) {
            }
        }
}

internal val UiStrings.res: StringResource
    get() =
        when (this) {
            UiStrings.Default -> Res.string.tab_settings_default

            UiStrings.Home -> Res.string.home_tab_home_title

            UiStrings.Notifications -> Res.string.home_tab_notifications_title

            UiStrings.Discover -> Res.string.home_tab_discover_title

            UiStrings.Me -> Res.string.home_tab_me_title

            UiStrings.Settings -> Res.string.settings_title

            UiStrings.MastodonLocal -> Res.string.mastodon_tab_local_title

            UiStrings.MastodonPublic -> Res.string.mastodon_tab_public_title

            UiStrings.Featured -> Res.string.home_tab_featured_title

            UiStrings.ForYou -> Res.string.home_tab_for_you_title

            UiStrings.Popular -> Res.string.home_tab_popular_title

            UiStrings.Bookmark -> Res.string.home_tab_bookmarks_title

            UiStrings.Favourite -> Res.string.home_tab_favorite_title

            UiStrings.Following -> Res.string.home_tab_following_title

            UiStrings.List -> Res.string.home_tab_list_title

            UiStrings.Feeds -> Res.string.home_tab_feeds_title

            UiStrings.DirectMessage -> Res.string.dm_list_title

            UiStrings.Rss -> Res.string.rss_title

            UiStrings.Social -> Res.string.social_title

            UiStrings.Antenna -> Res.string.antenna_title

            UiStrings.MixedTimeline -> Res.string.mixed_timeline_title

            UiStrings.Liked -> Res.string.liked_title

            UiStrings.AllRssFeeds -> Res.string.all_rss_feeds_title

            UiStrings.Posts -> Res.string.posts_title

            UiStrings.PostsWithReplies -> Res.string.posts_with_replies_title

            UiStrings.Highlights -> Res.string.profile_tab_highlights

            UiStrings.Reposts -> Res.string.tab_settings_filter_repost

            UiStrings.Comments -> Res.string.status_detail_comments

            UiStrings.ByPopularity -> Res.string.status_detail_by_popularity

            UiStrings.ByTime -> Res.string.status_detail_by_time

            UiStrings.Replies -> Res.string.status_detail_replies

            UiStrings.Quotes -> Res.string.status_detail_quotes

            UiStrings.Relevance -> Res.string.status_detail_relevance

            UiStrings.Recency -> Res.string.status_detail_recency

            UiStrings.Likes -> Res.string.status_detail_likes

            UiStrings.Oldest -> Res.string.status_detail_oldest

            UiStrings.RepostedBy -> Res.string.status_detail_reposted_by

            UiStrings.LikedBy -> Res.string.status_detail_liked_by

            UiStrings.Reactions -> Res.string.status_detail_reactions

            UiStrings.AllReactions -> Res.string.status_detail_all_reactions

            UiStrings.Users -> Res.string.search_tab_users

            UiStrings.Hashtags -> Res.string.search_tab_hashtags

            UiStrings.Top -> Res.string.search_filter_top

            UiStrings.Latest -> Res.string.search_filter_latest

            UiStrings.Creators -> Res.string.search_tab_creators

            UiStrings.Realtime -> Res.string.search_filter_realtime

            UiStrings.Articles -> Res.string.profile_tab_articles

            UiStrings.WeiboFriendsCircle -> Res.string.weibo_friends_circle_title

            UiStrings.WeiboPrivateFollowing -> Res.string.weibo_private_following_title

            UiStrings.Media -> Res.string.media_title

            UiStrings.Channel -> Res.string.channel_title

            UiStrings.Login -> Res.string.login_button

            UiStrings.Verify -> Res.string.login_button

            UiStrings.Cancel -> Res.string.cancel_button

            UiStrings.Next -> Res.string.service_select_next_button

            UiStrings.Username -> Res.string.bluesky_login_username_hint

            UiStrings.Password -> Res.string.bluesky_login_password_hint

            UiStrings.Otp -> Res.string.bluesky_login_auth_factor_token_hint

            UiStrings.OAuthLogin -> Res.string.bluesky_login_oauth_button

            UiStrings.PasswordLogin -> Res.string.bluesky_login_use_password_button

            UiStrings.QrConnect -> Res.string.nostr_login_qr_button

            UiStrings.QrLoginNewCode -> Res.string.plugin_login_qr_new_code

            UiStrings.QrLoginRetrySave -> Res.string.plugin_login_qr_retry_save

            UiStrings.CredentialImport -> Res.string.nostr_login_title

            UiStrings.ExternalSigner -> Res.string.nostr_login_amber_button

            UiStrings.WebCookieLogin -> Res.string.login_button

            UiStrings.NostrLoginAccount -> Res.string.nostr_login_account_hint

            UiStrings.PixivRankingWeek -> Res.string.pixiv_ranking_week_title

            UiStrings.PixivRankingMonth -> Res.string.pixiv_ranking_month_title

            UiStrings.PixivRankingDayMale -> Res.string.pixiv_ranking_day_male_title

            UiStrings.PixivRankingDayFemale -> Res.string.pixiv_ranking_day_female_title

            UiStrings.PixivRankingWeekOriginal -> Res.string.pixiv_ranking_week_original_title

            UiStrings.PixivRankingWeekRookie -> Res.string.pixiv_ranking_week_rookie_title

            UiStrings.PixivRankingDayManga -> Res.string.pixiv_ranking_day_manga_title

            UiStrings.PixivRankingDayAi -> Res.string.pixiv_ranking_day_ai_title

            UiStrings.PixivRankingDayR18 -> Res.string.pixiv_ranking_day_r18_title

            UiStrings.PixivRankingWeekR18 -> Res.string.pixiv_ranking_week_r18_title

            UiStrings.PixivRankingDayR18Ai -> Res.string.pixiv_ranking_day_r18_ai_title

            UiStrings.Illustrations -> Res.string.illustrations_title

            UiStrings.Manga -> Res.string.manga_title

            UiStrings.FanboxSupported -> Res.string.fanbox_supported_title

            UiStrings.FanboxRecommendedCreators -> Res.string.fanbox_recommended_creators_title

            UiStrings.PixivPrivateFollowing -> Res.string.pixiv_private_following_title

            UiStrings.PixivPrivateBookmarks,
            UiStrings.PixivPrivateFavourites,
            -> Res.string.pixiv_private_favourites_title

            UiStrings.BlueskyFixDelegationScopes -> Res.string.bluesky_login_fix_delegation_scopes_button

            UiStrings.AccountEditTitle -> Res.string.account_edit_title

            UiStrings.AccountSettingsTitle -> Res.string.account_settings_title

            UiStrings.AccountEditProfile -> Res.string.account_edit_profile

            UiStrings.AccountEditSave -> Res.string.account_edit_save

            UiStrings.AccountEditDiscardTitle -> Res.string.account_edit_discard_title

            UiStrings.AccountEditDiscardMessage -> Res.string.account_edit_discard_message

            UiStrings.AccountEditDiscardConfirm -> Res.string.account_edit_discard_confirm

            UiStrings.AccountEditDisplayName -> Res.string.account_edit_display_name

            UiStrings.AccountEditBio -> Res.string.account_edit_bio

            UiStrings.AccountEditAvatar -> Res.string.account_edit_avatar

            UiStrings.AccountEditBanner -> Res.string.account_edit_banner

            UiStrings.AccountEditChooseImage -> Res.string.account_edit_choose_image

            UiStrings.AccountEditEnterImageUrl -> Res.string.account_edit_enter_image_url

            UiStrings.AccountEditRemoveImage -> Res.string.account_edit_remove_image

            UiStrings.AccountEditSectionProfileInfo -> Res.string.account_edit_section_profile_info

            UiStrings.AccountEditSectionProfileFields -> Res.string.account_edit_section_profile_fields

            UiStrings.AccountEditSectionIdentityLinks -> Res.string.account_edit_section_identity_links

            UiStrings.AccountEditSectionAccountOptions -> Res.string.account_edit_section_account_options

            UiStrings.AccountEditSectionPostingDefaults -> Res.string.account_edit_section_posting_defaults

            UiStrings.AccountEditSectionPrivacy -> Res.string.account_edit_section_privacy

            UiStrings.AccountEditSectionAccountSettings -> Res.string.account_edit_section_account_settings

            UiStrings.AccountEditFieldLocation -> Res.string.account_edit_field_location

            UiStrings.AccountEditFieldWebsite -> Res.string.account_edit_field_website

            UiStrings.AccountEditFieldBirthday -> Res.string.account_edit_field_birthday

            UiStrings.AccountEditFieldName -> Res.string.account_edit_field_name

            UiStrings.AccountEditFieldNip05 -> Res.string.account_edit_field_nip05

            UiStrings.AccountEditFieldLud16 -> Res.string.account_edit_field_lud16

            UiStrings.AccountEditFieldPronouns -> Res.string.account_edit_field_pronouns

            UiStrings.AccountEditFieldLocked -> Res.string.account_edit_field_locked

            UiStrings.AccountEditFieldBot -> Res.string.account_edit_field_bot

            UiStrings.AccountEditFieldCat -> Res.string.account_edit_field_cat

            UiStrings.AccountEditFieldDiscoverable -> Res.string.account_edit_field_discoverable

            UiStrings.AccountEditFieldExplorable -> Res.string.account_edit_field_explorable

            UiStrings.AccountEditFieldHideOnlineStatus -> Res.string.account_edit_field_hide_online_status

            UiStrings.AccountEditFieldAlwaysMarkNsfw -> Res.string.account_edit_field_always_mark_nsfw

            UiStrings.AccountEditFieldDefaultPrivacy -> Res.string.account_edit_field_default_privacy

            UiStrings.AccountEditFieldDefaultSensitive -> Res.string.account_edit_field_default_sensitive

            UiStrings.AccountEditFieldProtected -> Res.string.account_edit_field_protected

            UiStrings.AccountEditFieldCustomFields -> Res.string.account_edit_field_custom_fields

            UiStrings.AccountEditFieldKeyPlaceholder -> Res.string.account_edit_field_key_placeholder

            UiStrings.AccountEditFieldValuePlaceholder -> Res.string.account_edit_field_value_placeholder

            UiStrings.AccountEditAddField -> Res.string.account_edit_add_field

            UiStrings.AccountEditPrivacyPublic -> Res.string.account_edit_privacy_public

            UiStrings.AccountEditPrivacyUnlisted -> Res.string.account_edit_privacy_unlisted

            UiStrings.AccountEditPrivacyPrivate -> Res.string.account_edit_privacy_private

            UiStrings.NostrManageRelays -> Res.string.nostr_manage_relays

            UiStrings.AccountEditErrorTooLong -> Res.string.account_edit_error_too_long

            UiStrings.AccountEditErrorBlank -> Res.string.account_edit_error_blank

            UiStrings.AccountEditErrorInvalidUrl -> Res.string.account_edit_error_invalid_url

            UiStrings.AccountEditErrorInvalidDate -> Res.string.account_edit_error_invalid_date

            UiStrings.AccountEditReset -> Res.string.account_edit_reset

            UiStrings.AccountEditNone -> Res.string.account_edit_none

            UiStrings.AccountEditRetry -> Res.string.account_edit_retry

            UiStrings.AccountEditSaveFailed -> Res.string.account_edit_save_failed

            UiStrings.Videos -> Res.string.profile_tab_videos

            UiStrings.Original -> Res.string.profile_tab_original

            UiStrings.Gallery -> Res.string.profile_tab_gallery

            UiStrings.Novels -> Res.string.profile_tab_novels

            UiStrings.StarterPacks -> Res.string.profile_tab_starter_packs

            UiStrings.Clips -> Res.string.profile_tab_clips

            UiStrings.Pages -> Res.string.profile_tab_pages

            UiStrings.Plans -> Res.string.profile_tab_plans
        }
