import FlareAppleCore
@preconcurrency import KotlinSharedUI
import SwiftUI

public nonisolated struct SearchSuggestionSections: Equatable, Sendable {
    public let showsRecentProfiles: Bool
    public let showsRecentKeywords: Bool
    public let showsSuggestedHashtags: Bool
    public let showsSuggestedUsers: Bool
    public let showsLoadingSuggestions: Bool
    public let showsClearRecentProfiles: Bool
    public let showsClearRecentKeywords: Bool

    public var hasAnyContent: Bool {
        showsRecentProfiles
            || showsRecentKeywords
            || showsSuggestedHashtags
            || showsSuggestedUsers
            || showsLoadingSuggestions
    }

    public static func resolve(
        draftQuery: String,
        recentProfileCount: Int,
        recentKeywordCount: Int,
        suggestedHashtagCount: Int,
        suggestedUserCount: Int,
        isLoadingSuggestions: Bool
    ) -> SearchSuggestionSections {
        let hasDraft = !draftQuery.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        let hasRecentProfiles = recentProfileCount > 0
        let hasRecentKeywords = recentKeywordCount > 0
        return SearchSuggestionSections(
            showsRecentProfiles: hasRecentProfiles,
            showsRecentKeywords: hasRecentKeywords,
            showsSuggestedHashtags: hasDraft && suggestedHashtagCount > 0,
            showsSuggestedUsers: hasDraft && suggestedUserCount > 0,
            showsLoadingSuggestions: hasDraft && isLoadingSuggestions,
            showsClearRecentProfiles: !hasDraft && hasRecentProfiles,
            showsClearRecentKeywords: !hasDraft && hasRecentKeywords
        )
    }
}

public func nonEmptyTrimmedText(_ value: String?) -> String? {
    guard let trimmed = value?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty else {
        return nil
    }
    return trimmed
}

public struct SearchHistorySuggestions: View {
    private let state: SearchSuggestionsState
    private let onSelectKeyword: (String) -> Void
    private let onDeleteKeyword: (String) -> Void
    private let onClearKeywords: () -> Void
    private let onSelectProfile: (UiProfile) -> Void
    private let onDeleteProfile: (MicroBlogKey) -> Void
    private let onClearProfiles: () -> Void

    public init(
        state: SearchSuggestionsState,
        onSelectKeyword: @escaping (String) -> Void,
        onDeleteKeyword: @escaping (String) -> Void,
        onClearKeywords: @escaping () -> Void,
        onSelectProfile: @escaping (UiProfile) -> Void,
        onDeleteProfile: @escaping (MicroBlogKey) -> Void,
        onClearProfiles: @escaping () -> Void
    ) {
        self.state = state
        self.onSelectKeyword = onSelectKeyword
        self.onDeleteKeyword = onDeleteKeyword
        self.onClearKeywords = onClearKeywords
        self.onSelectProfile = onSelectProfile
        self.onDeleteProfile = onDeleteProfile
        self.onClearProfiles = onClearProfiles
    }

    public var body: some View {
        let recentProfiles = state.recentProfiles
        let recentKeywords = state.recentKeywords
        let suggestedHashtags = state.suggestedHashtags
        let suggestedUsers = state.suggestedUsers
        let sections = SearchSuggestionSections.resolve(
            draftQuery: state.draftQuery,
            recentProfileCount: recentProfiles.count,
            recentKeywordCount: recentKeywords.count,
            suggestedHashtagCount: suggestedHashtags.count,
            suggestedUserCount: suggestedUsers.count,
            isLoadingSuggestions: state.isLoadingSuggestions
        )

        if sections.showsRecentProfiles {
            Section {
                ScrollView(.horizontal) {
                    LazyHStack(alignment: .top, spacing: 10) {
                        ForEach(recentProfiles, id: \.key) { profile in
                            RecentSearchedProfileChip(
                                profile: profile,
                                onSelect: { onSelectProfile(profile) },
                                onDelete: { onDeleteProfile(profile.key) }
                            )
                        }
                    }
                    .padding(.vertical, 4)
                }
                .scrollIndicators(.hidden)
            } header: {
                suggestionSectionHeader(
                    titleKey: "search_recent_accounts",
                    showsClearAll: sections.showsClearRecentProfiles,
                    onClearAll: onClearProfiles
                )
            }
        }

        if sections.showsRecentKeywords {
            Section {
                ForEach(recentKeywords, id: \.keyword) { item in
                    SearchHistorySuggestionRow(
                        item: item,
                        onSelect: onSelectKeyword,
                        onDelete: onDeleteKeyword
                    )
                }
            } header: {
                suggestionSectionHeader(
                    titleKey: "search_recent_keywords",
                    showsClearAll: sections.showsClearRecentKeywords,
                    onClearAll: onClearKeywords
                )
            }
        }

        if sections.showsLoadingSuggestions {
            HStack(spacing: 8) {
                ProgressView()
                    .controlSize(.small)
                Text("#loading", bundle: FlareAppleUILocalization.bundle)
                    .font(.caption)
                    .flareSecondaryText()
                    .redacted(reason: .placeholder)
                Spacer(minLength: 0)
            }
            .padding(.vertical, 2)
        }

        if sections.showsSuggestedHashtags {
            Section {
                ForEach(suggestedHashtags, id: \.hashtag) { item in
                    SuggestedHashtagRow(item: item) {
                        onSelectKeyword(item.searchContent)
                    }
                }
            } header: {
                Text("search_tab_hashtags", bundle: FlareAppleUILocalization.bundle)
            }
        }

        if sections.showsSuggestedUsers {
            Section {
                ForEach(suggestedUsers, id: \.key) { user in
                    SuggestedUserRow(user: user) {
                        onSelectProfile(user)
                    }
                }
            } header: {
                Text("search_tab_users", bundle: FlareAppleUILocalization.bundle)
            }
        }
    }

