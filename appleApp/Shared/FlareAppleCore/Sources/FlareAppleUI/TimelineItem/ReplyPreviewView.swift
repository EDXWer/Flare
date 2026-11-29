import SwiftUI
import KotlinSharedUI
import FlareAppleCore

public struct ReplyPreviewView: View {
    @Environment(\.openURL) private var openURL
    @State private var expanded = false
    @State private var revealedWarnings: [String: StatusReadingContent] = [:]

    private let preview: UiTimelineV2.ReplyPreview
    private let showMedia: Bool
    private let showSensitiveContent: Bool
    private let expandContentWarning: Bool
    private let showOriginalWithTranslation: Bool

    public init(
        preview: UiTimelineV2.ReplyPreview,
        showMedia: Bool,
        showSensitiveContent: Bool,
        expandContentWarning: Bool,
        showOriginalWithTranslation: Bool
    ) {
        self.preview = preview
        self.showMedia = showMedia
        self.showSensitiveContent = showSensitiveContent
        self.expandContentWarning = expandContentWarning
        self.showOriginalWithTranslation = showOriginalWithTranslation
    }

    public var body: some View {
        let target = preview.target as? ClickEventDeeplink
        let isExpanded = expanded && preview.canExpandInline
        let items = isExpanded ? Array(preview.items) : Array(preview.items.prefix(Int(preview.collapsedItemCount)))
        VStack(alignment: .leading, spacing: 8) {
            ForEach(Array(items.enumerated()), id: \.offset) { index, reply in
                if index > 0 {
                    Divider()
                }
                replyRow(reply, limitText: target != nil)
            }

            if target != nil || preview.canExpandInline {
                Button {
                    if let target, let url = URL(string: target.url) {
                        openURL(url)
                    } else if preview.canExpandInline {
                        expanded.toggle()
                    }
                } label: {
                    actionLabel(isExpanded: isExpanded, hasTarget: target != nil)
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(Color.accentColor)
                        .padding(.vertical, 4)
                }
                .buttonStyle(.plain)
            }
        }
        .padding(12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .flareTextBackground(.flareSecondarySystemBackground)
        .background(Color.flareSecondarySystemBackground, in: RoundedRectangle(cornerRadius: 12))
    }

    @ViewBuilder
    private func actionLabel(isExpanded: Bool, hasTarget: Bool) -> some View {
        let bundle = FlareAppleUILocalization.bundle
        if isExpanded {
            Text("mastodon_item_show_less", bundle: bundle)
        } else if let count = preview.actionCount {
            Text("reply_preview_view_all_count \(count.int64Value)", bundle: bundle)
        } else if hasTarget {
            Text("reply_preview_view_all", bundle: bundle)
        } else {
            Text("reply_preview_show_more", bundle: bundle)
        }
    }

    private func replyRow(_ reply: UiTimelineV2.Post, limitText: Bool) -> some View {
        let translated = reply.translationDisplayState == .translated
        let warnings = reply.contentWarning?.visiblePostText(
            translated: translated, showOriginal: showOriginalWithTranslation
        ).filter { !$0.isEmpty } ?? []
        let canRevealWarning = !expandContentWarning && !warnings.isEmpty
        let readingContent = StatusReadingContent(reply)
        let warningRevealed = revealedWarnings[reply.stableItemKey] == readingContent
        let bodyVisible = !canRevealWarning || warningRevealed
        let contents = bodyVisible
            ? reply.content.visiblePostText(translated: translated, showOriginal: showOriginalWithTranslation)
            : warnings
        let thumbnail = bodyVisible && showMedia && (showSensitiveContent || !reply.sensitive)
            ? reply.images.compactMap { $0 as? UiMediaImage }
                .first { showSensitiveContent || !$0.sensitive }
            : nil

        return HStack(alignment: .top, spacing: 8) {
            VStack(alignment: .leading, spacing: 2) {
                if let name = reply.user?.name {
                    RichText(text: name, usesDisplayNameFont: true)
                        .fontWeight(.semibold)
                        .lineLimit(1)
                }
                ForEach(Array(contents.filter { !$0.isEmpty }.enumerated()), id: \.offset) { _, text in
                    RichText(text: text)
                        .lineLimit(limitText ? 3 : nil)
                }
                if canRevealWarning {
                    Button {
                        revealedWarnings[reply.stableItemKey] = warningRevealed ? nil : readingContent
                    } label: {
                        Text(
                            warningRevealed ? LocalizedStringKey("mastodon_item_show_less") : LocalizedStringKey("mastodon_item_show_more"),
                            bundle: FlareAppleUILocalization.bundle
                        )
                        .fontWeight(.semibold)
                        .foregroundStyle(Color.accentColor)
                        .padding(.vertical, 4)
                    }
                    .buttonStyle(.plain)
                }
            }
            .font(.subheadline)
            .frame(maxWidth: .infinity, alignment: .leading)

            if let thumbnail {
                let altText = thumbnail.description_?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                NetworkImage(data: thumbnail.preview)
                    .frame(width: 42, height: 42)
                    .clipShape(RoundedRectangle(cornerRadius: 6))
                    .accessibilityHidden(altText.isEmpty)
                    .accessibilityLabel(Text(altText))
            }
        }
        .if(reply.clickEvent is ClickEventDeeplink) { row in
            row
                .contentShape(Rectangle())
                .onTapGesture {
                    reply.onClicked(ClickContext(launcher: AppleUriLauncher(openUrl: openURL)))
                }
                .accessibilityAddTraits(.isButton)
        }
    }
}
