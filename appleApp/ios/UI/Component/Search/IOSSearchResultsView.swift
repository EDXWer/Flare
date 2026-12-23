import FlareAppleCore
import FlareAppleUI
@preconcurrency import KotlinSharedUI
import SwiftUI

struct IOSSearchResultsView: View {
    let state: SearchState
    let onSelectHashtag: (String) -> Void
    let onSelectUser: (UiProfile) -> Void
    let onRefresh: () async -> Void

    var body: some View {
        VStack(spacing: 0) {
            IOSSearchTabBar(
                tabs: state.tabs,
                selectedTabId: state.selectedTabId,
                filters: state.selectedTabFilters,
                selectedFilterId: state.selectedFilterId,
                onSelectTab: state.selectTab,
                onSelectFilter: state.selectFilter
            )

            contentArea
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }

    @ViewBuilder
    private var contentArea: some View {
        if state.isSearchUnavailable || state.isSelectedTabEmpty {
            ScrollView {
                Color.clear
                    .frame(maxWidth: .infinity, minHeight: 1)
            }
            .overlay {
                ListEmptyView(
                    state.isSearchUnavailable ? "search_unavailable_title" : "search_empty_title",
                    icon: .magnifyingGlass
                )
                .allowsHitTesting(false)
            }
            .background(Color.flareSystemGroupedBackground)
            .refreshable {
                await onRefresh()
            }
        } else {
            let viewId = "\(state.query):\(state.selectedTabId ?? ""):\(state.selectedFilterId ?? "")"
            switch state.selectedTabKind {
            case .timeline:
                GeometryReader { proxy in
                    let columnCount = TimelineColumnPolicy.adaptive.columnCount(for: proxy.size.width)
                    UITimelineCollectionView(
                        data: state.selectedTimeline,
                        detailStatusKey: nil,
                        columnCount: columnCount
                    )
                    .id("timeline:\(viewId)")
                    .modifier(TimelineListBackground(columnPolicy: .adaptive))
                    .refreshable {
                        await onRefresh()
                    }
                }
            case .gallery:
                UIGalleryTimelinePagingView(data: state.selectedTimeline)
                    .id("gallery:\(viewId)")
                    .background(Color.flareSystemGroupedBackground)
                    .refreshable {
                        await onRefresh()
                    }
            case .users:
                GeometryReader { proxy in
                    let columnCount = TimelineColumnPolicy.adaptive.columnCount(for: proxy.size.width)
                    UITimelineCollectionView(
                        detailStatusKey: nil,
                        userData: state.selectedUsers,
                        columnCount: columnCount,
                        onUserSelected: onSelectUser
                    )
                    .id("users:\(viewId)")
                    .modifier(TimelineListBackground(columnPolicy: .adaptive))
                    .refreshable {
                        await onRefresh()
                    }
                }
            case .hashtags:
                IOSSearchHashtagListView(
                    data: state.selectedHashtags,
                    onSelect: onSelectHashtag
                )
                .id("hashtags:\(viewId)")
                .refreshable {
                    await onRefresh()
                }
            default:
                Color.clear
            }
        }
    }
}
