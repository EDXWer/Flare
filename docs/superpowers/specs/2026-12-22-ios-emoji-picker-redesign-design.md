# iOS Emoji Picker Redesign Design Spec

- **Date:** 2026-12-22
- **Status:** Approved
- **Primary Target:** Flare iOS (shared `FlareAppleUI`, with coordinated macOS adaptation)

---

## 1. Intent & Why

Flare's current custom emoji picker (`EmojiPopup.swift` in `FlareAppleUI`) is shared by two primary flows on iOS (and macOS):
1. **Compose emoji insertion** (`ComposeEmojiButton` in `ComposeActionBarContent.swift`)
2. **Post reaction picker** (`StatusAddReactionSheet.swift`)

Today, the iOS picker feels awkward and unpolished for four concrete reasons:
1. **Wall of collapsed text rows on open:** It renders a `List(.sidebar)` where every category in a multi-category server starts collapsed (`isExpanded = false`). Opening the emoji picker looks like a grouped settings screen rather than an emoji grid.
2. **Heavy full-screen interruption:** Both Compose (`.popover` adapting to a full sheet on iPhone) and `StatusAddReactionSheet` (full-height sheet in `Router.swift`) cover the entire screen with an empty `NavigationStack` header and a lone cancel `×` button.
3. **Broken search & clumsy bottom field:** A bare `TextField` capsule sits in `.safeAreaInset(edge: .bottom)` with no search icon or clear button. Worse, `filteredSections` only filters *categories* that contain a match—it does not filter individual emojis inside each category and does not auto-expand matching categories.
4. **Rough grid & missing polish:** `LazyVGrid` is nested inside `List` rows (hurting scrolling performance on large Misskey/Mastodon packs), tiles use bare `32×32` `NetworkImage` views with `.onTapGesture` (no button press feedback, no preview of `:shortcode:` for small custom text/meme stickers), and single-category servers skip recording emoji history (`addHistory` is omitted in the `data.data.count == 1` branch).

The goal of this redesign is to make Flare's custom emoji picker feel unmistakably native to modern iOS (lightweight, immediate, touch-friendly, aligned with Flare's Liquid Glass chrome) while scaling gracefully from small single-category packs to massive Misskey instances with dozens of categories and thousands of custom emojis.

---

## 2. Goals, Non-Goals, and Anti-Goals

### Goals
- **Immediate visual browsing:** Open directly into a clean, continuously scrollable emoji grid with recently used emojis at the top and sticky category headers—zero collapsed walls.
- **Lightweight iOS presentation:** Present as a resizable half-sheet (`.medium` and `.large` detents with visible drag indicator) on iPhone compact width so the user keeps post/composer context visible; keep Compose's `.popover` presentation on iPad and macOS, and keep `StatusAddReactionSheet` on `Router.sheet` (modal sheet on iPad regular width and macOS with an explicit close button).
- **Fast one-handed category navigation:** Provide a floating Liquid Glass category dock at the bottom displaying representative emoji thumbnails per category (plus Recent), synchronized bidirectionally with grid scroll, paired with a compact category directory menu for instances with many categories.
- **Accurate, instant emoji-level search:** Top compact search bar with search icon and clear button that filters individual emojis across `shortcode`, `searchKeywords`, and category name, displaying flat results immediately.
- **Continuous multi-emoji insertion in Compose:** Tapping an emoji while composing inserts it at the cursor without dismissing the picker, allowing rapid multi-emoji entry; dismissing happens via swipe-down, tapping outside, or tapping a compact **Done** button.
- **Single-tap react-and-dismiss for Reactions:** Tapping an emoji in `StatusAddReactionSheet` immediately sends the reaction, records history, and dismisses the sheet.
- **Coordinated macOS upgrade:** Because `EmojiPopup` lives in shared `FlareAppleUI`, macOS benefits from the same modern grid, search, and category navigation with macOS-appropriate popover/sheet sizing and close affordance.
- **Fix existing bugs:** Record history uniformly for all pick paths (including single-category servers) and ensure unique SwiftUI view identities across Recent and category sections.

