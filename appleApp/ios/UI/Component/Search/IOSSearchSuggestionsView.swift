import FlareAppleCore
import FlareAppleUI
@preconcurrency import KotlinSharedUI
import SwiftUI

struct IOSSearchSuggestionsView: View {
    @Environment(\.timelineAppearance.timelineDisplayMode) private var timelineDisplayMode

    let state: SearchSuggestionsState
    let agentEnabled: Bool
    let onSubmitQuery: (String) -> Void
    let onSelectProfile: (UiProfile) -> Void
    let onAskAi: (String?) -> Void

    private var isPlainMode: Bool {
        timelineDisplayMode == .plain
    }

    var body: some View {
        let trimmedDraft = state.draftQuery.trimmingCharacters(in: .whitespacesAndNewlines)
        let hasDraft = !trimmedDraft.isEmpty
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

        ScrollView {
            LazyVStack(alignment: .leading, spacing: isPlainMode ? 16 : 20) {
                if hasDraft {
                    quickActionsSection(query: trimmedDraft)

                    if sections.showsRecentProfiles {
                        recentProfilesSection(
                            profiles: recentProfiles,
                            showsClear: false
                        )
                    }

                    if sections.showsRecentKeywords {
                        recentKeywordsSection(
                            keywords: recentKeywords,
                            showsClear: false
                        )
                    }

                    if sections.showsSuggestedHashtags || sections.showsLoadingSuggestions {
                        suggestedHashtagsSection(
                            hashtags: suggestedHashtags,
                            isLoading: sections.showsLoadingSuggestions
                        )
                    }

                    if sections.showsSuggestedUsers {
                        suggestedUsersSection(users: suggestedUsers)
                    }
                } else {
                    if sections.showsRecentProfiles {
                        recentProfilesSection(
                            profiles: recentProfiles,
                            showsClear: sections.showsClearRecentProfiles
                        )
                    }

                    if sections.showsRecentKeywords {
                        recentKeywordsSection(
                            keywords: recentKeywords,
                            showsClear: sections.showsClearRecentKeywords
                        )
                    }

                    if agentEnabled {
                        inlineAskAiSection
                    }
                }
            }
            .padding(.vertical, 12)
        }
        .scrollDismissesKeyboard(.interactively)
        .background(
            (isPlainMode ? Color.flareSystemBackground : Color.flareSystemGroupedBackground)
                .ignoresSafeArea()
        )
    }

