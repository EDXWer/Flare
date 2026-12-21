import FlareAppleCore
import Foundation
import KotlinSharedUI
import SwiftUI

public enum TranslationBarFormatting {
    public static func label(for state: TranslationBarState) -> String {
        switch state.status {
        case .idle:
            FlareAppleUILocalization.string(
                "translation_bar_show",
                fallback: "Show translation"
            )
        case .translating:
            FlareAppleUILocalization.string(
                "translation_bar_translating",
                fallback: "Translating…"
            )
        case .translated:
            if let name = state.sourceLanguageDisplayName?.trimmingCharacters(in: .whitespacesAndNewlines),
               !name.isEmpty {
                FlareAppleUILocalization.string(
                    "translation_bar_translated_from",
                    fallback: "Translated from %@",
                    arguments: [name]
                )
            } else {
                FlareAppleUILocalization.string(
                    "translation_bar_translated_fallback",
                    fallback: "Translated"
                )
            }
        case .failed:
            FlareAppleUILocalization.string(
                "translation_bar_failed_retry",
                fallback: "Translation failed, tap to retry"
            )
        }
    }
}

public struct TranslationBarView: View {
    @Environment(\.openURL) private var openURL
    private let state: TranslationBarState
    private let onTap: (() -> Void)?

    public init(state: TranslationBarState, onTap: (() -> Void)? = nil) {
        self.state = state
        self.onTap = onTap
    }

    public var body: some View {
        let label = TranslationBarFormatting.label(for: state)
        switch state.status {
        case .idle, .translated:
            Button(action: performTap) {
                HStack(spacing: 4) {
                    Image(fontAwesome: .language)
                    Text(verbatim: label)
                }
                .font(.caption)
                .lineLimit(1)
                .foregroundStyle(.tint)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        case .translating:
            HStack(spacing: 4) {
                ProgressView()
                    .controlSize(.mini)
                    .accessibilityHidden(true)
                Text(verbatim: label)
            }
            .font(.caption)
            .lineLimit(1)
            .foregroundStyle(.secondary)
            .accessibilityElement(children: .combine)
            .accessibilityAddTraits(.isStaticText)
            .accessibilityRemoveTraits(.isButton)
            .disabled(true)
            .overlay {
                Color.clear
                    .contentShape(Rectangle())
                    .onTapGesture {}
                    .accessibilityHidden(true)
            }
        case .failed:
            Button(action: performTap) {
                HStack(spacing: 4) {
                    Image(systemName: "exclamationmark.triangle")
                    Text(verbatim: label)
                }
                .font(.caption)
                .lineLimit(1)
                .foregroundStyle(.red)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        }
    }

    private func performTap() {
        if let onTap {
            onTap()
        } else {
            ClickContextKt.onClicked(state.clickEvent)(
                ClickContext(launcher: AppleUriLauncher(openUrl: openURL))
            )
        }
    }
}
