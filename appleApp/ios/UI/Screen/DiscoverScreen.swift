import FlareAppleCore
import FlareAppleUI
@preconcurrency import KotlinSharedUI
import SwiftUI
import UIKit

struct DiscoverScreen: View {
    @Environment(\.openURL) private var openURL
    @Environment(\.self) private var environment
    @Environment(\.tabBarNotificationCenter) private var tabBarNotificationCenter
    @Environment(\.timelineAppearance.aiConfig.agent) private var agentEnabled
    @Environment(\.timelineAppearance.timelineDisplayMode) private var timelineDisplayMode

    @State private var presenter = KotlinPresenter(presenter: DiscoverPresenter())
    @State private var searchPresenter = KotlinPresenter(
        presenter: SearchPresenter(
            accountType: AccountType.Guest.shared,
            initialQuery: "",
            initialTabId: nil,
            initialFilterId: nil
        )
    )
    @State private var searchSuggestionsPresenter = KotlinPresenter(
        presenter: SearchSuggestionsPresenter(initialAccountType: AccountType.Guest.shared)
    )
    @State private var phaseMachine = DiscoverSearchPhaseMachine()
    @State private var searchBarText = ""
    @State private var isSearchPresented = false
    @State private var pendingCommittedTextRestore: String?
    @State private var initializedSearchAccountId: String?
    @State private var usersAccessoryView = TimelineHostedAccessoryView()
    @State private var hashtagsAccessoryView = TimelineHostedAccessoryView()
    @State private var postsHeaderAccessoryView = TimelineHostedAccessoryView()
    @State private var isAtTop = true
    @State private var isTabRefreshInFlight = false

    private let onAskAi: (String?) -> Void

    init(onAskAi: @escaping (String?) -> Void = { _ in }) {
        self.onAskAi = onAskAi
    }

    private var presenterAccountIdentity: String {
        searchAccountIdentity(presenter.state.selectedAccountType)
    }

    private var searchAccountId: String {
        searchAccountIdentity(searchPresenter.state.selectedAccountType)
    }

    private var isDiscoverRefreshing: Bool {
        if case .success(let state) = onEnum(of: presenter.state.status), state.isRefreshing {
            return true
        }
        if case .success(let state) = onEnum(of: presenter.state.users), state.isRefreshing {
            return true
        }
        if case .success(let state) = onEnum(of: presenter.state.hashtags), state.isRefreshing {
            return true
        }
        return false
    }

    var body: some View {
        phaseContent
            .background(
                SearchBarTextSyncBridge(
                    committedText: phaseMachine.isShowingResults ? phaseMachine.committedQuery : nil,
                    isSearchPresented: isSearchPresented
                )
            )
            .navigationTitle(Text("discover_title", bundle: FlareAppleUILocalization.bundle))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if phaseMachine.isShowingResults {
                    ToolbarItem(placement: .topBarLeading) {
                        Button {
                            cancelSearch()
                        } label: {
                            Image(systemName: "chevron.backward")
                        }
                        .accessibilityLabel(Text("Cancel"))
                    }
                }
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
                        cancelSearch()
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
            .onChange(of: presenterAccountIdentity, initial: true) { _, _ in
                syncSearchAccount()
            }
            .onChange(of: presenter.state.isAccountReady) { _, ready in
                if ready {
                    syncSearchAccount()
                }
            }
            .onReceive((tabBarNotificationCenter ?? .default).publisher(for: .tabDoubleTapped)) { notification in
                guard notification.object as? String == HomeTabsPresenterStateHomeTabs.discover.name.lowercased(),
                      phaseMachine.phase == .discover,
                      isAtTop,
                      !isTabRefreshInFlight,
                      !isDiscoverRefreshing else { return }
                isTabRefreshInFlight = true
                UIImpactFeedbackGenerator(style: .medium).impactOccurred()
                Task {
                    defer { isTabRefreshInFlight = false }
                    try? await presenter.state.refreshSuspend()
                }
            }
            .detectScrolling()
            .onAppear {
                searchSuggestionsPresenter.state.updateDraftQuery(query: phaseMachine.searchText)
            }
    }

