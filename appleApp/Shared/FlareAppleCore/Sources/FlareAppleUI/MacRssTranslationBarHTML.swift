import Foundation
import KotlinSharedUI

public enum MacRssTranslationBarHTML {
    public static let scheme = "flare-translate"
    public static let toggleHost = "toggle"
    public static let retryHost = "retry"

    private static let translateIconSVG =
        #"<svg class="flare-translation-icon" width="12" height="12" viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M2 3.5h7"/><path d="M5.5 2v1.5"/><path d="M7.5 3.5c-.5 2.4-2 4.6-4.5 6"/><path d="M3.5 5.5c.8 1.5 2 2.9 3.5 3.8"/><path d="M8.5 14l2.75-7 2.75 7"/><path d="M9.4 11.75h3.7"/></svg>"#

    private static let errorIconSVG =
        #"<svg class="flare-translation-icon" width="12" height="12" viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M7.14 2.5a1 1 0 0 1 1.72 0l5.4 9.25A1 1 0 0 1 13.4 13.25H2.6a1 1 0 0 1-.86-1.5Z"/><path d="M8 6v3"/><circle cx="8" cy="11.2" r="0.5" fill="currentColor" stroke="none"/></svg>"#

    public static func render(state: TranslationBarState?) -> String {
        guard let state else { return "" }
        let escapedLabel = escapeHTML(TranslationBarFormatting.label(for: state))

        let inner: String
        switch state.status {
        case .idle, .translated:
            inner = """
            <a href="\(scheme)://\(toggleHost)" class="flare-translation-bar flare-translation-bar--action">\(translateIconSVG)<span>\(escapedLabel)</span></a>
            """
        case .translating:
            inner = """
            <span class="flare-translation-bar flare-translation-bar--translating" aria-busy="true"><span class="flare-translation-spinner" aria-hidden="true"></span><span>\(escapedLabel)</span></span>
            """
        case .failed:
            inner = """
            <a href="\(scheme)://\(retryHost)" class="flare-translation-bar flare-translation-bar--error">\(errorIconSVG)<span>\(escapedLabel)</span></a>
            """
        }
        return "<div class=\"flare-translation-bar-container\">\(inner)</div>"
    }

    public static func styles(isDark: Bool) -> String {
        let accent = isDark ? "#58a6ff" : "#0969da"
        let secondary = isDark ? "#8b949e" : "#57606a"
        let error = isDark ? "#ff453a" : "#ff3b30"
        let spinnerTrack = isDark ? "rgba(139, 148, 158, 0.30)" : "rgba(87, 96, 106, 0.25)"

        return """
          .flare-translation-bar-container {
            margin: 0 0 12px 0;
          }
          .markdown-body .flare-translation-bar {
            display: inline-flex;
            align-items: center;
            gap: 4px;
            font-size: 12px;
            line-height: 1.4;
            text-decoration: none;
          }
          .markdown-body a.flare-translation-bar.flare-translation-bar--action {
            color: \(accent);
            cursor: pointer;
          }
          .markdown-body a.flare-translation-bar.flare-translation-bar--error {
            color: \(error);
            cursor: pointer;
          }
          .markdown-body a.flare-translation-bar:hover {
            text-decoration: underline;
          }
          .markdown-body .flare-translation-bar--translating {
            color: \(secondary);
            cursor: default;
            user-select: none;
          }
          .flare-translation-icon {
            flex-shrink: 0;
          }
          .flare-translation-spinner {
            display: inline-block;
            width: 10px;
            height: 10px;
            border: 1.5px solid \(spinnerTrack);
            border-top-color: \(secondary);
            border-radius: 50%;
            box-sizing: border-box;
            flex-shrink: 0;
            animation: flare-translate-spin 0.8s linear infinite;
          }
          @keyframes flare-translate-spin {
            to { transform: rotate(360deg); }
          }
        """
    }

    private static func escapeHTML(_ value: String) -> String {
        value
            .replacingOccurrences(of: "&", with: "&amp;")
            .replacingOccurrences(of: "<", with: "&lt;")
            .replacingOccurrences(of: ">", with: "&gt;")
            .replacingOccurrences(of: "\"", with: "&quot;")
            .replacingOccurrences(of: "'", with: "&#39;")
    }
}
