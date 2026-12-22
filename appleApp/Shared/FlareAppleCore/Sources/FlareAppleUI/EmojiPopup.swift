import FlareAppleCore
@preconcurrency import KotlinSharedUI
import SwiftUI

public struct EmojiPopup: View {
    @State private var presenter: KotlinPresenter<EmojiHistoryPresenterState>

    private let data: EmojiData
    private let dismissAction: EmojiPopupDismissAction
    private let onItemClicked: (UiEmoji) -> Void

    public init(
        data: EmojiData,
        dismissAction: EmojiPopupDismissAction = .none,
        onItemClicked: @escaping (UiEmoji) -> Void
    ) {
        self.data = data
        self.dismissAction = dismissAction
        self.onItemClicked = onItemClicked
        _presenter = .init(
            wrappedValue: .init(
                presenter: EmojiHistoryPresenter(
                    accountType: data.accountType,
                    emojis: data.data.values.flatMap { $0 }
                )
            )
        )
    }

    public var body: some View {
        let resolvedHistory = resolveHistoryState()
        EmojiPopupContent(
            categories: data.data,
            recent: resolvedHistory.items,
            historyLoaded: resolvedHistory.loaded,
            dismissAction: dismissAction
        ) { item in
            Self.dispatchSelection(
                item,
                onItemClicked: onItemClicked,
                recordHistory: { presenter.state.addHistory(emoji: $0) }
            )
        }
    }

    static func dispatchSelection(
        _ item: UiEmoji,
        onItemClicked: (UiEmoji) -> Void,
        recordHistory: (UiEmoji) -> Void
    ) {
        onItemClicked(item)
        recordHistory(item)
    }

    private func resolveHistoryState() -> (items: [UiEmoji], loaded: Bool) {
        switch onEnum(of: presenter.state.history) {
        case .success(let history):
            return (history.data.cast(UiEmoji.self), true)
        case .error:
            return ([], true)
        case .loading:
            return ([], false)
        }
    }
}

struct EmojiPopupContent: View {
    private static let scrollCoordinateSpace = "emoji-picker-scroll"

    let categories: [String: [UiEmoji]]
    let recent: [UiEmoji]
    let historyLoaded: Bool
    let dismissAction: EmojiPopupDismissAction
    let onSelect: (UiEmoji) -> Void

    @State private var filterText = ""
    @State private var activeSectionID: EmojiPickerSectionID?
    @State private var sectionMinY: [EmojiPickerSectionID: CGFloat] = [:]
    @State private var scrollSpyUnlockDate: Date = .distantPast
    @State private var selectionCount = 0

    init(
        categories: [String: [UiEmoji]],
        recent: [UiEmoji],
        historyLoaded: Bool,
        dismissAction: EmojiPopupDismissAction = .none,
        onSelect: @escaping (UiEmoji) -> Void
    ) {
        self.categories = categories
        self.recent = recent
        self.historyLoaded = historyLoaded
        self.dismissAction = dismissAction
        self.onSelect = onSelect
    }

    var body: some View {
        let snapshot = EmojiPickerCatalog.build(
            categories: categories,
            recent: recent,
            query: filterText,
            historyLoaded: historyLoaded,
            uncategorizedTitle: FlareAppleUILocalization.string(
                "emoji_category_other",
                fallback: "Other"
            ),
            recentTitle: FlareAppleUILocalization.string(
                "emoji_recently_used",
                fallback: "Recently used"
            )
        )
        let currentActiveSection = activeSectionID ?? snapshot.navigableSectionIDs.first

        VStack(spacing: 0) {
            EmojiSearchHeader(
                text: $filterText,
                dismissAction: dismissAction
            )

            ScrollViewReader { scrollProxy in
                ScrollView {
                    if snapshot.isSearching {
                        searchResultsGrid(snapshot.searchResults)
                    } else {
                        sectionedGrid(snapshot: snapshot)
                    }
                }
                .coordinateSpace(name: Self.scrollCoordinateSpace)
                .overlay {
                    if snapshot.showsEmptyState {
                        ListEmptyView(
                            LocalizedStringKey(snapshot.emptyStateKey),
                            icon: .faceSmile
                        )
                    }
                }
                .safeAreaInset(edge: .bottom, spacing: 0) {
                    if snapshot.showsCategoryDock {
                        EmojiCategoryDock(
                            sections: snapshot.sections,
                            activeSectionID: currentActiveSection,
                            showsDirectoryMenu: snapshot.showsDirectoryMenu
                        ) { targetID in
                            activeSectionID = targetID
                            scrollSpyUnlockDate = Date().addingTimeInterval(0.35)
                            withAnimation(.easeInOut(duration: 0.22)) {
                                scrollProxy.scrollTo(targetID, anchor: .top)
                            }
                        }
                    }
                }
            }
        }
        .onChange(of: snapshot.navigableSectionIDs) { _, newIDs in
            sectionMinY = sectionMinY.filter { newIDs.contains($0.key) }
            if let active = activeSectionID, !newIDs.contains(active) {
                activeSectionID = newIDs.first
            } else if activeSectionID == nil {
                activeSectionID = newIDs.first
            }
        }
        #if os(iOS)
        .sensoryFeedback(.selection, trigger: selectionCount)
        #endif
    }

