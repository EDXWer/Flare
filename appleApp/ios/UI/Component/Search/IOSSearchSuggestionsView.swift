import FlareAppleCore
import FlareAppleUI
@preconcurrency import KotlinSharedUI
import SwiftUI

struct IOSSearchSuggestionsView: View {
    let state: SearchSuggestionsState
    let agentEnabled: Bool
    let onSubmitQuery: (String) -> Void
    let onSelectProfile: (UiProfile) -> Void
    let onAskAi: (String?) -> Void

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
            LazyVStack(alignment: .leading, spacing: 20) {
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
        .background(Color.flareSystemGroupedBackground)
    }

    private func quickActionsSection(query: String) -> some View {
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
        .modifier(SearchCardSurface(cornerRadius: 18))
        .padding(.horizontal, 16)
    }

    private var inlineAskAiSection: some View {
        Button {
            onAskAi(nil)
        } label: {
            HStack(spacing: 12) {
                Image(fontAwesome: .robot)
                    .font(.subheadline)
                    .foregroundStyle(Color.accentColor)
                    .frame(width: 22)
                Text("ask_ai", bundle: FlareAppleUILocalization.bundle)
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
        .modifier(SearchCardSurface(cornerRadius: 18))
        .padding(.horizontal, 16)
    }

    private func recentProfilesSection(profiles: [UiProfile], showsClear: Bool) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            sectionHeader(
                titleKey: "search_recent_accounts",
                showsClear: showsClear,
                onClear: { state.clearSearchedProfiles() }
            )

            ScrollView(.horizontal) {
                LazyHStack(alignment: .top, spacing: 12) {
                    ForEach(profiles, id: \.key) { profile in
                        RecentAccountBubble(
                            profile: profile,
                            onSelect: { onSelectProfile(profile) },
                            onDelete: { state.deleteSearchedProfile(userKey: profile.key) }
                        )
                    }
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 2)
            }
            .scrollIndicators(.hidden)
        }
    }

    private func recentKeywordsSection(keywords: [UiSearchHistory], showsClear: Bool) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            sectionHeader(
                titleKey: "search_recent_keywords",
                showsClear: showsClear,
                onClear: { state.clearKeywords() }
            )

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
            .modifier(SearchCardSurface(cornerRadius: 18))
            .padding(.horizontal, 16)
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
                .modifier(SearchCardSurface(cornerRadius: 18))
                .padding(.horizontal, 16)
            }
        }
    }

    private func suggestedUsersSection(users: [UiProfile]) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("search_tab_users", bundle: FlareAppleUILocalization.bundle)
                .font(.subheadline.weight(.semibold))
                .flareSecondaryText()
                .padding(.horizontal, 16)

            VStack(spacing: 0) {
                ForEach(Array(users.enumerated()), id: \.element.key) { index, user in
                    if index > 0 {
                        Divider()
                            .padding(.leading, 64)
                    }
                    Button {
                        onSelectProfile(user)
                    } label: {
                        HStack(spacing: 12) {
                            AvatarView(data: user.avatar)
                                .frame(width: 36, height: 36)
                            VStack(alignment: .leading, spacing: 2) {
                                HStack(spacing: 4) {
                                    RichText(text: user.name)
                                        .font(.callout.weight(.medium))
                                        .foregroundStyle(Color.flareLabel)
                                        .lineLimit(1)
                                        .allowsHitTesting(false)
                                    SearchProfileMarksView(marks: Array(user.mark))
                                }
                                HStack(spacing: 4) {
                                    Text(user.handle.display)
                                        .lineLimit(1)
                                    if user.matrices.fansCount > 0 {
                                        Text(verbatim: "· \(user.matrices.fansCountHumanized) \(FlareAppleUILocalization.string("matrix_followers"))")
                                            .lineLimit(1)
                                    }
                                }
                                .font(.caption)
                                .flareSecondaryText()
                            }
                            Spacer(minLength: 0)
                        }
                        .padding(.horizontal, 16)
                        .padding(.vertical, 10)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
            }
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

private struct RecentAccountBubble: View {
    let profile: UiProfile
    let onSelect: () -> Void
    let onDelete: () -> Void

    var body: some View {
        VStack(spacing: 4) {
            ZStack(alignment: .topTrailing) {
                Button(action: onSelect) {
                    AvatarView(data: profile.avatar)
                        .frame(width: 44, height: 44)
                        .contentShape(Circle())
                }
                .buttonStyle(.plain)
                .padding(.top, 10)
                .padding(.horizontal, 10)

                Button(action: onDelete) {
                    Image(fontAwesome: .xmark)
                        .font(.system(size: 8, weight: .bold))
                        .foregroundStyle(.secondary)
                        .frame(width: 18, height: 18)
                        .background(Color.flareSecondarySystemGroupedBackground, in: Circle())
                        .overlay {
                            Circle()
                                .strokeBorder(Color.flareSeparator.opacity(0.6), lineWidth: 0.5)
                        }
                        .frame(width: 30, height: 30)
                        .contentShape(Circle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(Text("delete", bundle: FlareAppleUILocalization.bundle))
            }

            Button(action: onSelect) {
                VStack(spacing: 1) {
                    RichText(text: profile.name)
                        .font(.caption)
                        .foregroundStyle(Color.flareLabel)
                        .lineLimit(1)
                        .allowsHitTesting(false)
                    Text(profile.handle.display)
                        .font(.caption2)
                        .flareSecondaryText()
                        .lineLimit(1)
                }
                .frame(width: 68)
            }
            .buttonStyle(.plain)
        }
    }
}
