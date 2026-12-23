import FlareAppleCore
import FlareAppleUI
@preconcurrency import KotlinSharedUI
import SwiftUI

struct SearchScreen: View {
    @Environment(\.openURL) private var openURL
    @Environment(\.horizontalSizeClass) private var horizontalSizeClass
    @Environment(\.timelineAppearance.aiConfig.agent) private var agentEnabled

    private let onAskAi: (String?) -> Void
    @State private var searchPresenter: KotlinPresenter<SearchState>
    @State private var searchSuggestionsPresenter: KotlinPresenter<SearchSuggestionsState>
    @State private var phaseMachine: DiscoverSearchPhaseMachine
    @State private var searchBarText: String
    @State private var isSearchPresented: Bool
    @State private var didRecordInitialQuery = false

    init(
        accountType: AccountType,
        initialQuery: String,
        onAskAi: @escaping (String?) -> Void = { _ in }
    ) {
        let machine = DiscoverSearchPhaseMachine(
            initialQuery: initialQuery,
            startsInSuggestionsWhenEmpty: true
        )
        self.onAskAi = onAskAi
        self._phaseMachine = .init(initialValue: machine)
        self._searchBarText = .init(initialValue: machine.searchText)
        self._isSearchPresented = .init(initialValue: true)
        self._searchPresenter = .init(
            wrappedValue: .init(
                presenter: SearchPresenter(
                    accountType: accountType,
                    initialQuery: machine.committedQuery,
                    initialTabId: nil,
                    initialFilterId: nil
                )
            )
        )
        self._searchSuggestionsPresenter = .init(
            wrappedValue: .init(
                presenter: SearchSuggestionsPresenter(initialAccountType: accountType)
            )
        )
    }

    private var searchAccountId: String {
        searchAccountIdentity(searchPresenter.state.selectedAccountType)
    }

    private var searchBarPlacement: SearchFieldPlacement {
        horizontalSizeClass == .regular
            ? .automatic
            : .navigationBarDrawer(displayMode: .always)
    }

