import FlareAppleCore
import FlareAppleUI
@preconcurrency import KotlinSharedUI
import SwiftUI

struct SearchScreen: View {
    @Environment(\.openURL) private var openURL
    @Environment(\.timelineAppearance.aiConfig.agent) private var agentEnabled

    private let onAskAi: (String?) -> Void
    @State private var searchPresenter: KotlinPresenter<SearchState>
    @State private var searchSuggestionsPresenter: KotlinPresenter<SearchSuggestionsState>
    @State private var phaseMachine: DiscoverSearchPhaseMachine
    @State private var searchBarText: String
    @State private var isSearchPresented = false
    @State private var pendingCommittedTextRestore: String?
    @State private var didRecordInitialQuery = false
    @State private var didApplyInitialFocus = false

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

    var body: some View {
        phaseContent
            .background(
                SearchBarTextSyncBridge(
                    committedText: phaseMachine.isShowingResults ? phaseMachine.committedQuery : nil,
                    isSearchPresented: isSearchPresented
                )
            )
            .navigationTitle(Text("search", bundle: FlareAppleUILocalization.bundle))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                accountToolbarItem
            }
            .searchable(
                text: $searchBarText,
                isPresented: $isSearchPresented,
                placement: .navigationBarDrawer(displayMode: .always)
            )
            .onSubmit(of: .search) {
                commitSearch(searchBarText)
            }
            .onChange(of: searchBarText) { _, newValue in
                if isSearchPresented || phaseMachine.phase == .suggestions {
                    phaseMachine.updateDraftText(newValue)
                    searchSuggestionsPresenter.state.updateDraftQuery(query: newValue)
                } else if newValue.isEmpty && phaseMachine.isShowingResults {
                    if let restored = pendingCommittedTextRestore {
                        pendingCommittedTextRestore = nil
                        Task { @MainActor in
                            if phaseMachine.isShowingResults && searchBarText.isEmpty {
                                searchBarText = restored
                            }
                        }
                    } else {
                        phaseMachine.clearSearch()
                        searchSuggestionsPresenter.state.updateDraftQuery(query: "")
                        searchPresenter.state.search(query: "")
                    }
                } else {
                    phaseMachine.updateDraftText(newValue)
                    searchSuggestionsPresenter.state.updateDraftQuery(query: newValue)
                }
            }
            .onChange(of: isSearchPresented) { _, presented in
                if presented {
                    pendingCommittedTextRestore = nil
                    phaseMachine.beginEditing()
                    if searchBarText != phaseMachine.searchText {
                        searchBarText = phaseMachine.searchText
                    }
                } else {
                    let wasEditingSuggestions = phaseMachine.phase == .suggestions
                    phaseMachine.endEditingWithoutCommit()
                    if phaseMachine.isShowingResults {
                        let committed = phaseMachine.committedQuery
                        if wasEditingSuggestions {
                            pendingCommittedTextRestore = committed
                        }
                        if searchBarText != committed {
                            Task { @MainActor in
                                if phaseMachine.isShowingResults && !isSearchPresented {
                                    searchBarText = committed
                                    pendingCommittedTextRestore = nil
                                }
                            }
                        }
                    } else if !searchBarText.isEmpty {
                        searchBarText = ""
                    }
                }
                searchSuggestionsPresenter.state.updateDraftQuery(query: phaseMachine.searchText)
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
                    }
                }
                if !didApplyInitialFocus {
                    didApplyInitialFocus = true
                    if phaseMachine.phase == .suggestions {
                        isSearchPresented = true
                    }
                }
            }
    }

    @ViewBuilder
    private var phaseContent: some View {
        switch phaseMachine.phase {
        case .discover, .suggestions:
            IOSSearchSuggestionsView(
                state: searchSuggestionsPresenter.state,
                agentEnabled: agentEnabled,
                onSubmitQuery: commitSearch,
                onSelectProfile: openSuggestedProfile,
                onAskAi: askAi
            )
        case .results:
            IOSSearchResultsView(
                state: searchPresenter.state,
                onSelectHashtag: commitSearch,
                onSelectUser: openSearchResultUser,
                onRefresh: {
                    try? await searchPresenter.state.refreshSuspend()
                }
            )
            .id("results:\(searchAccountId)")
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
        pendingCommittedTextRestore = isSearchPresented ? query : nil
        searchBarText = query
        isSearchPresented = false
    }

    private func openSuggestedProfile(_ profile: UiProfile) {
        searchSuggestionsPresenter.state.recordSearchedProfile(profile: profile)
        isSearchPresented = false
        profile.onClicked(ClickContext(launcher: AppleUriLauncher(openUrl: openURL)))
    }

    private func openSearchResultUser(_ profile: UiProfile) {
        searchPresenter.state.recordSelectedUserByKey(userKey: profile.key)
    }

    private func askAi(_ query: String?) {
        let trimmed = query?.trimmingCharacters(in: .whitespacesAndNewlines)
        isSearchPresented = false
        onAskAi(trimmed?.isEmpty == false ? trimmed : nil)
    }
}
