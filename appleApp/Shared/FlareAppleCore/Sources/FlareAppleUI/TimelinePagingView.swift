import SwiftUI
import KotlinSharedUI
import FlareAppleCore

extension EnvironmentValues {
    @Entry var timelineGalleryFallback = false
}

public struct TimelinePagingContent: View {
    private let data: PagingState<UiTimelineV2>
    private let detailStatusKey: MicroBlogKey?
    private let loadingCount: Int
    private let contentMaxWidth: CGFloat?
    private let contentHorizontalPadding: CGFloat

    public init(
        data: PagingState<UiTimelineV2>,
        detailStatusKey: MicroBlogKey? = nil,
        loadingCount: Int = 5,
        contentMaxWidth: CGFloat? = nil,
        contentHorizontalPadding: CGFloat = 0
    ) {
        self.data = data
        self.detailStatusKey = detailStatusKey
        self.loadingCount = loadingCount
        self.contentMaxWidth = contentMaxWidth
        self.contentHorizontalPadding = contentHorizontalPadding
    }

    public var body: some View {
        switch onEnum(of: data) {
        case .empty:
            contentLayout {
                ListEmptyView()
            }
        case .error(let error):
            contentLayout {
                ListErrorView(error: error.error) {
                    _ = error.onRetry()
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .center)
            }
        case .loading:
            ForEach(0..<loadingCount, id: \.self) { index in
                contentLayout {
                    loadingRow(index: index, totalCount: loadingCount)
                }
            }
        case .success(let success):
            successContent(success)
        }
    }

    @ViewBuilder
    private func successContent(_ success: PagingStateSuccess<UiTimelineV2>) -> some View {
        let count = Int(success.itemCount)
        let rows = TimelinePagingRows(success: success, count: count)
        ForEach(rows) { row in
            contentLayout {
                TimelinePagingRowView(
                    row: row,
                    totalCount: count,
                    detailStatusKey: detailStatusKey,
                    onDisplay: { index in
                        _ = success.get(index: Int32(index))
                    }
                )
            }
        }

        switch onEnum(of: success.appendState) {
        case .error(let error):
            contentLayout {
                ListErrorView(error: error.error) {
                    success.retry()
                }
                .frame(maxWidth: .infinity, alignment: .center)
            }
        case .loading:
            contentLayout {
                ProgressView()
                    .padding(.horizontal, 16)
                    .padding(.vertical, 8)
                    .frame(maxWidth: .infinity, alignment: .center)
            }
        case .notLoading:
            EmptyView()
        }
    }

    private func loadingRow(index: Int, totalCount: Int) -> some View {
        AdaptiveTimelineCard(index: index, totalCount: totalCount) {
            TimelinePlaceholderView()
                .padding(.horizontal, TimelineHorizontalInsets.content)
                .padding(.top, StatusPostLayoutMetrics.topPadding)
                .padding(.bottom, StatusPostLayoutMetrics.bottomPaddingWithoutActions)
        }
    }

    @ViewBuilder
    private func contentLayout<Content: View>(
        @ViewBuilder content: () -> Content
    ) -> some View {
        if let contentMaxWidth {
            content()
                .frame(maxWidth: contentMaxWidth, alignment: .leading)
                .padding(.horizontal, contentHorizontalPadding)
        } else if contentHorizontalPadding > 0 {
            content()
                .padding(.horizontal, contentHorizontalPadding)
        } else {
            content()
        }
    }
}

public struct TimelinePagingListContent: View {
    private let data: PagingState<UiTimelineV2>
    private let detailStatusKey: MicroBlogKey?
    private let loadingCount: Int

    public init(
        data: PagingState<UiTimelineV2>,
        detailStatusKey: MicroBlogKey? = nil,
        loadingCount: Int = 5
    ) {
        self.data = data
        self.detailStatusKey = detailStatusKey
        self.loadingCount = loadingCount
    }

    public var body: some View {
        TimelinePagingContent(
            data: data,
            detailStatusKey: detailStatusKey,
            loadingCount: loadingCount
        )
        .listRowSeparator(.hidden)
        .listRowInsets(.init(top: 0, leading: 0, bottom: 0, trailing: 0))
        .flareTextBackground(.flareSystemGroupedBackground)
        .listRowBackground(Color.clear)
    }
}

private struct TimelinePagingRow: Identifiable {
    let id: String
    let index: Int
    let item: UiTimelineV2?
}

private struct TimelinePagingRowView: View {
    @Environment(\.timelineAppearance.postActionStyle) private var postActionStyle
    @Environment(\.timelineAppearance.postActionLayout) private var postActionLayout
    let row: TimelinePagingRow
    let totalCount: Int
    let detailStatusKey: MicroBlogKey?
    let onDisplay: (Int) -> Void