    private var selectedSearchScopeBinding: Binding<String> {
        Binding(
            get: {
                searchPresenter.state.selectedTabId
                    ?? searchPresenter.state.tabs.first?.id
                    ?? ""
            },
            set: { newTabId in
                guard !newTabId.isEmpty else { return }
                if newTabId != searchPresenter.state.selectedTabId {
                    searchPresenter.state.selectTab(tabId: newTabId)
                }
                if phaseMachine.phase == .suggestions,
                   !searchBarText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    commitSearch(searchBarText)
                }
            }
        )
    }

    var body: some View {
        phaseContent
            .navigationTitle(Text("search", bundle: FlareAppleUILocalization.bundle))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                searchFilterToolbarItem
                accountToolbarItem
            }
            .searchable(
                text: $searchBarText,
                isPresented: $isSearchPresented,
                placement: searchBarPlacement
            )
            .modifier(AvoidHidingToolbarDuringSearchModifier())
            .searchSuggestions {
                if phaseMachine.phase == .suggestions {
                    IOSSearchSuggestionContent(
                        state: searchSuggestionsPresenter.state,
                        agentEnabled: agentEnabled,
                        onSubmitQuery: commitSearch,
                        onSelectProfile: openSuggestedProfile,
                        onAskAi: askAi
                    )
                }
            }
            .searchScopes(selectedSearchScopeBinding, activation: .onTextEntry) {
                if SearchTabBarLayout.shouldShowTabStrip(tabCount: searchPresenter.state.tabs.count) {
                    ForEach(searchPresenter.state.tabs, id: \.id) { tab in
                        Text(tab.title.text)
                            .tag(tab.id)
                    }
                }
            }
            .onSubmit(of: .search) {
                commitSearch(searchBarText)
            }
            .onChange(of: searchBarText) { _, newValue in
                guard isSearchPresented else { return }
                if newValue.isEmpty && phaseMachine.isShowingResults {
                    phaseMachine.clearSearch()
                    phaseMachine.beginEditing()
                    searchPresenter.state.search(query: "")
                    searchSuggestionsPresenter.state.updateDraftQuery(query: "")
                    return
                }
                if phaseMachine.isShowingResults && newValue != phaseMachine.committedQuery {
                    phaseMachine.beginEditing()
                }
                phaseMachine.updateDraftText(newValue)
                searchSuggestionsPresenter.state.updateDraftQuery(query: newValue)
            }
            .onChange(of: isSearchPresented) { _, presented in
                if presented {
                    if !phaseMachine.isShowingResults {
                        phaseMachine.beginEditing()
                    }
                    searchSuggestionsPresenter.state.updateDraftQuery(query: searchBarText)
                } else {
                    phaseMachine.clearSearch()
                    if !searchBarText.isEmpty {
                        searchBarText = ""
                    }
                    searchSuggestionsPresenter.state.updateDraftQuery(query: "")
                    searchPresenter.state.search(query: "")
                }
            }
            .onChange(of: searchAccountId) { _, _ in
                searchSuggestionsPresenter.state.updateAccountType(
                    accountType: searchPresenter.state.selectedAccountType
                )
            }
            .detectScrolling()
            .onAppear {
                searchSuggestionsPresenter.state.updateAccountType(
                    accountType: searchPresenter.state.selectedAccountType
                )
                searchSuggestionsPresenter.state.updateDraftQuery(query: phaseMachine.searchText)
                if !didRecordInitialQuery {
                    didRecordInitialQuery = true
                    if !phaseMachine.committedQuery.isEmpty {
                        searchSuggestionsPresenter.state.recordKeyword(keyword: phaseMachine.committedQuery)
                        dismissSearchKeyboard()
                    }
                }
            }
    }

    @ViewBuilder
    private var phaseContent: some View {
        if phaseMachine.isShowingResults {
            IOSSearchResultsView(
                state: searchPresenter.state,
                onSelectHashtag: commitSearch,
                onSelectUser: openSearchResultUser,
                onRefresh: {
                    try? await searchPresenter.state.refreshSuspend()
                }
            )
            .id("results:\(searchAccountId)")
        } else {
            ListEmptyView("search", icon: .magnifyingGlass)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .modifier(TimelineListBackground(columnPolicy: .adaptive))
        }
    }

    @ToolbarContentBuilder
    private var searchFilterToolbarItem: some ToolbarContent {
        if phaseMachine.isShowingResults,
           SearchTabBarLayout.shouldShowFilterPicker(filterCount: searchPresenter.state.selectedTabFilters.count),
           let selectedFilter = searchPresenter.state.selectedTabFilters.first(where: {
               $0.id == searchPresenter.state.selectedFilterId
           }) ?? searchPresenter.state.selectedTabFilters.first {
            ToolbarItem(placement: .primaryAction) {
                SearchFilterToolbarMenu(
                    filters: searchPresenter.state.selectedTabFilters,
                    selectedFilter: selectedFilter,
                    onSelectFilter: searchPresenter.state.selectFilter
                )
            }
        }
    }

    @ToolbarContentBuilder
    private var accountToolbarItem: some ToolbarContent {
        if case .success(let data) = onEnum(of: searchPresenter.state.accounts) {
            let accounts = data.data
            if accounts.count > 1 {
                ToolbarItem(placement: .primaryAction) {
                    Menu {
                        ForEach(0..<accounts.count, id: \.self) { index in
                            let account = accounts[index] as! UiProfile
                            Toggle(isOn: Binding(get: {
                                searchPresenter.state.selectedAccount?.key == account.key
                            }, set: { value in
                                if value {
                                    searchPresenter.state.setAccount(profile: account)
                                }
                            })) {
                                Label {
                                    Text(account.handle.display)
                                } icon: {
                                    AvatarView(data: account.avatar)
                                }
                            }
                        }
                    } label: {
                        if let selectedAccount = searchPresenter.state.selectedAccount {
                            HStack {
                                AvatarView(data: selectedAccount.avatar)
                                    .frame(width: 24, height: 24)
                                Text(selectedAccount.handle.display)
                                Image(fontAwesome: .chevronDown)
                                    .font(.footnote)
                                    .flareSecondaryText()
                                    .scaledToFit()
                                    .frame(width: 8, height: 8)
                                    .padding(8)
                                    .background(
                                        Circle()
                                            .fill(Color.secondary.opacity(0.2))
                                    )
                                    .scaleEffect(0.66)
                            }
                        }
                    }
                }
            }
        }
    }

    private func commitSearch(_ rawQuery: String) {
        guard phaseMachine.commitSearch(rawQuery) else { return }
        let query = phaseMachine.committedQuery
        searchSuggestionsPresenter.state.recordKeyword(keyword: query)
        searchSuggestionsPresenter.state.updateDraftQuery(query: query)
        searchPresenter.state.search(query: query)
        searchBarText = query
        if !isSearchPresented {
            isSearchPresented = true
        }
        dismissSearchKeyboard()
    }

    private func openSuggestedProfile(_ profile: UiProfile) {
        searchSuggestionsPresenter.state.recordSearchedProfile(profile: profile)
        dismissSearchKeyboard()
        profile.onClicked(ClickContext(launcher: AppleUriLauncher(openUrl: openURL)))
    }

    private func openSearchResultUser(_ profile: UiProfile) {
        searchPresenter.state.recordSelectedUserByKey(userKey: profile.key)
    }

    private func askAi(_ query: String?) {
        let trimmed = query?.trimmingCharacters(in: .whitespacesAndNewlines)
        dismissSearchKeyboard()
        onAskAi(trimmed?.isEmpty == false ? trimmed : nil)
    }
}