    private func quickActionsSection(query: String) -> some View {
        sectionContainer {
            VStack(spacing: 0) {
                Button {
                    onSubmitQuery(query)
                } label: {
                    HStack(spacing: 12) {
                        Image(fontAwesome: .magnifyingGlass)
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                            .frame(width: 22)
                        Text(verbatim: FlareAppleUILocalization.string("search_for_query", arguments: [query]))
                            .font(.body.weight(.medium))
                            .flarePrimaryText()
                            .lineLimit(1)
                        Spacer(minLength: 0)
                        Image(systemName: "chevron.right")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(.tertiary)
                    }
                    .padding(.horizontal, 16)
                    .padding(.vertical, 13)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)

                if agentEnabled {
                    Divider()
                        .padding(.leading, 50)
                    Button {
                        onAskAi(query)
                    } label: {
                        HStack(spacing: 12) {
                            Image(fontAwesome: .robot)
                                .font(.subheadline)
                                .foregroundStyle(Color.accentColor)
                                .frame(width: 22)
                            Text(verbatim: FlareAppleUILocalization.string("search_ask_ai_query", arguments: [query]))
                                .font(.body.weight(.medium))
                                .flarePrimaryText()
                                .lineLimit(1)
                            Spacer(minLength: 0)
                            Image(systemName: "chevron.right")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(.tertiary)
                        }
                        .padding(.horizontal, 16)
                        .padding(.vertical, 13)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }

    private var inlineAskAiSection: some View {
        sectionContainer {
            Button {
                onAskAi(nil)
            } label: {
                HStack(spacing: 12) {
                    Image(fontAwesome: .robot)
                        .font(.subheadline)
                        .foregroundStyle(Color.accentColor)
                        .frame(width: 22)
                    Text("search_ask_ai", bundle: FlareAppleUILocalization.bundle)
                        .font(.body.weight(.medium))
                        .flarePrimaryText()
                    Spacer(minLength: 0)
                    Image(systemName: "chevron.right")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(.tertiary)
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 13)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        }
    }

    private func recentProfilesSection(profiles: [UiProfile], showsClear: Bool) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            sectionHeader(
                titleKey: "search_recent_accounts",
                showsClear: showsClear,
                onClear: { state.clearSearchedProfiles() }
            )

            sectionContainer {
                VStack(spacing: 0) {
                    ForEach(Array(profiles.enumerated()), id: \.element.key) { index, profile in
                        if index > 0 {
                            Divider()
                                .padding(.leading, 68)
                        }
                        HStack(spacing: 8) {
                            Button {
                                onSelectProfile(profile)
                            } label: {
                                UserCompatView(data: profile)
                                    .allowsHitTesting(false)
                                    .padding(.vertical, 10)
                                    .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)

                            Button {
                                state.deleteSearchedProfile(userKey: profile.key)
                            } label: {
                                Image(fontAwesome: .xmark)
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(.secondary)
                                    .frame(width: 32, height: 32)
                                    .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(Text("delete", bundle: FlareAppleUILocalization.bundle))
                        }
                        .padding(.leading, 16)
                        .padding(.trailing, 8)
                    }
                }
            }
        }
    }

    private func recentKeywordsSection(keywords: [UiSearchHistory], showsClear: Bool) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            sectionHeader(
                titleKey: "search_recent_keywords",
                showsClear: showsClear,
                onClear: { state.clearKeywords() }
            )

            sectionContainer {
                VStack(spacing: 0) {
                    ForEach(Array(keywords.enumerated()), id: \.element.keyword) { index, item in
                        if index > 0 {
                            Divider()
                                .padding(.leading, 50)
                        }
                        HStack(spacing: 12) {
                            Button {
                                onSubmitQuery(item.keyword)
                            } label: {
                                HStack(spacing: 12) {
                                    Image(fontAwesome: .clockRotateLeft)
                                        .font(.subheadline)
                                        .foregroundStyle(.secondary)
                                        .frame(width: 22)
                                    Text(item.keyword)
                                        .font(.body)
                                        .flarePrimaryText()
                                        .lineLimit(1)
                                    Spacer(minLength: 0)
                                }
                                .padding(.vertical, 12)
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)

                            Button {
                                state.deleteKeyword(keyword: item.keyword)
                            } label: {
                                Image(fontAwesome: .xmark)
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(.secondary)
                                    .frame(width: 32, height: 32)
                                    .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(Text("delete", bundle: FlareAppleUILocalization.bundle))
                        }
                        .padding(.leading, 16)
                        .padding(.trailing, 8)
                    }
                }
            }
        }
    }

    private func suggestedHashtagsSection(hashtags: [UiHashtag], isLoading: Bool) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 8) {
                Text("search_tab_hashtags", bundle: FlareAppleUILocalization.bundle)
                    .font(.subheadline.weight(.semibold))
                    .flareSecondaryText()
                if isLoading {
                    ProgressView()
                        .controlSize(.small)
                }
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 16)

            if !hashtags.isEmpty {
                sectionContainer {
                    VStack(spacing: 0) {
                        ForEach(Array(hashtags.enumerated()), id: \.offset) { index, item in
                            if index > 0 {
                                Divider()
                                    .padding(.leading, 50)
                            }
                            Button {
                                onSubmitQuery(item.searchContent)
                            } label: {
                                HStack(spacing: 12) {
                                    Image(systemName: "number")
                                        .font(.subheadline.weight(.medium))
                                        .foregroundStyle(.secondary)
                                        .frame(width: 22)
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(item.hashtag)
                                            .font(.body.weight(.medium))
                                            .flarePrimaryText()
                                            .lineLimit(1)
                                        if let description = distinctHashtagDescription(item) {
                                            Text(description)
                                                .font(.caption)
                                                .flareSecondaryText()
                                                .lineLimit(1)
                                        }
                                    }
                                    Spacer(minLength: 0)
                                }
                                .padding(.horizontal, 16)
                                .padding(.vertical, 11)
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
            }
        }
    }

    private func suggestedUsersSection(users: [UiProfile]) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("search_tab_users", bundle: FlareAppleUILocalization.bundle)
                .font(.subheadline.weight(.semibold))
                .flareSecondaryText()
                .padding(.horizontal, 16)

            sectionContainer {
                VStack(spacing: 0) {
                    ForEach(Array(users.enumerated()), id: \.element.key) { index, user in
                        if index > 0 {
                            Divider()
                                .padding(.leading, 68)
                        }
                        Button {
                            onSelectProfile(user)
                        } label: {
                            UserCompatView(data: user)
                                .allowsHitTesting(false)
                                .padding(.horizontal, 16)
                                .padding(.vertical, 10)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
    }

    @ViewBuilder
    private func sectionContainer<Content: View>(@ViewBuilder content: () -> Content) -> some View {
        if isPlainMode {
            VStack(spacing: 0) {
                Divider()
                content()
                Divider()
            }
        } else {
            content()
                .modifier(SearchCardSurface(cornerRadius: 18))
                .padding(.horizontal, 16)
        }
    }

    private func sectionHeader(
        titleKey: String,
        showsClear: Bool,
        onClear: @escaping () -> Void
    ) -> some View {
        HStack(spacing: 8) {
            Text(FlareAppleUILocalization.string(titleKey))
                .font(.subheadline.weight(.semibold))
                .flareSecondaryText()
            Spacer(minLength: 8)
            if showsClear {
                Button(action: onClear) {
                    Text("search_clear_all", bundle: FlareAppleUILocalization.bundle)
                        .font(.caption.weight(.medium))
                        .flareSecondaryText()
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.horizontal, 16)
    }
}
