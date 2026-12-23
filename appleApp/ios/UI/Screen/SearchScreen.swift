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
    @State private var isSearchPresented = false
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

    private var searchTextBinding: Binding<String> {
        Binding(
            get: { phaseMachine.searchText },
            set: { newValue in
                if newValue.isEmpty && !isSearchPresented && phaseMachine.isShowingResults {
                    return
                }
                phaseMachine.updateDraftText(newValue)
                searchSuggestionsPresenter.state.updateDraftQuery(query: newValue)
            }
        )
    }

    var body: some View {
        phaseContent
            .background(Color.flareSystemGroupedBackground)
            .navigationTitle(navigationTitle)
            .navigationBarTitleDisplayMode(phaseMachine.isShowingResults ? .inline : .automatic)
            .toolbar {
                accountToolbarItem
            }
            .searchable(text: searchTextBinding, isPresented: $isSearchPresented)
            .onSubmit(of: .search) {
                commitSearch(phaseMachine.searchText)
            }
            .onChange(of: isSearchPresented) { _, presented in
                if presented {
                    phaseMachine.beginEditing()
                } else {
                    phaseMachine.endEditingWithoutCommit()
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

    private var navigationTitle: Text {
        if case .results(let query) = phaseMachine.phase {
            Text(verbatim: query)
        } else {
            Text("search", bundle: FlareAppleUILocalization.bundle)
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
        isSearchPresented = false
    }

    private func openSuggestedProfile(_ profile: UiProfile) {
        searchSuggestionsPresenter.state.recordSearchedProfile(profile: profile)
        isSearchPresented = false
        profile.onClicked(ClickContext(launcher: AppleUriLauncher(openUrl: openURL)))
    }

    private func openSearchResultUser(_ profile: UiProfile) {
        searchPresenter.state.recordSelectedUserByKey(userKey: profile.key)
        profile.onClicked(ClickContext(launcher: AppleUriLauncher(openUrl: openURL)))
    }

    private func askAi(_ query: String?) {
        let trimmed = query?.trimmingCharacters(in: .whitespacesAndNewlines)
        isSearchPresented = false
        onAskAi(trimmed?.isEmpty == false ? trimmed : nil)
    }
}