    private func suggestionSectionHeader(
        titleKey: String,
        showsClearAll: Bool,
        onClearAll: @escaping () -> Void
    ) -> some View {
        HStack(spacing: 8) {
            Text(FlareAppleUILocalization.string(titleKey))
            Spacer(minLength: 8)
            if showsClearAll {
                Button(action: onClearAll) {
                    Text("search_clear_all", bundle: FlareAppleUILocalization.bundle)
                        .font(.caption)
                        .flareSecondaryText()
                }
                .buttonStyle(.borderless)
            }
        }
    }
}

private struct RecentSearchedProfileChip: View {
    let profile: UiProfile
    let onSelect: () -> Void
    let onDelete: () -> Void

    var body: some View {
        Button(action: onSelect) {
            VStack(spacing: 4) {
                AvatarView(data: profile.avatar)
                    .frame(width: 34, height: 34)
                RichText(text: profile.name, usesDisplayNameFont: true)
                    .font(.caption)
                    .lineLimit(1)
                    .frame(width: 64)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .contextMenu {
            Button(role: .destructive, action: onDelete) {
                Label {
                    Text("delete", bundle: FlareAppleUILocalization.bundle)
                } icon: {
                    Image(systemName: "trash")
                }
            }
        }
    }
}

private struct SearchHistorySuggestionRow: View {
    let item: UiSearchHistory
    let onSelect: (String) -> Void
    let onDelete: (String) -> Void

    var body: some View {
        Button {
            onSelect(item.keyword)
        } label: {
            Label {
                Text(item.keyword)
                    .lineLimit(1)
            } icon: {
                Image(systemName: "clock.arrow.circlepath")
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .modifier(SearchHistoryDeleteAction(keyword: item.keyword, onDelete: onDelete))
    }
}

private struct SuggestedHashtagRow: View {
    let item: UiHashtag
    let onSelect: () -> Void

    var body: some View {
        Button(action: onSelect) {
            HStack(spacing: 8) {
                Image(systemName: "number")
                    .foregroundStyle(.secondary)
                    .frame(width: 18)
                VStack(alignment: .leading, spacing: 2) {
                    Text(item.hashtag)
                        .lineLimit(1)
                    if let description = nonEmptyTrimmedText(item.description_) {
                        Text(description)
                            .font(.caption)
                            .flareSecondaryText()
                            .lineLimit(1)
                    }
                }
                Spacer(minLength: 0)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

private struct SuggestedUserRow: View {
    let user: UiProfile
    let onSelect: () -> Void

    var body: some View {
        Button(action: onSelect) {
            HStack(spacing: 8) {
                AvatarView(data: user.avatar)
                    .frame(width: 28, height: 28)
                VStack(alignment: .leading, spacing: 1) {
                    RichText(text: user.name, usesDisplayNameFont: true)
                        .font(.callout.weight(.medium))
                        .lineLimit(1)
                    Text(user.handle.display)
                        .font(.caption)
                        .flareSecondaryText()
                        .lineLimit(1)
                }
                Spacer(minLength: 0)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

private struct SearchHistoryDeleteAction: ViewModifier {
    let keyword: String
    let onDelete: (String) -> Void

    @ViewBuilder
    func body(content: Content) -> some View {
        #if os(iOS)
        content
            .swipeActions(edge: .trailing) {
                deleteButton
            }
        #else
        content
            .contextMenu {
                deleteButton
            }
        #endif
    }

    private var deleteButton: some View {
        Button(role: .destructive) {
            onDelete(keyword)
        } label: {
            Label {
                Text("delete", bundle: FlareAppleUILocalization.bundle)
            } icon: {
                Image(systemName: "trash")
            }
        }
    }
}
