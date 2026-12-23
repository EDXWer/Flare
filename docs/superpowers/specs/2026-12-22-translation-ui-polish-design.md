# Translation UI Polish Design (Option A: Minimal Native)

**Date:** 2026-12-22  
**Branch:** `unified_translation_button_layout` (PR #3014)  
**Scope:** Android (Compose + Material 3 Expressive), Desktop (Compose Fluent UI), iOS (UIKit + SwiftUI), macOS (SwiftUI + RSS `WKWebView`). Web remains out of scope.

---

## 1. Goals

Polish Flare's unified translation bar and bilingual text display into a restrained, native-feeling reading experience (inspired by X's lightweight inline affordance) while resolving visual noise, heavy iconography, flat bilingual hierarchy, inverted proximity spacing, and undersized Android loading indicators across all native platforms.

---

## 2. Translation Bar Specification

### 2.1 Unified Stroke Iconography
Replace `FontAwesomeIcons.Solid.Language` and `FontAwesomeIcons.Solid.TriangleExclamation` (and mixed Apple SF Symbol usage) with one unified thin-stroke (`1.45px` stroke, `16×16` viewBox, round caps/joins) vector icon pair across all platforms:

- **Translate (`文A`)**: Same outline paths currently used in `MacRssTranslationBarHTML.translateIconSVG`.
- **Warning (Triangle)**: Same outline triangle + exclamation mark paths used in `MacRssTranslationBarHTML.errorIconSVG`.
- **Sizing**: `13.dp` in Compose, `13pt` (scaled with Dynamic Type on iOS) in SwiftUI/UIKit, `13px` in macOS RSS HTML.
- **Implementation**:
  - Compose: Dedicated `TranslationBarIcons.Translate` and `TranslationBarIcons.Warning` `ImageVector`s in `compose-ui`.
  - Apple: Shared `TranslationBarIcons` CoreGraphics/template image helper in `FlareAppleUI` used by both `TranslationBarView` (SwiftUI) and `TranslationBarUIView` (UIKit), matching `MacRssTranslationBarHTML` SVGs 1:1 with zero iOS 17.4 version gates.

### 2.2 Four-State Visual Hierarchy & Copy
No resting background pill and no border. Single-line `caption` typography with tail truncation.

| Status | Leading Visual | Copy (EN / zh-Hans) | Color Treatment | Interaction |
| --- | --- | --- | --- | --- |
| **Idle** | `Translate` stroke icon | `Show translation` / `显示翻译` | Restrained primary (~85% accent blended toward neutral/alpha); full primary on hover/press | Clickable button |
| **Translating** | Platform progress indicator (see §2.3) | `Translating…` / `翻译中…` | Secondary text color | Non-interactive, absorbs taps, disabled a11y |
| **Translated** | `Translate` stroke icon (secondary) | `Translated from <Lang> · Show original` / `翻译自<Lang> · 查看原文` (fallback: `Translated · Show original` / `已翻译 · 查看原文`) | Prefix + icon in secondary color; `·` at 50% secondary; `Show original` / `查看原文` in restrained primary (~85%) | Clickable button (toggles back to original) |
| **Failed** | `Warning` stroke icon | `Translation failed, tap to retry` / `翻译失败，点击重试` | Restrained error red (~90% alpha, full on hover) | Clickable retry button |

**Localization adjustments (`compose-ui` `strings.xml` + Apple `Localizable.xcstrings`):**
- `translation_bar_translating` (`zh-rCN` / `zh-Hans`): `翻译中` → `翻译中…`
- `translation_bar_translated_from` (`zh-rCN` / `zh-Hans`): `翻译自 %1$s` / `翻译自 %@` → `翻译自%1$s` / `翻译自%@`
- New string `translation_bar_show_original`: `Show original` / `查看原文`
- Existing `TranslationBarFormatting.label(for:)` remains accurate for the primary status phrase; add a dedicated structured formatting helper (e.g. `TranslationBarFormatting.displayParts(for:)`) returning prefix + optional action cue (`Show original`) and combined accessibility label so SwiftUI, UIKit, and RSS HTML stay consistent.

### 2.3 Loading Indicator Sizing
- **Android Compose**: Increase Material 3 Expressive `LoadingIndicator` from `12.dp` to `16.dp` so the morphing expressive polygon renders crisply rather than collapsing into an indistinct dot.
- **Desktop Compose (Fluent)**: `ProgressRing` at `14.dp`.
- **iOS / macOS SwiftUI**: `ProgressView().controlSize(.mini)` neatly framed to match the `13pt` optical icon slot.
- **iOS UIKit**: `UIActivityIndicatorView` scaled cleanly to `max(ceil(font.capHeight) + 2, 13)`.
- **macOS RSS HTML**: `11px` crisp thin border spinner.