    var body: some View {
        Group {
            if let item = row.item {
                let post = item.timelineContentPost
                let bottomPadding: CGFloat = if let post {
                    StatusPostLayoutMetrics.bottomPadding(
                        showsActions: StatusPostLayoutMetrics.hasVisiblePostActions(
                            actions: Array(post.actions),
                            postActionStyle: postActionStyle,
                            postActionLayout: postActionLayout,
                            isDetail: detailStatusKey == post.statusKey
                        )
                    )
                } else {
                    8
                }
                AdaptiveTimelineCard(index: row.index, totalCount: totalCount) {
                    TimelineView(data: item, detailStatusKey: detailStatusKey)
                        .padding(.horizontal, TimelineHorizontalInsets.content)
                        .padding(.top, post == nil ? 8 : StatusPostLayoutMetrics.topPadding)
                        .padding(.bottom, bottomPadding)
                }
            } else {
                AdaptiveTimelineCard(index: row.index, totalCount: totalCount) {
                    TimelinePlaceholderView()
                        .padding(.horizontal, TimelineHorizontalInsets.content)
                        .padding(.top, StatusPostLayoutMetrics.topPadding)
                        .padding(.bottom, StatusPostLayoutMetrics.bottomPaddingWithoutActions)
                }
            }
        }
        .timelineReadingItem(row.item)
        .onAppear {
            onDisplay(row.index)
        }
    }
}

private struct TimelinePagingRows: @MainActor RandomAccessCollection {
    let success: PagingStateSuccess<UiTimelineV2>
    let count: Int

    var startIndex: Int { 0 }
    var endIndex: Int { count }

    func index(after index: Int) -> Int { index + 1 }
    func index(before index: Int) -> Int { index - 1 }
    func index(_ index: Int, offsetBy distance: Int) -> Int { index + distance }
    func distance(from start: Int, to end: Int) -> Int { end - start }

    subscript(position: Int) -> TimelinePagingRow {
        let item = success.peek(index: Int32(position))
        return TimelinePagingRow(
            id: item?.itemKey ?? "placeholder-\(position)",
            index: position,
            item: item
        )
    }
}

public struct TimelineGalleryItemView: View {
    @Environment(\.openURL) private var openURL
    @Environment(\.timelineAppearance.showMedia) private var showMedia
    @Environment(\.timelineAppearance.galleryContentDisplay) private var galleryContentDisplay
    @Environment(\.timelineAppearance.expandContentWarning) private var expandContentWarning
    @Environment(\.timelineAppearance.showSensitiveContent) private var showSensitiveContent
    @Environment(\.translateConfig) private var translateConfig
    @Environment(\.timelineMediaOpenAction) private var timelineMediaOpenAction
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    private let item: UiTimelineV2?
    private let placeholderVariant: Int
    private let onOpenMedia: ((UiTimelineV2.Post, UiMedia) -> Void)?

    public init(
        item: UiTimelineV2?,
        placeholderVariant: Int = 0,
        onOpenMedia: ((UiTimelineV2.Post, UiMedia) -> Void)? = nil
    ) {
        self.item = item
        self.placeholderVariant = placeholderVariant
        self.onOpenMedia = onOpenMedia
    }