    private func searchResultsGrid(_ matches: [EmojiPickerSearchMatch]) -> some View {
        let indexedMatches = matches.enumerated().map { index, match in
            (
                id: EmojiPickerCatalog.tileIdentity(
                    sectionID: .category("search"),
                    index: index,
                    shortcode: match.emoji.shortcode
                ),
                match: match
            )
        }
        return LazyVGrid(columns: gridColumns, spacing: 4) {
            ForEach(indexedMatches, id: \.id) { entry in
                EmojiTileButton(
                    item: entry.match.emoji,
                    categoryTitle: entry.match.categoryTitle
                ) {
                    handleSelect(entry.match.emoji)
                }
            }
        }
        .padding(.horizontal, gridHorizontalPadding)
        .padding(.vertical, 8)
    }

    private func sectionedGrid(snapshot: EmojiPickerSnapshot) -> some View {
        LazyVStack(alignment: .leading, spacing: 0, pinnedViews: [.sectionHeaders]) {
            ForEach(snapshot.sections) { section in
                let indexedItems = section.items.enumerated().map { index, item in
                    (
                        id: EmojiPickerCatalog.tileIdentity(
                            sectionID: section.id,
                            index: index,
                            shortcode: item.shortcode
                        ),
                        item: item
                    )
                }

                Color.clear
                    .frame(height: 0)
                    .id(section.id)

                Section {
                    LazyVGrid(columns: gridColumns, spacing: 4) {
                        ForEach(indexedItems, id: \.id) { entry in
                            EmojiTileButton(
                                item: entry.item,
                                categoryTitle: section.displayTitle
                            ) {
                                handleSelect(entry.item)
                            }
                        }
                    }
                    .padding(.horizontal, gridHorizontalPadding)
                    .padding(.top, 4)
                    .padding(.bottom, 10)
                    .onGeometryChange(for: CGFloat.self) { proxy in
                        proxy.frame(in: .named(Self.scrollCoordinateSpace)).minY
                    } action: { minY in
                        updateSectionMinY(
                            minY,
                            for: section.id,
                            orderedIDs: snapshot.navigableSectionIDs
                        )
                    }
                    .onDisappear {
                        sectionMinY.removeValue(forKey: section.id)
                    }
                } header: {
                    if section.showsHeader {
                        EmojiStickySectionHeader(
                            title: section.displayTitle,
                            count: section.items.count
                        )
                    }
                }
            }
        }
    }

    private func updateSectionMinY(
        _ minY: CGFloat,
        for sectionID: EmojiPickerSectionID,
        orderedIDs: [EmojiPickerSectionID]
    ) {
        sectionMinY[sectionID] = minY
        guard Date() >= scrollSpyUnlockDate else { return }
        if let resolved = EmojiPickerScrollSpy.activeSection(
            orderedIDs: orderedIDs,
            headerMinYByID: sectionMinY,
            threshold: 44
        ), resolved != activeSectionID {
            activeSectionID = resolved
        }
    }

    private func handleSelect(_ item: UiEmoji) {
        selectionCount += 1
        onSelect(item)
    }

    private var gridColumns: [GridItem] {
        #if os(iOS)
        [GridItem(.adaptive(minimum: 46, maximum: 56), spacing: 4)]
        #else
        [GridItem(.adaptive(minimum: 38, maximum: 46), spacing: 4)]
        #endif
    }

    private var gridHorizontalPadding: CGFloat {
        #if os(iOS)
        12
        #else
        10
        #endif
    }
}