### 2.4 Micro-Interactions & Transitions
- **Leading alignment**: Icon's visual left edge stays strictly flush with the post body text below it.
- **Hover / Press affordance**:
  - **Compose**: `RoundedCornerShape(6.dp)` clip on clickable surface; subtle Desktop hover highlight (`contentColor @ 6%`); rounded touch ripple on Android.
  - **SwiftUI (macOS / iOS)**: Custom `TranslationBarButtonStyle` showing pointing-hand cursor + subtle `Color.primary.opacity(0.06)` rounded background (`6pt` radius, inset outward in background so text origin never shifts) on macOS hover, and `0.55` opacity press feedback on iOS.
  - **UIKit (`TranslationBarUIView`)**: Touch highlight (`alpha = 0.55` on touch-down, smooth `0.12s` restore on touch-up/cancel).
  - **macOS RSS HTML**: Replace `text-decoration: underline` hover with matching subtle rounded hover background (`border-radius: 6px; padding: 2px 6px; margin-left: -6px`).
- **State transitions**:
  - **Compose**: Lightweight `AnimatedContent` (`fadeIn(160ms) togetherWith fadeOut(120ms)`) keyed on `state.status`.
  - **SwiftUI**: Smooth `.animation(.easeInOut(duration: 0.16), value: state.status)`.
  - **UIKit**: Cross-dissolve (`UIView.transition`, `0.16s`) ONLY when transitioning status on an already-configured bar (never during initial configure or cell reuse).

---

## 3. Gestalt Proximity Spacing ("上松下紧")

Ensure the translation bar visually groups with the text block *below* it rather than clinging to the author header *above* it:

- **Above bar (from header / metadata)**: `6–8.dp/pt` (e.g., `6` in compact/quote/reply/feed cards, `8` under full-width headers and detail screens).
- **Below bar (to body / CW / title / bio)**: `2–4.dp/pt`.
- Key adjustments:
  - `StatusUIKitView.contentSpacing(before:after:)`: header → bar = `6` (compact/quote) / `8` (full-width); bar → text = `3` (fixing the current inverted `4pt` top / `8pt` bottom).
  - `StatusView.swift` & `CommonStatusComponent.kt`: tighten bar-to-body spacing to `3–4dp/pt` while preserving `6–8dp/pt` clearance under the header.
  - `ReplyPreview*`, `Feed*`, `ProfileHeader*`, `ArticleScreen`, `MangaDetail*`, `MacRssTranslationBarHTML`: apply the same looser-top / tighter-bottom rhythm.

---

## 4. Bilingual Text Visual Hierarchy

Applies **only** when `showOriginalWithTranslation == true` and a translation is actively displayed alongside the original text. Single-text display (original-only or translated-only) remains unchanged.

### 4.1 Visual Recipe
1. **Original text (top)**:
   - Color: Secondary text color (`StatusComponentDefaults.secondaryColor` / `.flareSecondaryText()` / `.flarePostSecondaryLabel`).
   - Size: Gently stepped down (~`0.92x` of body font size in Compose & SwiftUI; `.subheadline` / `0.92x` scaled body font in UIKit) so it stays comfortable to cross-reference without competing with the translation.
2. **Short Hairline Divider (between original and translation)**:
   - Dimensions: **`24.dp/pt` wide × `1.dp/pt` tall**, leading-aligned, pill/rounded ends.
   - Color: Secondary color at ~`25–28%` opacity (`secondaryColor.copy(alpha = 0.25f)` / `Color.secondary.opacity(0.28)` / `UIColor.separator.withAlphaComponent(0.6)`).
   - Vertical spacing: Compact `6.dp/pt` above and below.
3. **Translated text (bottom)**:
   - Full `100%` primary body font size, line spacing, and primary text color.

### 4.2 Covered Bilingual Surfaces
- **Compose**: `CommonStatusComponent` (post body + CW), `ReplyPreviewComponent`, `ProfileHeader` (bio), `GalleryStatusItem`, `FeedComponent` (split bilingual title & description via additive helper `visibleTitleParts`/`visibleDescriptionParts` on `UiTimelineV2.Feed`, preserving existing `visibleTitle`/`visibleDescription`).
- **SwiftUI**: `StatusView` (post body + CW), `ReplyPreviewView`, `ProfileHeader` (bio), `FeedView` (bilingual title & description).
- **iOS UIKit**: `StatusUIKitView` (post body + CW with pooled `24×1pt` hairline divider view), `ReplyPreviewUIView` (same), `FeedUIView` (attributed bilingual styling for title & description), `GalleryTimelinePagingView` (if bilingual body shown).

---

## 5. Verification Plan

1. **Unit & UI tests**:
   - Update & add formatting/rendering tests in Compose JVM (`TranslationBarTest`, `StatusTranslationTest`), macOS (`TranslationBarViewTests`, `MacRssTranslationBarHtmlTests`), and iOS (`TranslationBarUIViewTests`, `StatusPostPresentationTests`).
2. **Static checks & builds**:
   - `./gradlew :app:ktlintCheck :desktopApp:ktlintCheck`
   - JVM / Android unit tests and compile checks (kept separate from Kotlin/Native framework links to avoid heap OOM).
   - macOS & iOS Xcode builds + tests.
3. **Visual verification**:
   - Re-capture updated UI screenshots across Android M3E, Desktop Compose, macOS SwiftUI & RSS HTML, and iOS UIKit & SwiftUI to verify every polish detail visually.