    @ViewBuilder
    private var phaseContent: some View {
        switch phaseMachine.phase {
        case .discover:
            discoverContent
        case .suggestions:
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

    private var discoverContent: some View {
        let state = presenter.state
        let accessories = discoverAccessories(for: state)
        return GeometryReader { proxy in
            let columnCount = TimelineColumnPolicy.adaptive.columnCount(for: proxy.size.width)
            UITimelineCollectionView(
                data: state.status.isEmpty ? nil : state.status,
                detailStatusKey: nil,
                columnCount: columnCount,
                accessoryItems: accessories,
                onIsAtTopChanged: { isAtTop = $0 }
            )
            .id("discover:\(presenterAccountIdentity)")
            .ignoresSafeArea(edges: .vertical)
        }
        .modifier(TimelineListBackground(columnPolicy: .adaptive))
        .overlay {
            if state.hasNoRecommendations {
                ListEmptyView("discover_empty_title", icon: .globe)
                    .allowsHitTesting(false)
            }
        }
        .refreshable {
            try? await presenter.state.refreshSuspend()
        }
    }

    private func discoverAccessories(for state: DiscoverState) -> [UITimelineCollectionViewAccessoryItem] {
        var items: [UITimelineCollectionViewAccessoryItem] = []
        let envKey: [AnyHashable] = [
            presenterAccountIdentity,
            timelineDisplayMode,
            environment.colorScheme,
            environment.colorSchemeContrast,
            environment.dynamicTypeSize,
            environment.locale,
            environment.layoutDirection,
        ]

        if !state.users.isEmpty {
            let usersKey = envKey + [
                pagingStateSignature(state.users, itemKey: { "\($0.key.host):\($0.key.id)" }),
            ]
            usersAccessoryView.update(
                AnyView(
                    DiscoverUserCarouselView(titleKey: "discover_users", state: state.users)
                        .environment(\.self, environment)
                ),
                key: usersKey
            )
            items.append(UITimelineCollectionViewAccessoryItem(id: "discover_users", view: usersAccessoryView))
        }

        if !state.hashtags.isEmpty {
            let hashtagsKey = envKey + [
                state.canSearch,
                pagingStateSignature(state.hashtags, itemKey: { $0.hashtag }),
            ]
            hashtagsAccessoryView.update(
                AnyView(
                    DiscoverHashtagFlowView(
                        state: state.hashtags,
                        canSearch: state.canSearch,
                        onSelect: commitHashtag
                    )
                    .environment(\.self, environment)
                ),
                key: hashtagsKey
            )
            items.append(UITimelineCollectionViewAccessoryItem(id: "discover_hashtags", view: hashtagsAccessoryView))
        }

        if !state.status.isEmpty {
            let isPlain = timelineDisplayMode == .plain
            postsHeaderAccessoryView.update(
                AnyView(
                    VStack(alignment: .leading, spacing: 0) {
                        Text("discover_status", bundle: FlareAppleUILocalization.bundle)
                            .font(.subheadline.weight(.semibold))
                            .flareSecondaryText()
                            .padding(.horizontal, 16)
                            .padding(.top, 10)
                            .padding(.bottom, isPlain ? 8 : 4)
                            .frame(maxWidth: .infinity, alignment: .leading)
                        if isPlain {
                            Divider()
                        }
                    }
                    .environment(\.self, environment)
                ),
                key: envKey
            )
            items.append(UITimelineCollectionViewAccessoryItem(id: "discover_status_header", view: postsHeaderAccessoryView))
        }

        return items
    }

    @ToolbarContentBuilder
    private var accountToolbarItem: some ToolbarContent {
        if case .success(let data) = onEnum(of: presenter.state.accounts) {
            let accounts = data.data
            if presenter.state.canSwitchAccount {
                ToolbarItem(placement: .primaryAction) {
                    Menu {
                        ForEach(0..<accounts.count, id: \.self) { index in
                            let account = accounts[index] as! UiProfile
                            Toggle(isOn: Binding(get: {
                                presenter.state.selectedAccountKey == account.key
                            }, set: { value in
                                if value {
                                    presenter.state.setAccount(profile: account)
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
                        if let selectedAccount = presenter.state.selectedAccount {
                            HStack(spacing: 8) {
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
                        } else {
                            Label {
                                Text("discover_title", bundle: FlareAppleUILocalization.bundle)
                            } icon: {
                                Image(systemName: "person.crop.circle")
                            }
                        }
                    }
                }
            }
        }
    }

    private func syncSearchAccount() {
        guard presenter.state.isAccountReady else { return }
        let accountType = presenter.state.selectedAccountType
        let accountId = searchAccountIdentity(accountType)
        searchSuggestionsPresenter.state.updateAccountType(accountType: accountType)
        guard initializedSearchAccountId != accountId else { return }
        let preservedTabId = initializedSearchAccountId != nil ? searchPresenter.state.selectedTabId : nil
        initializedSearchAccountId = accountId
        searchPresenter = KotlinPresenter(
            presenter: SearchPresenter(
                accountType: accountType,
                initialQuery: phaseMachine.committedQuery,
                initialTabId: preservedTabId,
                initialFilterId: nil
            )
        )
    }

    private func commitSearch(_ rawQuery: String) {
        guard phaseMachine.commitSearch(rawQuery) else { return }
        finishCommitSearch()
    }

    private func commitHashtag(_ rawHashtag: String) {
        guard phaseMachine.selectHashtag(rawHashtag) else { return }
        finishCommitSearch()
    }

    private func finishCommitSearch() {
        let query = phaseMachine.committedQuery
        searchSuggestionsPresenter.state.recordKeyword(keyword: query)
        searchSuggestionsPresenter.state.updateDraftQuery(query: query)
        presenter.state.setSearchActive(active: true)
        if presenter.state.isAccountReady {
            searchPresenter.state.search(query: query)
        }
        pendingCommittedTextRestore = isSearchPresented ? query : nil
        searchBarText = query
        isSearchPresented = false
    }

    private func cancelSearch() {
        pendingCommittedTextRestore = nil
        phaseMachine.cancelSearch()
        searchBarText = ""
        searchSuggestionsPresenter.state.updateDraftQuery(query: "")
        presenter.state.setSearchActive(active: false)
        if presenter.state.isAccountReady {
            searchPresenter.state.search(query: "")
        }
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

func searchAccountIdentity(_ accountType: AccountType) -> String {
    switch onEnum(of: accountType) {
    case .guest:
        "guest"
    case .guestHost(let guestHost):
        "guest_host:\(guestHost.host)"
    case .guestPlugin(let guestPlugin):
        "guest_plugin:\(guestPlugin.platformId):\(guestPlugin.host)"
    case .specific(let specific):
        "specific:\(specific.accountKey.host):\(specific.accountKey.id)"
    }
}

/// Keeps the committed search query visible inside UIKit's `UISearchBar` after
/// `UISearchController` dismisses (`isPresented == false`), because UIKit clears
/// `searchBar.text` during dismissal animation without always re-reading SwiftUI's binding.
struct SearchBarTextSyncBridge: UIViewControllerRepresentable {
    let committedText: String?
    let isSearchPresented: Bool

    func makeUIViewController(context: Context) -> Controller {
        Controller()
    }

    func updateUIViewController(_ controller: Controller, context: Context) {
        controller.sync(committedText: committedText, isSearchPresented: isSearchPresented)
    }

    final class Controller: UIViewController {
        private var committedText: String?
        private var isSearchPresented = false
        private var pendingSyncTask: Task<Void, Never>?

        override func viewDidLoad() {
            super.viewDidLoad()
            view.isUserInteractionEnabled = false
            view.backgroundColor = .clear
        }

        override func viewDidLayoutSubviews() {
            super.viewDidLayoutSubviews()
            applyIfNeeded()
        }

        func sync(committedText: String?, isSearchPresented: Bool) {
            let changed = self.committedText != committedText || self.isSearchPresented != isSearchPresented
            self.committedText = committedText
            self.isSearchPresented = isSearchPresented
            applyIfNeeded()
            guard changed, !isSearchPresented, let target = committedText, !target.isEmpty else {
                if isSearchPresented || committedText == nil {
                    pendingSyncTask?.cancel()
                    pendingSyncTask = nil
                }
                return
            }
            if let coordinator = resolveSearchController()?.transitionCoordinator {
                coordinator.animate(alongsideTransition: nil) { [weak self] _ in
                    Task { @MainActor [weak self] in
                        self?.applyIfNeeded()
                    }
                }
            }
            pendingSyncTask?.cancel()
            pendingSyncTask = Task { @MainActor [weak self] in
                for delayMs in [50, 200, 450] {
                    try? await Task.sleep(for: .milliseconds(delayMs))
                    guard !Task.isCancelled else { return }
                    self?.applyIfNeeded()
                }
            }
        }

        private func resolveSearchController() -> UISearchController? {
            var current: UIViewController? = self
            while let vc = current {
                if let sc = vc.navigationItem.searchController {
                    return sc
                }
                current = vc.parent
            }
            return navigationController?.topViewController?.navigationItem.searchController
        }

        private func applyIfNeeded() {
            guard !isSearchPresented,
                  let target = committedText,
                  !target.isEmpty,
                  let searchController = resolveSearchController(),
                  !searchController.isActive else {
                return
            }
            if searchController.searchBar.text != target {
                searchController.searchBar.text = target
            }
        }

        deinit {
            pendingSyncTask?.cancel()
        }
    }
}

private func pagingStateSignature<Item: AnyObject>(
    _ state: PagingState<Item>,
    itemKey: (Item) -> String
) -> String {
    switch onEnum(of: state) {
    case .empty:
        return "empty"
    case .loading:
        return "loading"
    case .error(let error):
        return "error:\(error.error.hash):\(error.error.message ?? "")"
    case .success(let success):
        let count = Int(success.itemCount)
        let sampleCount = min(count, 60)
        var loadedCount = 0
        var firstKey = "none"
        var lastKey = "none"
        for index in 0..<sampleCount {
            if let item = success.peek(index: Int32(index)) {
                let key = itemKey(item)
                if loadedCount == 0 {
                    firstKey = key
                }
                lastKey = key
                loadedCount += 1
            }
        }
        let appendKey: String
        switch onEnum(of: success.appendState) {
        case .notLoading:
            appendKey = "idle"
        case .loading:
            appendKey = "loading"
        case .error(let error):
            appendKey = "error:\(error.error.hash)"
        }
        return "success:\(count):\(loadedCount):\(success.isRefreshing):\(firstKey):\(lastKey):\(appendKey)"
    }
}