    public var body: some View {
        Group {
            if let item {
                switch onEnum(of: item) {
                case .post(let post):
                    postTile(post)
                case .timelinePostItem:
                    if let post = item.timelineContentPost {
                        postTile(post)
                    } else {
                        fallbackTile(item)
                    }
                case .feed(let feed):
                    feedTile(feed)
                default:
                    fallbackTile(item)
                }
            } else {
                placeholderTile
            }
        }
        .flareTextBackground(.flareSecondarySystemGroupedBackground)
        .background(Color.flareSecondarySystemGroupedBackground, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        .overlay {
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .stroke(Color.flareSeparator.opacity(0.45), lineWidth: 1)
        }
        .contentShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    @ViewBuilder
    private func postTile(_ post: UiTimelineV2.Post) -> some View {
        let hasMedia = showMedia && post.images.first != nil
        let showText = !hasMedia || galleryContentDisplay.resolve(preferred: post.preferredShowGalleryContent)
        let contents = showText
            ? resolveGalleryPostTextContent(
                post: post,
                showOriginalWithTranslation: translateConfig.showOriginalWithTranslation,
                expandContentWarning: expandContentWarning
            )
            : []
        let isBilingual = contents.count > 1
        VStack(alignment: .leading, spacing: 0) {
            if hasMedia, let media = post.images.first {
                MediaView(data: media, allowsAutoplay: !post.sensitive || showSensitiveContent)
                    .aspectRatio(CGFloat(max(media.aspectRatio ?? 1, 0.3)), contentMode: .fit)
                    .clipped()
                    .highPriorityGesture(
                        TapGesture().onEnded {
                            handleMediaTap(post: post, media: media)
                        }
                    )
            }
            if showText && !contents.isEmpty {
                VStack(alignment: .leading, spacing: isBilingual ? BilingualStyleMetrics.spacing : 4) {
                    ForEach(Array(contents.enumerated()), id: \.offset) { index, content in
                        let isOriginalInBilingual = isBilingual && index == 0
                        RichText(text: content)
                            .font(isOriginalInBilingual ? .footnote : .subheadline)
                            #if os(iOS)
                            .postRichTextLineSpacing(
                                fontSize: isOriginalInBilingual ? 13 : 15,
                                relativeTo: isOriginalInBilingual ? .footnote : .subheadline
                            )
                            #else
                            .lineSpacing(1)
                            #endif
                            .lineLimit(hasMedia ? 2 : 5)
                            .if(isOriginalInBilingual) { view in
                                view.bilingualOriginalStyle()
                            }
                        if isOriginalInBilingual {
                            BilingualDividerView()
                        }
                    }
                }
                .padding(.top, 8)
                .padding(.horizontal, 8)
                .padding(.bottom, hasMedia ? 4 : 8)
            }

            if let user = post.user {
                let avatarSize = AvatarScaleRole.inlineMedium.scaledSize(for: dynamicTypeSize)
                HStack(spacing: 6) {
                    AvatarView(data: user.avatar)
                        .frame(width: avatarSize, height: avatarSize)
                    RichText(text: user.name)
                        .font(.caption)
                        .lineLimit(1)
                }
                .padding(.horizontal, 8)
                .padding(.top, 4)
                .padding(.bottom, 8)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .contextMenu {
            StatusActionsView(data: post.actions, useText: true, allowSpacer: false)
        }
        .onTapGesture {
            post.onClicked(ClickContext(launcher: AppleUriLauncher(openUrl: openURL)))
        }
    }

    private func handleMediaTap(post: UiTimelineV2.Post, media: UiMedia) {
        if post.mediaClickPolicy == .openPostClickEvent {
            post.onClicked(ClickContext(launcher: AppleUriLauncher(openUrl: openURL)))
        } else if let onOpenMedia {
            onOpenMedia(post, media)
        } else if let timelineMediaOpenAction {
            let medias = Array(post.images)
            let index = medias.firstIndex { $0.url == media.url } ?? 0
            timelineMediaOpenAction(post, media, index)
        } else {
            post.onClicked(ClickContext(launcher: AppleUriLauncher(openUrl: openURL)))
        }
    }

    @ViewBuilder
    private func feedTile(_ feed: UiTimelineV2.Feed) -> some View {
        let hasMedia = showMedia && feed.media != nil
        let showText = !hasMedia || galleryContentDisplay.resolve(preferred: feed.preferredShowGalleryContent)
        VStack(alignment: .leading, spacing: 0) {
            if hasMedia, let media = feed.media {
                NetworkImage(data: media)
                    .aspectRatio(CGFloat(max(media.aspectRatio, 0.3)), contentMode: .fit)
                    .clipped()
            }
            if hasMedia && showText,
               let mediaText = resolveGalleryFeedMediaText(
                   feed: feed,
                   showOriginalWithTranslation: translateConfig.showOriginalWithTranslation
               ) {
                Group {
                    if mediaText.isTitle {
                        Text(mediaText.text)
                            .flarePrimaryText()
                            .font(.subheadline.weight(.semibold))
                            .lineLimit(2)
                    } else {
                        Text(mediaText.text)
                            .font(.caption)
                            .flareSecondaryText()
                            .lineLimit(2)
                    }
                }
                .padding(.top, 8)
                .padding(.horizontal, 8)
                .padding(.bottom, 4)
            } else if !hasMedia {
                let title = feed.visibleTitle(showOriginal: translateConfig.showOriginalWithTranslation)
                let description = feed.visibleDescription(showOriginal: translateConfig.showOriginalWithTranslation)
                let hasTitle = !(title?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
                let hasDescription = !(description?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
                if hasTitle || hasDescription {
                    VStack(alignment: .leading, spacing: 4) {
                        if hasTitle, let title {
                            Text(title)
                                .flarePrimaryText()
                                .font(.subheadline.weight(.semibold))
                                .lineLimit(3)
                        }
                        if hasDescription, let description {
                            Text(description)
                                .font(.caption)
                                .flareSecondaryText()
                                .lineLimit(4)
                        }
                    }
                    .padding(8)
                }
            }

            HStack(spacing: 6) {
                if let icon = feed.source.media {
                    NetworkImage(data: icon)
                        .frame(width: 20, height: 20)
                        .clipShape(RoundedRectangle(cornerRadius: 4, style: .continuous))
                }
                Text(feed.source.name)
                    .font(.caption)
                    .lineLimit(1)
            }
            .padding(.horizontal, 8)
            .padding(.top, 4)
            .padding(.bottom, 8)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .onTapGesture {
            feed.onClicked(ClickContext(launcher: AppleUriLauncher(openUrl: openURL)))
        }
    }

    private func fallbackTile(_ item: UiTimelineV2) -> some View {
        TimelineView(data: item, detailStatusKey: nil)
            .environment(\.timelineGalleryFallback, true)
            .padding(8)
    }

    private var placeholderTile: some View {
        VStack(alignment: .leading, spacing: 0) {
            Rectangle()
                .fill(.placeholder)
                .aspectRatio(placeholderVariant.isMultiple(of: 2) ? 0.75 : 1.2, contentMode: .fit)
            UserLoadingView()
                .padding(.horizontal, 8)
                .padding(.vertical, 6)
        }
        .redacted(reason: .placeholder)
    }
}
