import FlareAppleCore
import FlareAppleUI
@preconcurrency import KotlinSharedUI
import SwiftUI
import SwiftUIBackports

struct IOSSearchTabBar: View {
    let tabs: [SearchTabDescriptor]
    let selectedTabId: String?
    let filters: [SearchTabFilterOption]
    let selectedFilterId: String?
    let onSelectTab: (String) -> Void
    let onSelectFilter: (String) -> Void

    var body: some View {
        if SearchTabBarLayout.shouldShowBar(tabCount: tabs.count, filterCount: filters.count) {
            let showsTabStrip = SearchTabBarLayout.shouldShowTabStrip(tabCount: tabs.count)
            let showsFilter = SearchTabBarLayout.shouldShowFilterPicker(filterCount: filters.count)

            HStack(spacing: 8) {
                if showsTabStrip {
                    ViewThatFits(in: .horizontal) {
                        tabButtonsRow
                            .padding(4)
                            .backport
                            .glassEffect(.regularInteractive, in: .capsule, fallbackBackground: .regularMaterial)

                        ScrollViewReader { proxy in
                            ScrollView(.horizontal) {
                                tabButtonsRow
                                    .padding(4)
                            }
                            .scrollIndicators(.hidden)
                            .fixedSize(horizontal: false, vertical: true)
                            .backport
                            .glassEffect(.regularInteractive, in: .capsule, fallbackBackground: .regularMaterial)
                            .onChange(of: selectedTabId) { _, newTabId in
                                guard let newTabId else { return }
                                withAnimation(.easeInOut(duration: 0.2)) {
                                    proxy.scrollTo(newTabId, anchor: .center)
                                }
                            }
                        }
                    }
                }

                Spacer(minLength: 0)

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
                                .font(.caption2.weight(.semibold))
                                .accessibilityHidden(true)
                        }
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(.primary)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 10)
                        .contentShape(Capsule(style: .continuous))
                    }
                    .buttonStyle(.plain)
                    .backport
                    .glassEffect(.regularInteractive, in: .capsule, fallbackBackground: .regularMaterial)
                    .accessibilityLabel(Text("status_detail_filter", bundle: FlareAppleUILocalization.bundle))
                    .accessibilityValue(Text(selectedFilter.title.text))
                }
            }
            .backport
            .glassEffectContainer()
            .padding(.horizontal, 16)
            .padding(.vertical, 6)
        }
    }

    private var tabButtonsRow: some View {
        HStack(spacing: FlarePillTabMetrics.spacing) {
            ForEach(tabs, id: \.id) { tab in
                let selected = selectedTabId == tab.id
                Button {
                    withAnimation(.spring(response: 0.25, dampingFraction: 0.85)) {
                        onSelectTab(tab.id)
                    }
                } label: {
                    Text(tab.title.text)
                        .font(.subheadline.weight(selected ? .semibold : .regular))
                        .foregroundStyle(selected ? Color.primary : Color.secondary)
                        .lineLimit(1)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 7)
                        .background {
                            if selected {
                                FlarePillTabIndicator()
                            }
                        }
                        .contentShape(Capsule(style: .continuous))
                }
                .buttonStyle(.plain)
                .id(tab.id)
                .accessibilityAddTraits(selected ? .isSelected : [])
            }
        }
    }
}
