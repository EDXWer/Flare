import KotlinSharedUI

public extension BottomBarBehavior {
    nonisolated var minimizesBarsOnScroll: Bool {
        self != .alwaysShow
    }

    nonisolated static func forMinimizeOnScroll(_ enabled: Bool) -> BottomBarBehavior {
        enabled ? .minimizeOnScroll : .alwaysShow
    }
}
