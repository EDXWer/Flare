import FlareAppleCore
import FlareAppleUI
@preconcurrency import KotlinSharedUI
import SwiftUI

struct IOSSearchTabBar: View {
    @Environment(\.timelineAppearance.timelineDisplayMode) private var timelineDisplayMode

    let tabs: [SearchTabDescriptor]
    let selectedTabId: String?
    let filters: [SearchTabFilterOption]
    let selectedFilterId: String?
    let onSelectTab: (String) -> Void
    let onSelectFilter: (String) -> Void

    var body: some View {
        if SearchTabBarLayout.shouldShowBar(tabCount: tabs.count, filterCount: filters.count) {
            let style = FlareTabBarStyle(timelineDisplayMode: timelineDisplayMode)
            let showsTabStrip = SearchTabBarLayout.shouldShowTabStrip(tabCount: tabs.count)
            let showsFilter = SearchTabBarLayout.shouldShowFilterPicker(filterCount: filters.count)
            let showsPillTabs = style == .pill && showsTabStrip

            VStack(spacing: 0) {
                HStack(spacing: 8) {
                    if showsTabStrip {
                        ScrollViewReader { proxy in
                            ScrollView(.horizontal) {
                                HStack(spacing: style == .pill ? FlarePillTabMetrics.spacing : 0) {
                                    ForEach(tabs, id: \.id) { tab in
                                        let selected = selectedTabId == tab.id
                                        Button {
                                            onSelectTab(tab.id)
                                        } label: {
                                            tabLabel(tab.title.text, style: style, selected: selected)
                                        }
                                        .buttonStyle(.plain)
                                        .id(tab.id)
                                        .accessibilityAddTraits(selected ? .isSelected : [])
                                    }
                                }
                                .padding(.leading, style == .pill ? FlarePillTabMetrics.edgeInset : 4)
                                .padding(.trailing, showsFilter ? 0 : (style == .pill ? FlarePillTabMetrics.edgeInset : 4))
                            }
                            .scrollIndicators(.hidden)
                            .onChange(of: selectedTabId) { _, newTabId in
                                guard let newTabId else { return }
                                withAnimation(.easeInOut(duration: 0.2)) {
                                    proxy.scrollTo(newTabId, anchor: .center)
                                }
                            }
                        }
                    } else {
                        Spacer(minLength: 0)
                    }

                    if showsFilter,
                       let selectedFilter = filters.first(where: { $0.id == selectedFilterId }) ?? filters.first {
                        Menu {
                            ForEach(filters, id: \.id) { option in
                                Button {
                                    onSelectFilter(option.id)
                                } label: {
                                    if option.id == selectedFilter.id {
                                        Label(option.title.text, systemImage: "checkmark")
                                    } else {
                                        Text(option.title.text)
                                    }
                                }
                            }
                        } label: {
                            HStack(spacing: 4) {
                                Text(selectedFilter.title.text)
                                    .lineLimit(1)
                                Image(systemName: "chevron.down")
                                    .font(.caption2)
                                    .accessibilityHidden(true)
                            }
                            .font(.subheadline)
                            .foregroundStyle(.primary)
                            .padding(.horizontal, 12)
                            .frame(minHeight: 44)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(Text("status_detail_filter", bundle: FlareAppleUILocalization.bundle))
                        .accessibilityValue(Text(selectedFilter.title.text))
                    }
                }
                .fixedSize(horizontal: false, vertical: true)
                .frame(minHeight: 44)
                .padding(.vertical, showsPillTabs ? FlarePillTabMetrics.cardSpacing : 0)

                if style.showsDivider {
                    Divider()
                }
            }
            .background {
                if style == .pill {
                    Rectangle()
                        .fill(.bar)
                        .overlay(alignment: .bottom) {
                            Divider()
                                .opacity(0.35)
                        }
                } else {
                    Color.flareSystemBackground
                }
            }
        }
    }

    @ViewBuilder
    private func tabLabel(_ title: String, style: FlareTabBarStyle, selected: Bool) -> some View {
        switch style {
        case .underline:
            Text(title)
                .font(.subheadline.weight(selected ? .semibold : .regular))
                .foregroundStyle(selected ? Color.primary : Color.secondary)
                .lineLimit(1)
                .padding(.horizontal, 12)
                .frame(minHeight: 44)
                .contentShape(Rectangle())
                .overlay(alignment: .bottom) {
                    if selected {
                        Capsule().fill(Color.accentColor).frame(height: 2)
                    }
                }
        case .pill:
            Text(title)
                .font(.subheadline.weight(selected ? .semibold : .regular))
                .foregroundStyle(selected ? Color.primary : Color.secondary)
                .lineLimit(1)
                .flarePillTabLabel()
                .background {
                    if selected {
                        FlarePillTabIndicator()
                    }
                }
                .flarePillTabRowItem()
        }
    }
}
