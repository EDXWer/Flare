@preconcurrency import KotlinSharedUI
import SwiftUI
import UIKit
import XCTest
@testable import Flare
@testable import FlareAppleUI

@MainActor
final class EmojiPickerPresentationTests: XCTestCase {
    private func makeEmoji(
        _ shortcode: String,
        category: String = "",
        keywords: [String] = []
    ) -> UiEmoji {
        UiEmoji(
            shortcode: shortcode,
            url: "https://example.invalid/\(shortcode).png",
            category: category,
            searchKeywords: keywords,
            insertText: " \(shortcode) ",
            proxy: ProxyRef.Unbound.shared
        )
    }

    func testComposeViewModelAddEmojiKeepsPickerOpenOnIOS() {
        let viewModel = ComposeContentViewModel(showEmoji: true)
        viewModel.addEmoji(emoji: makeEmoji(":blobcat_happy:", category: "Cats"))
        XCTAssertTrue(viewModel.showEmoji)
    }

    func testReactionDismissPolicyMatchesIOSCompactAndRegularSizeClasses() {
        XCTAssertFalse(StatusReactionDismissPolicy.prefersExplicitClose(isCompactWidth: true, isMacOS: false))
        XCTAssertTrue(StatusReactionDismissPolicy.prefersExplicitClose(isCompactWidth: false, isMacOS: false))
    }

    func testEmojiPopupContentHostsAndLaysOutAcrossCompactAndRegularWidths() throws {
        let categories: [String: [UiEmoji]] = [
            "Cats": [
                makeEmoji(":cat_happy:", category: "Cats", keywords: ["smile"]),
                makeEmoji(":cat_love:", category: "Cats", keywords: ["heart"]),
            ],
            "Weibo": [
                makeEmoji("[doge]", category: "Weibo", keywords: ["doge"]),
            ],
            "": [
                makeEmoji(":plain:", category: "", keywords: ["plain"]),
            ],
        ]
        let recent = [makeEmoji(":cat_happy:", category: "Cats", keywords: ["smile"])]
        let modes: [(CGSize, EmojiPopupDismissAction)] = [
            (CGSize(width: 390, height: 420), .none),
            (CGSize(width: 390, height: 420), .done {}),
            (CGSize(width: 540, height: 500), .close {}),
        ]

        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let previousWindow = scene.windows.first { $0.isKeyWindow }
        let window = UIWindow(windowScene: scene)
        defer {
            window.isHidden = true
            window.rootViewController = nil
            previousWindow?.makeKeyAndVisible()
        }

        for (size, dismissAction) in modes {
            let content = EmojiPopupContent(
                categories: categories,
                recent: recent,
                historyLoaded: true,
                dismissAction: dismissAction
            ) { _ in }
            let controller = UIHostingController(rootView: content)
            window.frame = CGRect(origin: .zero, size: size)
            window.rootViewController = controller
            window.makeKeyAndVisible()
            controller.view.frame = CGRect(origin: .zero, size: size)
            controller.view.setNeedsLayout()
            controller.view.layoutIfNeeded()

            XCTAssertEqual(controller.view.bounds.size, size)
            XCTAssertGreaterThan(controller.view.subviews.count, 0)
        }
    }
}