### Non-Goals
- Changing Kotlin Multiplatform shared presenters or persistence (`EmojiHistoryPresenter`, `AddReactionPresenter`, `EmojiData`, `UiEmoji`, `EmojiDao`).
- Adding a Unicode system emoji picker or skin-tone selector (Flare's picker exclusively serves platform custom emojis from Mastodon, Misskey, and VVO/Weibo).
- Adding custom emoji favorites/pinning/reordering beyond existing local usage history.
- Redesigning Android, Desktop (Compose), or Web emoji pickers.

### Anti-Goals
- **Never hide emojis behind collapsed sections by default.**
- **Never take over the full screen by default on iPhone.**
- **Never stall scrolling on large instances** (e.g., 1,000+ custom emojis / 30+ categories) via nested `List` + `LazyVGrid` or per-pixel state thrashing.
- **Never trap macOS users** in a modal reaction sheet without an explicit close button or Escape key dismissal.
- **Never regress Compose cursor positioning** when inserting multiple emojis in sequence.

---

## 3. Constraints

- **Deployment Targets & Language:** iOS 17.0+, macOS 14.0+, Swift 6.3 (`SWIFT_DEFAULT_ACTOR_ISOLATION = MainActor`, `SWIFT_UPCOMING_FEATURE_MEMBER_IMPORT_VISIBILITY = YES`).
- **Shared Module:** `EmojiPopup`, `StatusAddReactionSheet`, `ComposeActionBarContent`, and `ComposeContentViewModel` all live in `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/`.
- **Liquid Glass Backport:** Use existing `SwiftUIBackports` `.backport.glassEffect(.regularInteractive, in: .capsule, fallbackBackground: .regularMaterial)` for iOS 26 Liquid Glass with clean material fallback on iOS 17–18.
- **Custom Emoji Data Shapes:**
  - **Mastodon:** Custom image emojis; uncategorized emojis arrive under key `""` (empty string); `shortcode` is normalized to `:name:`, `insertText` is `" :name: "`.
  - **Misskey:** Often 20–50+ named categories and 500–2,000+ custom emojis (including animated GIFs/WebP).
  - **VVO (Weibo):** Named Chinese categories; `shortcode` and `insertText` are bracketed phrases like `[doge]`.
  - **History:** `EmojiDao.getHistory` returns all historical entries ordered by `lastUse DESC` with **no SQL `LIMIT`**, loaded once per picker open in `EmojiHistoryPresenter` to prevent list flickering during selection.
- **Image Loading:** All emojis render via `NetworkImage(data: item.media, contentMode: .fit)` to preserve per-account proxy support and proper aspect-fit downsampling.
- **Localization:** Strings live in `appleApp/Shared/FlareAppleResource/Resources/Localizable.xcstrings` and are resolved via `FlareAppleUILocalization.bundle` / `FlareAppleUILocalization.string(...)`. Existing keys (`emoji_recently_used`, `emoji_search_placeholder`, `emoji_empty`, `emoji_search_empty`, `done`, `Cancel`) should be reused wherever applicable.

---

## 4. Approaches Considered

Three concrete iOS design paradigms were prototyped interactively and compared side-by-side against the current UI:

### Option A (Selected): Native Half-Sheet + Continuous Sticky-Header Grid + Floating Liquid Glass Bottom Category Dock
- **Reference:** iOS native emoji keyboard, Telegram sticker/emoji sheet, Ivory.
- **Structure:** `.medium`/`.large` half-sheet with compact top search bar, continuously expanded `ScrollView` + `LazyVGrid(pinnedViews: [.sectionHeaders])`, and a floating Liquid Glass capsule dock at the bottom using each category's first emoji as its icon, plus a trailing text directory `Menu` for jumping to named categories on large instances.
- **Trade-offs:** Best first-glance density, effortless one-handed category switching at thumb reach, visually cohesive with Flare iOS Liquid Glass. Pure thumbnail icons alone can be ambiguous on 30+ category servers—mitigated directly by the trailing directory `Menu` (and accessibility/hover labels).

### Option B (Rejected): Top Search + Horizontal Text-Pill Category Bar
- **Reference:** Weibo / Discord mobile pickers.
- **Structure:** Half-sheet with top search bar stacked above a horizontally scrollable row of icon+text category pills ("All", "Recent", category names), switching/filtering the grid below.
- **Trade-offs:** Category names are always readable in text, but stacking two header rows consumes ~40pt of precious half-sheet vertical viewport and puts category switching at the least ergonomic top edge on large phones.

### Option C (Rejected): Minimal High-Density Grid + Horizontal Recent Strip + Jump Menu Only
- **Reference:** Slack reaction picker.
- **Structure:** Horizontal row of recent emojis at top, search bar + dropdown jump menu below, and a bare high-density grid with no persistent category bar.
- **Trade-offs:** Maximizes raw grid area (~85% viewport), but lacks persistent visual category browsing/orientation when casually exploring unfamiliar custom packs.

### Decision Rationale
The user selected **Option A**, paired with **continuous multi-emoji insertion in Compose** (and single-tap dismiss for Reactions) and the trailing **category directory menu** on the bottom dock to eliminate ambiguity on large multi-category instances.

---

## 5. Detailed Design

### 5.1 Presentation & Entry Points

#### A. Post Reaction Picker (`StatusAddReactionSheet.swift` & `macos/UI/Navigation/Route.swift`)
- **iOS (User-aligned / Call):**
  - Remains routed via `appleApp/ios/UI/Route/Router.swift`'s `.sheet(item: $navigation.sheet)` inside a `NavigationStack` (our call: avoids rewriting `DeeplinkRoute` and UIKit/SwiftUI post-row anchoring for iPad).
  - Hide the empty navigation bar with `.toolbar(.hidden, for: .navigationBar)` so the compact search bar sits cleanly directly under the sheet grabber (on compact width) or sheet top inset (on iPad).
  - Apply `.presentationDetents([.medium, .large])` and `.presentationDragIndicator(.visible)` (renders as a half/full sheet with grabber on iPhone compact width).
  - **Size-class-aware dismiss action (Our call):** Read `@Environment(\.horizontalSizeClass)`:
    - When `horizontalSizeClass == .compact` (iPhone half-sheet): configure `EmojiPopup` with `dismissAction: .none` (users dismiss via swipe-down, tapping dimmed backdrop, or tapping an emoji).
    - When `horizontalSizeClass == .regular` (iPad centered modal page sheet, where backdrop taps do not dismiss and detents/grabbers do not apply on iPadOS 17): configure `EmojiPopup` with `dismissAction: .close { dismiss() }` so mouse/trackpad/touch/VoiceOver users always have a clear close button alongside hardware Esc.
  - Selecting an emoji invokes `presenter.state.select(emoji: emoji)`, records history inside `EmojiPopup`, and calls `dismiss()`.
  - Center `ProgressView()` in `.frame(maxWidth: .infinity, maxHeight: .infinity)` while `presenter.state.emojis` is loading so the sheet never collapses awkwardly; on iPad regular width and macOS, keep the top-trailing close button visible during loading/error states too so users can always cancel out cleanly.
- **macOS (Our call):**
  - Presented as a modal sheet from `appleApp/macos/UI/Navigation/Route.swift` (bump frame from `400×300` to `400×380` so search bar, grid, and bottom dock breathe comfortably).
  - Because macOS sheets cannot be swiped away, configure `EmojiPopup` with `dismissAction: .close { dismiss() }` (renders a compact close button in the top header row and supports Esc via `.keyboardShortcut(.cancelAction)`).

#### B. Compose Emoji Picker (`ComposeActionBarContent.swift`, `ComposeContentViewModel.swift`, `ComposeScreen.swift`, `MacComposeScreen.swift`)
- **iOS (Decided):**
  - In `ComposeEmojiButton`, replace the inner `NavigationStack` + cancel toolbar with `EmojiPopup` directly inside `.popover(isPresented: isPresented, arrowEdge: .bottom)`:
    - `.frame(idealWidth: 360, idealHeight: 440)` (used for iPad popover sizing)
    - `.presentationDetents([.medium, .large])` and `.presentationDragIndicator(.visible)` (adapts `.popover` into a clean half/full sheet on iPhone compact width, matching `ComposeScreen.accountPickerPopover`).
  - Configure `EmojiPopup` with `dismissAction: .done { isPresented.wrappedValue = false }` so the user sees a compact **Done** button beside the search bar (and can also swipe down or tap outside on iPhone, or click outside on iPad).
  - **Continuous insertion (Decided by user):**
    - In `ComposeContentViewModel.swift`, `addEmoji(emoji:)` must **not** set `showEmoji = false` (or remove the dismissal from `ComposeScreen.swift`'s `onSelectEmoji` handler while updating `ComposeContentViewModel.addEmoji` so callers don't accidentally close the sheet).
    - In `ComposeScreen.swift`'s `insert(_ s: String)`, keep existing cursor-advancing insertion on `uiTextView` (which already advances `selectedRange` and scrolls the inserted range into view for repeated taps), and add a safe fallback `viewModel.text += s` if `uiTextView == nil`.
- **macOS (Our call):**
  - Keep `.popover(isPresented: isPresented, arrowEdge: .bottom)` with `.frame(width: 380, height: 380)`.
  - Configure `EmojiPopup` with `dismissAction: .done { isPresented.wrappedValue = false }` (or clicking outside / Esc dismisses naturally).
  - In `MacComposeScreen.swift`, remove `showEmojiPopover = false` inside `onSelectEmoji` so macOS Compose also supports continuous insertion consistently.
  - Note: While `MacComposeScreen.swift` currently appends `viewModel.text += emoji.insertText`, keep that existing insertion mechanism unless inserting at `nsTextView` cursor is trivial and safe (left to builder, see Section 6).

---

### 5.2 Pure Catalog, Ordering, & Search Model (`EmojiPickerCatalog`)

To keep UI code lean and enable thorough Swift unit testing in `appleApp/iosTests/`, extract deterministic data preparation into a pure Swift model (e.g., `EmojiPickerCatalog` / `EmojiPickerSection` in `FlareAppleUI`):

- **Section Identifiers (`EmojiPickerSectionID: Hashable, Sendable`):**
  - `.recent`
  - `.category(String)` (using the raw category key from `EmojiData.data`)
- **Recent Section Rules (Our call):**
  - Included only when `trimmedQuery.isEmpty` and resolved history is non-empty.
  - **Cap displayed recent items to 24** (`history.prefix(24)`) because `EmojiDao.getHistory` has no SQL limit; without a cap, heavy users would scroll past dozens of rows before reaching categories.
  - Deduplicate by `shortcode` preserving order just in case.
- **Category Section Rules (Our call):**
  - Drop categories with empty `[UiEmoji]`.
  - Sort named categories deterministically using `localizedStandardCompare` (natural alphabetical order).
  - If an empty-string `""` uncategorized bucket exists (common on Mastodon), place it **after** named categories (or as the sole section when no named categories exist) and display a localized fallback title (`emoji_category_other` -> `"Other"` / `"其他"`).
  - **Single-section header suppression:** When there is no Recent section AND only 1 category whose raw key is `""` (uncategorized), omit the section header to avoid pointless chrome.
- **Search Filtering Rules (Decided + Bugfix):**
  - Normalize query with `filterText.trimmingCharacters(in: .whitespacesAndNewlines)`.
  - When non-empty, flatten across ordered categories and keep individual emojis where **any** of the following matches (`localizedCaseInsensitiveContains(query)`):
    1. `emoji.shortcode`
    2. any string in `emoji.searchKeywords`
    3. the section's raw category name or display name
  - Deduplicate matching emojis by `shortcode` (first match wins) so SwiftUI `ForEach` IDs are guaranteed unique.
  - Render matches as a single flat grid with a lightweight header showing match count (or straight grid); hide the bottom category dock while searching.
  - Empty state:
    - When all categories are empty and history is empty/errored -> `ListEmptyView("emoji_empty", icon: .faceSmile)`.
    - When query is non-empty and filtered results are empty -> `ListEmptyView("emoji_search_empty", icon: .faceSmile)`.
- **Uniform History Recording (Bugfix):**
  - Route every tap (Recent, category section, single-category, or search result) through a single `handleSelect(_ emoji: UiEmoji)` function that invokes `onItemClicked(emoji)` and `presenter.state.addHistory(emoji: emoji)`.
  - Note: Because `EmojiHistoryPresenter` loads history once per presentation (`produceState` without a live Flow), tapping emojis in Compose continuous-insert mode does **not** shift or flicker the grid underneath the user's finger.

---

### 5.3 Visual Layout & Interaction Details

#### 1. Top Search & Action Header (Pinned at Top)
- Placed cleanly at the top of the sheet/popover (with subtle top padding below the iOS sheet grabber).
- Layout: `HStack(spacing: 8)` containing:
  - **Search field capsule:** Rounded capsule (`Color.secondary.opacity(0.12)` / `.quaternary` fill), leading `magnifyingglass` SF Symbol (`.secondary`), single-line `TextField` using `emoji_search_placeholder` (`.autocorrectionDisabled()`, `.textInputAutocapitalization(.never)` on iOS), and trailing clear button (`xmark.circle.fill`) visible when `!filterText.isEmpty`.
  - **Optional trailing dismiss button** controlled by `EmojiPopupDismissAction`:
    - `.none`: omitted (iPhone compact Reaction half-sheet).
    - `.done(action)`: compact `"Done"` (`done` localized key) text button in `.accentColor` with `.fontWeight(.semibold)` (Compose on iOS/macOS).
    - `.close(action)`: compact circular `xmark` icon button with `"Cancel"` accessibility label and `.keyboardShortcut(.cancelAction)` (iPad regular-width Reaction sheet & macOS Reaction sheet).

#### 2. Continuous Emoji Grid (`ScrollViewReader` + `ScrollView` + `LazyVGrid`)
- Replace `List(.sidebar)` entirely with `ScrollViewReader { scrollProxy in ScrollView { LazyVGrid(columns: ..., spacing: 4, pinnedViews: [.sectionHeaders]) { ... } } }`.
- **Grid Metrics (Our call):**
  - iOS: `GridItem(.adaptive(minimum: 46, maximum: 56), spacing: 4)` with `12pt` horizontal padding → ~6–7 columns on iPhone widths; tile touch target `44×44` min, emoji image `32×32` (`NetworkImage(data: item.media, contentMode: .fit)`).
  - macOS: `GridItem(.adaptive(minimum: 38, maximum: 46), spacing: 4)` with `10pt` horizontal padding → ~7–8 columns in 380–400pt popover; tile `36×36`, emoji image `28×28`.
  - Bottom clearance: When the floating bottom dock is shown, apply `.safeAreaInset(edge: .bottom)` (or equivalent bottom content margin) so the last row of emojis scrolls completely above the floating dock with breathing room.
- **Sticky Section Headers:**
  - Full-width slim bar (`padding(.vertical, 6)`, `padding(.horizontal, 4)`) backed by translucent material / sheet background so scrolling emojis glide cleanly underneath without clashing text.
  - Leading: section title (`.footnote.weight(.semibold)`, `.secondary`, `lineLimit(1)`).
  - Trailing: subtle count (`"\(section.items.count)"`, `.caption2.monospacedDigit()`, `.tertiary`).
- **Tile Identity, Feedback, & Preview:**
  - Stable section-scoped `ForEach` IDs (e.g., `"\(section.id.storageKey)|\(index)|\(item.shortcode)"`) to prevent duplicate-ID warnings when an emoji appears in both Recent and a category (or duplicated within a server's list).
  - Real `Button` with a custom `EmojiTileButtonStyle` providing crisp press animation (scale down to `0.86` + subtle rounded-rect highlight fill) so taps feel responsive, especially during rapid continuous insertion in Compose.
  - Light haptic feedback on iOS emoji selection (`.sensoryFeedback(.selection, trigger: selectionCount)`).
  - **Long-press preview (iOS, Our call):** Attach `.contextMenu` with a custom `preview:` showing the emoji enlarged (`64×64` `NetworkImage(data: item.media, contentMode: .fit)`), its `:shortcode:` in monospaced caption, and its category name, plus a direct primary action button to select/insert the emoji. Using `.contextMenu` avoids gesture conflicts with `ScrollView` scrolling, integrates with native iOS haptics/Liquid Glass, and remains VoiceOver-accessible.
  - **Hover tooltip (macOS, Our call):** `.help(item.shortcode)` on every emoji button.
  - **Accessibility:** `.accessibilityLabel(Text(verbatim: item.shortcode))` preserved on every tile.

#### 3. Floating Liquid Glass Category Dock (Bottom)
- **Visibility rule:** Displayed when `trimmedQuery.isEmpty` AND `navigableSections.count >= 2` (for example, Recent + ≥1 category, or ≥2 categories). Hidden during search or when there is only 1 total section.
- **Visual styling:**
  - Centered horizontally in `.safeAreaInset(edge: .bottom)` with `padding(.horizontal, 12)` and `padding(.bottom, 8)`.
  - On iOS: `.backport.glassEffect(.regularInteractive, in: .capsule, fallbackBackground: .regularMaterial)` with inner horizontal padding `6pt` and vertical padding `4pt`.
  - On macOS: `.background(.regularMaterial, in: Capsule())` with a subtle hairline stroke (`.overlay(Capsule().strokeBorder(.separator.opacity(0.4), lineWidth: 0.5))`) and soft shadow.
- **Contents:**
  - Inner `ScrollViewReader` + `ScrollView(.horizontal, showsIndicators: false)` containing:
    - If Recent section exists: a `34×34` circular button with `Image(systemName: "clock")` (accessibility label `emoji_recently_used`), followed by a `16pt`-tall hairline vertical divider.
    - For each category section: a `34×34` circular button rendering the category's **first emoji** (`NetworkImage(data: firstEmoji.media, contentMode: .fit).frame(width: 22, height: 22)`), accessibility label set to the category's display title (and `.help(title)` on macOS).
    - Active item highlights with a soft accent-tinted circular pill (`Color.accentColor.opacity(0.18)` with subtle scale/opacity emphasis).
  - **Trailing Category Directory Menu (Decided):**
    - Separated from the horizontal icon strip by a `16pt` hairline vertical divider inside the trailing end of the capsule (shown whenever there are ≥2 category sections).
    - Uses a native SwiftUI `Menu` button (`Image(systemName: "list.bullet")` in a `34×34` tap target, accessibility label `emoji_categories`).
    - Lists every navigable section by text name (Recent + all categories, showing item count and a checkmark next to `activeSectionID`). Tapping any entry jumps smoothly to that section.
- **Bidirectional Scroll Sync (Our call):**
  - **Tap-to-scroll (Dock / Menu → Grid):** Sets `activeSectionID` immediately, temporarily suppresses scroll-spy updates (~350ms via a timestamp/task token), scrolls the main `ScrollViewProxy` to the target section header (`anchor: .top`), and scrolls the dock's `ScrollViewProxy` to center the active icon (`anchor: .center`).
  - **Scroll-spy (Grid → Dock):** Measure each section's header/anchor `minY` inside a named coordinate space on the `ScrollView` using `.onGeometryChange(for: CGFloat.self)` (supported natively on iOS 17+/macOS 14+ with Xcode 16+/Swift 6). Compute the active section as the last section whose top `minY <= threshold` (e.g., `24pt`), falling back to the first section when scrolled above top. Only mutate `activeSectionID` when the derived ID actually changes, and smoothly center the dock icon when it updates.

---

### 5.4 Localization Additions

Reuse existing keys in `appleApp/Shared/FlareAppleResource/Resources/Localizable.xcstrings`:
- `emoji_recently_used` ("Recently used" / "最近使用")
- `emoji_search_placeholder` ("Search for Emoji" / "搜索表情符号")
- `emoji_empty` ("No emoji available" / "暂无可用表情")
- `emoji_search_empty` ("No matching emoji" / "未找到匹配的表情")
- `done` ("Done" / "完成")
- `Cancel` ("Cancel" / "取消")

Add minimal new keys (English + Simplified Chinese + Traditional Chinese at minimum):
- `emoji_category_other`: `"Other"` / `"其他"` / `"其他"` (fallback display name for Mastodon's `""` uncategorized bucket)
- `emoji_categories`: `"Categories"` / `"表情分组"` / `"表情分組"` (category directory menu accessibility/label)
- `emoji_insert_action`: `"Select"` / `"选择"` / `"選擇"` (context menu primary action for long-press preview, neutral enough for both Compose and Reaction)

---

### 5.5 Testing & Verification Strategy

- **Unit Tests (`appleApp/iosTests/EmojiPickerCatalogTests.swift`):**
  - Section ordering: Recent first (when non-empty and query empty), named categories sorted naturally, `""` uncategorized placed last with fallback title; empty categories dropped.
  - Recent cap: >24 history items are capped at 24 and deduplicated in recency order.
  - Single uncategorized section hides redundant header; multi-section shows headers.
  - Search filtering: matches individual emojis by `shortcode`, `searchKeywords`, and category name (case-insensitive, trimmed whitespace), flattens & deduplicates results by `shortcode`, hides Recent and bottom dock while searching.
  - Dock visibility: hidden during search or when <2 navigable sections; visible when ≥2 navigable sections.
  - Scroll-spy pure resolver: given section `minY` offsets, picks the correct active section at top, mid-scroll, and bottom.
  - Compose state test: `ComposeContentViewModel.addEmoji(emoji:)` preserves `showEmoji == true` so continuous multi-emoji insertion remains open.
  - Reaction sheet close-button policy test: compact width uses `.none`, regular width / macOS uses `.close`.
- **Build & Test Verification:**
  - Run iOS unit test suite targeting `Flare` / `FlareAppleUI` and build both iOS simulator and macOS targets to confirm Swift 6 concurrency cleanliness and zero regressions.

---

## 6. What's Left to the Builder

The builder has full freedom on these implementation details so long as they preserve the design intent above:
1. **Exact visual micro-tuning:** Subtle spacing, font weights, corner radii, animation durations/spring curves, and dark-mode opacity tweaks for search bar fill, sticky header translucency, and dock capsule shadows.
2. **File organization inside `FlareAppleUI`:** Whether `EmojiPickerCatalog` and subviews (`EmojiSearchHeader`, `EmojiCategoryDock`, `EmojiTileButton`, `EmojiPreviewCard`) live in `EmojiPopup.swift` or split cleanly into dedicated companion files in `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/`.
3. **Scroll-spy implementation details:** Exact `minY` tracking container (e.g., invisible anchor per section vs. header geometry tracking) and debounce/lock timing so rapid inertial scrolling stays smooth at 60/120fps on large Misskey instances.
4. **macOS Compose cursor insertion:** Keeping `viewModel.text += emoji.insertText` in `MacComposeScreen.swift` vs. inserting at `nsTextView`'s `selectedRange` if clean and low-risk.
5. **Search field focus behavior on half-sheet:** Whether tapping search keeps system automatic sheet expansion to `.large` or explicitly nudges detent—standard SwiftUI keyboard avoidance on `.presentationDetents([.medium, .large])` is acceptable as long as search results remain comfortably visible above the keyboard.
