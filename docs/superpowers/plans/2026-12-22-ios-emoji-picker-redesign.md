# iOS Emoji Picker Redesign Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Redesign Flare's shared Apple custom emoji picker (`EmojiPopup`) into a modern iOS-native half-sheet with an immediately expanded sticky-header grid, accurate emoji-level top search, floating Liquid Glass bottom category dock with directory menu, long-press preview, and continuous multi-emoji insertion in Compose (with coordinated iPad & macOS adaptation).

**Architecture:** Extract pure, deterministic sectioning, search filtering, scroll-spy resolution, and reaction-sheet dismiss policy into `EmojiPickerCatalog.swift` inside `FlareAppleUI`. Build focused SwiftUI subviews (`EmojiSearchHeader`, `EmojiCategoryDock`, `EmojiTileButton`, `EmojiStickySectionHeader`) in `EmojiPickerComponents.swift`, rewrite `EmojiPopup.swift` around `ScrollViewReader` + `LazyVGrid(pinnedViews: [.sectionHeaders])`, and update `StatusAddReactionSheet`, `ComposeActionBarContent`, `ComposeContentViewModel`, `ComposeScreen`, `MacComposeScreen`, and macOS `Route` for half-sheet presentation and continuous Compose insertion.

**Tech Stack:** Swift 6.3, SwiftUI, SwiftUIBackports (`.backport.glassEffect`), Kingfisher (`NetworkImage`), KotlinSharedUI (`UiEmoji`, `EmojiData`, `EmojiHistoryPresenter`), XcodeGen (`appleApp/project.yml`), XCTest (`MacTimelineTests`, `TimelineControllerTests`).

**Spec:** `docs/superpowers/specs/2026-12-22-ios-emoji-picker-redesign-design.md`

## Global Constraints

- Deployment targets: iOS 17.0+, macOS 14.0+, Swift 6.3 (`SWIFT_DEFAULT_ACTOR_ISOLATION = MainActor`, `SWIFT_UPCOMING_FEATURE_MEMBER_IMPORT_VISIBILITY = YES`).
- Do not modify Kotlin Multiplatform shared presenters, models, or Room DAOs (`EmojiHistoryPresenter`, `AddReactionPresenter`, `EmojiData`, `UiEmoji`, `EmojiDao`).
- Keep `EmojiPopup`, `StatusAddReactionSheet`, `ComposeActionBarContent`, and `ComposeContentViewModel` in shared `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/` compiling cleanly for both iOS and macOS.
- Render all custom emojis via `NetworkImage(data: item.media, contentMode: .fit)` so proxy resolution and aspect-fit downsampling stay intact.
- Use `SwiftUIBackports` `.backport.glassEffect(.regularInteractive, in: .capsule, fallbackBackground: .regularMaterial)` on iOS for the floating category dock, with `.regularMaterial` capsule styling on macOS.
- Reuse existing localization keys (`emoji_recently_used`, `emoji_search_placeholder`, `emoji_empty`, `emoji_search_empty`, `done`, `Cancel`) and add only `emoji_category_other`, `emoji_categories`, and `emoji_insert_action` to `appleApp/Shared/FlareAppleResource/Resources/Localizable.xcstrings` (`en`, `zh-Hans`, `zh-Hant`).
- Whenever Swift files are added or removed under `appleApp/`, run `cd appleApp && xcodegen generate` before invoking `xcodebuild`.

## Review Focus

- **Duplicate shortcodes across categories or history**: Search results must deduplicate by `shortcode` preserving first match, and grid `ForEach` identities must be scoped by section + index + shortcode so SwiftUI never drops or glitches duplicate custom emojis. (Pinned in Task 1 & Task 2)
- **Empty search state masked by non-empty Recent history**: When a user has recent history and types a query that matches zero emojis, `showsEmptyState` must be `true` with key `"emoji_search_empty"`, whereas an empty server with `historyLoaded == false` must stay non-empty until history finishes loading. (Pinned in Task 1)
- **Mastodon empty/whitespace category keys**: Uncategorized `""` (or whitespace-only) keys must sort *after* named categories using the localized fallback title (`"Other"` / `"其他"`), never sort first ahead of `"A"`, and suppress their section header when they are the sole section with no Recent history. (Pinned in Task 1)
- **Uncapped `EmojiDao.getHistory` (>24 items) & single-category history recording**: Recent emojis must be capped at 24 deduplicated entries in recency order, and tapping an emoji from any path (Recent, single-category, multi-category, search, or context-menu Select) must record history via one unified handler. (Pinned in Task 1 & Task 2)
- **iPad regular-width & macOS modal `StatusAddReactionSheet` dismissal (including loading/error states)**: Because regular-width iPad page sheets and macOS sheets lack swipe/backdrop dismissal, `StatusAddReactionSheet` must expose a close button both inside `EmojiPopup` (`dismissAction: .close`) and while `presenter.state.emojis` is loading or errored, while iPhone compact width uses `.none`. (Pinned in Task 1 & Task 3)

---

### Task 1: Pure `EmojiPickerCatalog`, Scroll-Spy Resolver, & Dismiss Policy

**Files:**
- Create: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/EmojiPickerCatalog.swift`
- Test: `appleApp/macosTests/EmojiPickerTests.swift`

**Interfaces:**
- Consumes: `UiEmoji` (`KotlinSharedUI`)
- Produces (all `public` or `internal` testable via `@testable import FlareAppleUI` in `EmojiPickerCatalog.swift`):
  - `public enum EmojiPickerSectionID: Hashable, Sendable` with cases `.recent` and `.category(String)` plus `public var storageKey: String`
  - `public struct EmojiPickerSection: Identifiable` with `public let id: EmojiPickerSectionID`, `public let rawCategory: String?`, `public let displayTitle: String`, `public let items: [UiEmoji]`, `public let showsHeader: Bool`, `public var dockIconEmoji: UiEmoji?`
  - `public enum EmojiPopupDismissAction` with cases `.none`, `.done(() -> Void)`, `.close(() -> Void)`
  - `public struct EmojiPickerSearchMatch`: `public let emoji: UiEmoji`, `public let categoryTitle: String`
  - `public struct EmojiPickerSnapshot`:
    - `public let sections: [EmojiPickerSection]`
    - `public let searchResults: [EmojiPickerSearchMatch]`
    - `public let isSearching: Bool`
    - `public let showsCategoryDock: Bool`
    - `public let showsDirectoryMenu: Bool`
    - `public let showsEmptyState: Bool`
    - `public let emptyStateKey: String`
    - `public var navigableSectionIDs: [EmojiPickerSectionID]`
    - `public var categorySections: [EmojiPickerSection]`
  - `public enum EmojiPickerCatalog`:
    - `public static let defaultRecentLimit = 24`
    - `public static func build(categories: [String: [UiEmoji]], recent: [UiEmoji], query: String, historyLoaded: Bool, uncategorizedTitle: String, recentTitle: String, recentLimit: Int = defaultRecentLimit) -> EmojiPickerSnapshot`
    - `public static func tileIdentity(sectionID: EmojiPickerSectionID, index: Int, shortcode: String) -> String`
  - `public enum EmojiPickerScrollSpy`:
    - `public static func activeSection(orderedIDs: [EmojiPickerSectionID], headerMinYByID: [EmojiPickerSectionID: CGFloat], threshold: CGFloat = 24) -> EmojiPickerSectionID?`
  - `public enum StatusReactionDismissPolicy`:
    - `public static func prefersExplicitClose(isCompactWidth: Bool, isMacOS: Bool) -> Bool`

- [ ] **Step 1: Write failing unit tests in `appleApp/macosTests/EmojiPickerTests.swift`**

Write `EmojiPickerTests` (`@MainActor final class EmojiPickerTests: XCTestCase`) with a helper `makeEmoji(_ shortcode: String, category: String = "", keywords: [String] = []) -> UiEmoji` using `ProxyRef.Unbound.shared` and assert:
```swift
func testSectionOrderingPlacesRecentFirstNamedNaturallyAndUncategorizedLast() {
    let categories: [String: [UiEmoji]] = [
        "": [makeEmoji(":plain:", category: "")],
        "Pack 10": [makeEmoji(":p10:", category: "Pack 10")],
        "Pack 2": [makeEmoji(":p2:", category: "Pack 2")],
        "Empty": [],
        "Alpha": [makeEmoji(":a:", category: "Alpha")],
    ]
    let recent = [makeEmoji(":p2:", category: "Pack 2"), makeEmoji(":a:", category: "Alpha")]
    let snapshot = EmojiPickerCatalog.build(
        categories: categories,
        recent: recent,
        query: "",
        historyLoaded: true,
        uncategorizedTitle: "Other",
        recentTitle: "Recently used"
    )

    XCTAssertEqual(snapshot.sections.map(\.id), [
        .recent,
        .category("Alpha"),
        .category("Pack 2"),
        .category("Pack 10"),
        .category(""),
    ])
    XCTAssertEqual(snapshot.sections.first?.displayTitle, "Recently used")
    XCTAssertEqual(snapshot.sections.last?.displayTitle, "Other")
    XCTAssertTrue(snapshot.sections.allSatisfy(\.showsHeader))
    XCTAssertTrue(snapshot.showsCategoryDock)
    XCTAssertTrue(snapshot.showsDirectoryMenu)
    XCTAssertFalse(snapshot.showsEmptyState)
}

func testRecentHistoryCapsAt24AndDeduplicatesPreservingRecency() {
    let history = [makeEmoji(":e0:")] + (0..<30).map { makeEmoji(":e\($0):") }
    let snapshot = EmojiPickerCatalog.build(
        categories: ["All": history],
        recent: history,
        query: "",
        historyLoaded: true,
        uncategorizedTitle: "Other",
        recentTitle: "Recently used"
    )
    let recentItems = snapshot.sections.first(where: { $0.id == .recent })?.items ?? []
    XCTAssertEqual(recentItems.count, 24)
    XCTAssertEqual(recentItems.first?.shortcode, ":e0:")
    XCTAssertEqual(recentItems.last?.shortcode, ":e23:")
    XCTAssertEqual(Set(recentItems.map(\.shortcode)).count, 24)
}

func testSingleUncategorizedSectionWithoutRecentSuppressesHeaderAndDock() {
    let snapshot = EmojiPickerCatalog.build(
        categories: ["   ": [makeEmoji(":only:")]],
        recent: [],
        query: "",
        historyLoaded: true,
        uncategorizedTitle: "Other",
        recentTitle: "Recently used"
    )
    XCTAssertEqual(snapshot.sections.count, 1)
    XCTAssertEqual(snapshot.sections[0].displayTitle, "Other")
    XCTAssertFalse(snapshot.sections[0].showsHeader)
    XCTAssertFalse(snapshot.showsCategoryDock)
    XCTAssertFalse(snapshot.showsDirectoryMenu)
}

func testSearchFiltersIndividualEmojisDeduplicatesAndHidesDock() {
    let cat1 = makeEmoji(":blobcat_happy:", category: "Cats", keywords: ["smile", "meow"])
    let cat2 = makeEmoji(":blobcat_sob:", category: "Cats", keywords: ["cry"])
    let dupCat1 = makeEmoji(":blobcat_happy:", category: "Favorites", keywords: ["smile"])
    let dog = makeEmoji("[doge]", category: "Weibo", keywords: ["doge", "狗头"])

    let byKeyword = EmojiPickerCatalog.build(
        categories: ["Cats": [cat1, cat2], "Favorites": [dupCat1], "Weibo": [dog]],
        recent: [dog],
        query: "  MEOW  ",
        historyLoaded: true,
        uncategorizedTitle: "Other",
        recentTitle: "Recently used"
    )
    XCTAssertTrue(byKeyword.isSearching)
    XCTAssertEqual(byKeyword.searchResults.map(\.emoji.shortcode), [":blobcat_happy:"])
    XCTAssertEqual(byKeyword.searchResults.map(\.categoryTitle), ["Cats"])
    XCTAssertFalse(byKeyword.showsCategoryDock)
    XCTAssertFalse(byKeyword.showsDirectoryMenu)
    XCTAssertFalse(byKeyword.showsEmptyState)

    let byCategory = EmojiPickerCatalog.build(
        categories: ["Cats": [cat1, cat2], "Weibo": [dog]],
        recent: [],
        query: "weibo",
        historyLoaded: true,
        uncategorizedTitle: "Other",
        recentTitle: "Recently used"
    )
    XCTAssertEqual(byCategory.searchResults.map(\.emoji.shortcode), ["[doge]"])
    XCTAssertEqual(byCategory.searchResults.map(\.categoryTitle), ["Weibo"])
}

func testEmptyStatesForLoadingEmptyServerAndUnmatchedSearchWithHistory() {
    let unmatchedSearch = EmojiPickerCatalog.build(
        categories: ["Cats": [makeEmoji(":cat:", category: "Cats")]],
        recent: [makeEmoji(":cat:", category: "Cats")],
        query: "zzzz",
        historyLoaded: true,
        uncategorizedTitle: "Other",
        recentTitle: "Recently used"
    )
    XCTAssertTrue(unmatchedSearch.showsEmptyState)
    XCTAssertEqual(unmatchedSearch.emptyStateKey, "emoji_search_empty")

    let loadingEmpty = EmojiPickerCatalog.build(
        categories: [:],
        recent: [],
        query: "",
        historyLoaded: false,
        uncategorizedTitle: "Other",
        recentTitle: "Recently used"
    )
    XCTAssertFalse(loadingEmpty.showsEmptyState)

    let loadedEmpty = EmojiPickerCatalog.build(
        categories: [:],
        recent: [],
        query: "",
        historyLoaded: true,
        uncategorizedTitle: "Other",
        recentTitle: "Recently used"
    )
    XCTAssertTrue(loadedEmpty.showsEmptyState)
    XCTAssertEqual(loadedEmpty.emptyStateKey, "emoji_empty")
}

func testTileIdentityDistinguishesSameShortcodeAcrossSectionsAndIndices() {
    let recentID = EmojiPickerCatalog.tileIdentity(sectionID: .recent, index: 0, shortcode: ":cat:")
    let catID = EmojiPickerCatalog.tileIdentity(sectionID: .category("Cats"), index: 0, shortcode: ":cat:")
    let dupIndexID = EmojiPickerCatalog.tileIdentity(sectionID: .category("Cats"), index: 1, shortcode: ":cat:")
    XCTAssertEqual(Set([recentID, catID, dupIndexID]).count, 3)
}

func testScrollSpyResolvesTopmostPassedSectionAndFallsBackToFirst() {
    let ids: [EmojiPickerSectionID] = [.recent, .category("A"), .category("B")]
    XCTAssertEqual(
        EmojiPickerScrollSpy.activeSection(orderedIDs: ids, headerMinYByID: [.recent: 40, .category("A"): 180]),
        .recent
    )
    XCTAssertEqual(
        EmojiPickerScrollSpy.activeSection(orderedIDs: ids, headerMinYByID: [.recent: -120, .category("A"): 12, .category("B"): 210]),
        .category("A")
    )
    XCTAssertEqual(
        EmojiPickerScrollSpy.activeSection(orderedIDs: ids, headerMinYByID: [.recent: -400, .category("A"): -120, .category("B"): -10]),
        .category("B")
    )
    XCTAssertNil(EmojiPickerScrollSpy.activeSection(orderedIDs: [], headerMinYByID: [:]))
}

func testReactionDismissPolicyRequiresCloseButtonOnRegularWidthAndMacOS() {
    XCTAssertFalse(StatusReactionDismissPolicy.prefersExplicitClose(isCompactWidth: true, isMacOS: false))
    XCTAssertTrue(StatusReactionDismissPolicy.prefersExplicitClose(isCompactWidth: false, isMacOS: false))
    XCTAssertTrue(StatusReactionDismissPolicy.prefersExplicitClose(isCompactWidth: true, isMacOS: true))
    XCTAssertTrue(StatusReactionDismissPolicy.prefersExplicitClose(isCompactWidth: false, isMacOS: true))
}
```

- [ ] **Step 2: Regenerate Xcode project and run test to verify it fails**

Run: `cd appleApp && xcodegen generate && xcodebuild test -project Flare.xcodeproj -scheme MacTimelineTests -only-testing:MacTimelineTests/EmojiPickerTests -destination 'platform=macOS'`
Expected: FAIL (cannot find `EmojiPickerCatalog`, `EmojiPickerScrollSpy`, `StatusReactionDismissPolicy` in scope)

- [ ] **Step 3: Implement `EmojiPickerCatalog.swift`**

Create `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/EmojiPickerCatalog.swift` implementing every type and signature in **Interfaces**:
- Import `CoreGraphics`, `Foundation`, `@preconcurrency import KotlinSharedUI`.
- In `EmojiPickerCatalog.build(...)`:
  - Trim `query` with `.whitespacesAndNewlines`; `isSearching = !trimmedQuery.isEmpty`.
  - Filter out empty category arrays; split keys into named (`!key.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty`) sorted by `localizedStandardCompare`, followed by blank/whitespace keys (merged in deterministic key order, display title = `uncategorizedTitle`).
  - Deduplicate `recent` by `shortcode` preserving first occurrence and take `prefix(recentLimit)`.
  - If `isSearching`: walk ordered category sections, match an emoji if `shortcode`, any `searchKeywords` entry, raw category key, or display title satisfies `localizedCaseInsensitiveContains(trimmedQuery)`; deduplicate matches by `shortcode` wrapping each as `EmojiPickerSearchMatch(emoji:categoryTitle:)`; return `sections: []`, `searchResults`, `showsCategoryDock: false`, `showsDirectoryMenu: false`, `showsEmptyState: searchResults.isEmpty`, `emptyStateKey: "emoji_search_empty"`.
  - If not searching: build `[EmojiPickerSection]` with optional `.recent` first followed by ordered categories; suppress header (`showsHeader = false`) only when `sections.count == 1` and that sole section has a blank raw category; `showsCategoryDock = sections.count >= 2`; `showsDirectoryMenu = categorySections.count >= 2`; `showsEmptyState = sections.isEmpty && historyLoaded`; `emptyStateKey = "emoji_empty"`.
- In `EmojiPickerScrollSpy.activeSection(...)`: iterate `orderedIDs`; pick the last ID whose `headerMinYByID[id]` is `<= threshold`, else return `orderedIDs.first`.
- In `StatusReactionDismissPolicy.prefersExplicitClose(isCompactWidth:isMacOS:)`: return `isMacOS || !isCompactWidth`.

- [ ] **Step 4: Regenerate Xcode project and run `EmojiPickerTests` to verify pass**

Run: `cd appleApp && xcodegen generate && xcodebuild test -project Flare.xcodeproj -scheme MacTimelineTests -only-testing:MacTimelineTests/EmojiPickerTests -destination 'platform=macOS'`
Expected: PASS (all 8 tests in `EmojiPickerTests` succeed)

- [ ] **Step 5: Commit Task 1**

```bash
git add appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/EmojiPickerCatalog.swift appleApp/macosTests/EmojiPickerTests.swift
git commit -m "feat(apple): add EmojiPickerCatalog, scroll-spy resolver, and reaction dismiss policy"
```

---

### Task 2: Localization Keys, Composable Picker Subviews, & Redesigned `EmojiPopup`

**Files:**
- Modify: `appleApp/Shared/FlareAppleResource/Resources/Localizable.xcstrings`
- Create: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/EmojiPickerComponents.swift`
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/EmojiPopup.swift`
- Test: `appleApp/macosTests/EmojiPickerTests.swift`

**Interfaces:**
- Consumes: `EmojiPickerCatalog`, `EmojiPickerSection`, `EmojiPickerSectionID`, `EmojiPickerSnapshot`, `EmojiPickerScrollSpy`, `EmojiPopupDismissAction` (`EmojiPickerCatalog.swift`); `NetworkImage` (`NetworkImage.swift`); `ListEmptyView` (`ListEmptyView.swift`); `FlareAppleUILocalization` (`FlareAppleUILocalization.swift`); `SwiftUIBackports` `.backport.glassEffect(...)`
- Produces:
  - `public struct EmojiPopup: View`:
    - `public init(data: EmojiData, dismissAction: EmojiPopupDismissAction = .none, onItemClicked: @escaping (UiEmoji) -> Void)`
    - Internal seam for testing unified selection/history recording: `internal static func dispatchSelection(_ item: UiEmoji, onItemClicked: (UiEmoji) -> Void, recordHistory: (UiEmoji) -> Void)`
  - `internal struct EmojiPopupContent: View`:
    - `internal init(categories: [String: [UiEmoji]], recent: [UiEmoji], historyLoaded: Bool, dismissAction: EmojiPopupDismissAction = .none, onSelect: @escaping (UiEmoji) -> Void)` (pure presenter-free view hosted by `EmojiPopup` and reusable directly in SwiftUI hosting tests without Kotlin `EmojiData` internal-constructor or Koin dependencies)
  - Localization keys in `Localizable.xcstrings`:
    - `"emoji_category_other"` (`en`: `"Other"`, `zh-Hans`: `"其他"`, `zh-Hant`: `"其他"`)
    - `"emoji_categories"` (`en`: `"Categories"`, `zh-Hans`: `"表情分组"`, `zh-Hant`: `"表情分組"`)
    - `"emoji_insert_action"` (`en`: `"Select"`, `zh-Hans`: `"选择"`, `zh-Hant`: `"選擇"`)

- [ ] **Step 1: Add failing tests in `appleApp/macosTests/EmojiPickerTests.swift` for unified selection dispatch and localization keys**

Append tests to `EmojiPickerTests`:
```swift
func testDispatchSelectionAlwaysInvokesCallbackAndRecordsHistory() {
    let emoji = makeEmoji(":solo:", category: "")
    var clicked: [String] = []
    var recorded: [String] = []
    EmojiPopup.dispatchSelection(
        emoji,
        onItemClicked: { clicked.append($0.shortcode) },
        recordHistory: { recorded.append($0.shortcode) }
    )
    XCTAssertEqual(clicked, [":solo:"])
    XCTAssertEqual(recorded, [":solo:"])
}

func testNewEmojiLocalizationKeysExistInStringCatalog() throws {
    let catalogURL = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent()
        .deletingLastPathComponent()
        .appendingPathComponent("Shared/FlareAppleResource/Resources/Localizable.xcstrings")
    let data = try Data(contentsOf: catalogURL)
    let json = try XCTUnwrap(JSONSerialization.jsonObject(with: data) as? [String: Any])
    let strings = try XCTUnwrap(json["strings"] as? [String: [String: Any]])
    for key in ["emoji_category_other", "emoji_categories", "emoji_insert_action"] {
        let localizations = try XCTUnwrap(strings[key]?["localizations"] as? [String: Any], "Missing \(key)")
        XCTAssertNotNil(localizations["en"], "Missing en for \(key)")
        XCTAssertNotNil(localizations["zh-Hans"], "Missing zh-Hans for \(key)")
        XCTAssertNotNil(localizations["zh-Hant"], "Missing zh-Hant for \(key)")
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `cd appleApp && xcodebuild test -project Flare.xcodeproj -scheme MacTimelineTests -only-testing:MacTimelineTests/EmojiPickerTests -destination 'platform=macOS'`
Expected: FAIL (`EmojiPopup` has no `dispatchSelection` and `Localizable.xcstrings` lacks the 3 keys)

- [ ] **Step 3: Add the 3 localization keys to `Localizable.xcstrings`**

Insert `"emoji_category_other"`, `"emoji_categories"`, and `"emoji_insert_action"` into `appleApp/Shared/FlareAppleResource/Resources/Localizable.xcstrings` (preserving valid JSON formatting via a small targeted edit or python JSON check):
- `"emoji_category_other"`: `en` = `"Other"`, `zh-Hans` = `"其他"`, `zh-Hant` = `"其他"`
- `"emoji_categories"`: `en` = `"Categories"`, `zh-Hans` = `"表情分组"`, `zh-Hant` = `"表情分組"`
- `"emoji_insert_action"`: `en` = `"Select"`, `zh-Hans` = `"选择"`, `zh-Hant` = `"選擇"`

- [ ] **Step 4: Create `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/EmojiPickerComponents.swift`**

Implement the four internal SwiftUI subviews with platform conditionals (`#if os(iOS)` / `#else`):
1. `EmojiSearchHeader`:
   - `HStack(spacing: 8)` with capsule search field (`Color.secondary.opacity(0.12)` background, `magnifyingglass` icon, single-line `TextField` with `emoji_search_placeholder` + `.autocorrectionDisabled()` + iOS `.textInputAutocapitalization(.never)`, animated clear button `xmark.circle.fill` when `!text.isEmpty`).
   - Trailing control driven by `dismissAction: EmojiPopupDismissAction`:
     - `.none`: omitted.
     - `.done(let action)`: `Button(action: action)` showing `Text("done", bundle: FlareAppleUILocalization.bundle)` with `.font(.subheadline.weight(.semibold))` and `.tint(.accentColor)`.
     - `.close(let action)`: compact circular `Button(action: action)` with `Image(systemName: "xmark")`, `Cancel` accessibility label, and `.keyboardShortcut(.cancelAction)`.
2. `EmojiStickySectionHeader`:
   - Full-width translucent pinned header (`HStack` with `title` in `.footnote.weight(.semibold)` `.secondary` + `lineLimit(1)`, `Spacer(minLength: 8)`, and `"\(count)"` in `.caption2.monospacedDigit()` `.tertiary`), backed by `.background(.bar)` / `.ultraThinMaterial` so scrolling emojis stay crisp behind it.
3. `EmojiTileButton` & `EmojiTileButtonStyle`:
   - `EmojiTileButtonStyle`: scales to `0.86` with `.easeOut(duration: 0.12)` and shows `Color.secondary.opacity(0.16)` rounded-rectangle (`cornerRadius: 10`) highlight while pressed.
   - `EmojiTileButton`: `Button` wrapping `NetworkImage(data: item.media, contentMode: .fit)` (`32×32` in `44×44` frame on iOS; `28×28` in `36×36` frame on macOS), `.accessibilityLabel(Text(verbatim: item.shortcode))`.
   - On iOS: attach `.contextMenu` with a `"emoji_insert_action"` select button and `preview:` card displaying enlarged `64×64` `NetworkImage(data: item.media, contentMode: .fit)`, `Text(verbatim: item.shortcode).font(.caption.monospaced())`, and category display title.
   - On macOS: attach `.help(item.shortcode)`.
4. `EmojiCategoryDock`:
   - Centered horizontal capsule container: on iOS `.backport.glassEffect(.regularInteractive, in: .capsule, fallbackBackground: .regularMaterial)` (`padding(.horizontal, 6)`, `padding(.vertical, 4)`); on macOS `.background(.regularMaterial, in: Capsule())` with subtle `.separator` stroke and shadow.
   - Inside: `HStack(spacing: 4)` containing:
     - `ScrollViewReader` + `ScrollView(.horizontal, showsIndicators: false)` rendering optional `.recent` button (`Image(systemName: "clock")`) + hairline vertical divider when `.recent` is present, followed by one `34×34` circular button per category rendering `NetworkImage(data: firstEmoji.media, contentMode: .fit).frame(width: 22, height: 22)` (with `activeSectionID` highlighted by `Color.accentColor.opacity(0.18)` circle + `.accessibilityLabel(section.displayTitle)` + macOS `.help(section.displayTitle)`). Automatically scroll active icon to `.center` on `onChange(of: activeSectionID)`.
     - When `showsDirectoryMenu` is `true`: hairline vertical divider + native `Menu` (`Image(systemName: "list.bullet")` in `34×34` hit target, accessibility label `emoji_categories`) listing every navigable section (`displayTitle`, item count, and checkmark if `section.id == activeSectionID`) calling `onSelectSection(section.id)`.

- [ ] **Step 5: Rewrite `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/EmojiPopup.swift`**

Update `EmojiPopup` and extract pure `EmojiPopupContent`:
- `EmojiPopup` owns `@State private var presenter: KotlinPresenter<EmojiHistoryPresenterState>`, exposes `public init(data: EmojiData, dismissAction: EmojiPopupDismissAction = .none, onItemClicked: @escaping (UiEmoji) -> Void)`, resolves `(recent, historyLoaded)` from `presenter.state.history`, and delegates rendering to `EmojiPopupContent(categories: data.data, recent: recent, historyLoaded: historyLoaded, dismissAction: dismissAction) { item in Self.dispatchSelection(item, onItemClicked: onItemClicked, recordHistory: { presenter.state.addHistory(emoji: $0) }) }`.
- `EmojiPopupContent` owns `@State private var filterText = ""`, `@State private var activeSectionID: EmojiPickerSectionID?`, `@State private var sectionMinY: [EmojiPickerSectionID: CGFloat] = [:]`, `@State private var scrollSpyUnlockDate: Date = .distantPast`, `@State private var selectionCount = 0`.
- Build `snapshot` using `EmojiPickerCatalog.build(...)` from `categories`, `recent`, `historyLoaded`, `filterText`, and localized `emoji_category_other` / `emoji_recently_used`.
- Render `VStack(spacing: 0)`:
  - Pinned `EmojiSearchHeader(text: $filterText, dismissAction: dismissAction)` at the top.
  - `ScrollViewReader` + `ScrollView` (with named coordinate space `"emoji-picker-scroll"`) containing:
    - If `snapshot.isSearching`: `LazyVGrid` of `snapshot.searchResults` using `EmojiPickerCatalog.tileIdentity(sectionID: .category("search"), index: index, shortcode: match.emoji.shortcode)` and `EmojiTileButton(item: match.emoji, categoryTitle: match.categoryTitle, ...)`.
    - Else: `LazyVGrid(columns: gridColumns, spacing: 4, pinnedViews: [.sectionHeaders])` iterating `snapshot.sections`:
      - For each section, render `Section` with header (when `section.showsHeader`, else `EmptyView()`) and attach an anchor `.id(section.id)` + `.onGeometryChange(for: CGFloat.self)` measuring `proxy.frame(in: .named("emoji-picker-scroll")).minY` to update `sectionMinY[section.id]` and recompute `activeSectionID` via `EmojiPickerScrollSpy.activeSection(...)` whenever `Date() >= scrollSpyUnlockDate`.
      - Render tiles with `EmojiPickerCatalog.tileIdentity(sectionID: section.id, index: index, shortcode: item.shortcode)` and `EmojiTileButton(item: item, categoryTitle: section.displayTitle, ...)`.
  - `.overlay` with `ListEmptyView(snapshot.emptyStateKey, icon: .faceSmile)` when `snapshot.showsEmptyState`.
  - `.safeAreaInset(edge: .bottom)` rendering `EmojiCategoryDock` when `snapshot.showsCategoryDock`, where selecting a section sets `activeSectionID = id`, sets `scrollSpyUnlockDate = Date().addingTimeInterval(0.35)`, and calls `withAnimation(.easeInOut(duration: 0.22)) { scrollProxy.scrollTo(id, anchor: .top) }`.
  - Route every tap (including context-menu Select) through `handleSelect(_ item: UiEmoji)` calling `onSelect(item)` and incrementing `selectionCount` (wired to `.sensoryFeedback(.selection, trigger: selectionCount)` on iOS).

- [ ] **Step 6: Regenerate Xcode project and run `MacTimelineTests` to verify pass**

Run: `cd appleApp && xcodegen generate && xcodebuild test -project Flare.xcodeproj -scheme MacTimelineTests -only-testing:MacTimelineTests/EmojiPickerTests -destination 'platform=macOS'`
Expected: PASS (all tests including `testDispatchSelectionAlwaysInvokesCallbackAndRecordsHistory` and `testNewEmojiLocalizationKeysExistInStringCatalog` succeed)

- [ ] **Step 7: Commit Task 2**

```bash
git add appleApp/Shared/FlareAppleResource/Resources/Localizable.xcstrings appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/EmojiPickerComponents.swift appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/EmojiPopup.swift appleApp/macosTests/EmojiPickerTests.swift
git commit -m "feat(apple): redesign EmojiPopup with sticky grid, search, preview, and glass category dock"
```

---

### Task 3: Entry Points, iOS Half-Sheet Presentation, & Continuous Compose Insertion

**Files:**
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/StatusAddReactionSheet.swift`
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/ComposeActionBarContent.swift:224-273`
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/ComposeContentViewModel.swift:51-53`
- Modify: `appleApp/ios/UI/Screen/ComposeScreen.swift:537-553`
- Modify: `appleApp/macos/UI/Screen/MacComposeScreen.swift:373-376`
- Modify: `appleApp/macos/UI/Navigation/Route.swift:331-333`
- Modify: `appleApp/macosTests/EmojiPickerTests.swift`
- Create: `appleApp/iosControllerTests/EmojiPickerPresentationTests.swift`

**Interfaces:**
- Consumes: `EmojiPopup(data:dismissAction:onItemClicked:)`, `EmojiPopupDismissAction`, `StatusReactionDismissPolicy` (Task 1 & Task 2)
- Produces:
  - `ComposeContentViewModel.addEmoji(emoji: UiEmoji)` keeps `showEmoji` unchanged (`true`) for continuous multi-emoji insertion.
  - `ComposeEmojiButton`: iPhone half-sheet (`.presentationDetents([.medium, .large])`, `.presentationDragIndicator(.visible)`), iPad popover (`idealWidth: 360, idealHeight: 440`), macOS popover (`width: 380, height: 380`), all using `.done { isPresented.wrappedValue = false }`.
  - `StatusAddReactionSheet`: iPhone compact half-sheet (`.toolbar(.hidden, for: .navigationBar)`, `.presentationDetents([.medium, .large])`, `.presentationDragIndicator(.visible)`, `dismissAction: .none`), iPad regular-width & macOS modal sheet (`dismissAction: .close { dismiss() }` plus top-trailing close button during loading/error states).

- [ ] **Step 1: Write failing tests for continuous Compose insertion and iOS presentation rendering**

In `appleApp/macosTests/EmojiPickerTests.swift`, add:
```swift
func testComposeViewModelAddEmojiKeepsPickerOpenForContinuousInsertion() {
    let viewModel = ComposeContentViewModel(showEmoji: true)
    viewModel.addEmoji(emoji: makeEmoji(":blobcat_happy:", category: "Cats"))
    XCTAssertTrue(viewModel.showEmoji)
}
```

Create `appleApp/iosControllerTests/EmojiPickerPresentationTests.swift` (`@MainActor final class EmojiPickerPresentationTests: XCTestCase`) testing:
1. `ComposeContentViewModel(showEmoji: true)` keeps `showEmoji == true` after `addEmoji(emoji:)` on iOS.
2. `StatusReactionDismissPolicy.prefersExplicitClose(isCompactWidth:isMacOS:)` returns `false` on compact iOS and `true` on regular iPad width.
3. Hosting `EmojiPopupContent` inside a `UIHostingController` (at compact iPhone width `390×420` and regular iPad width `540×500`, with multi-category data + recent history and `.done` / `.close` / `.none` dismiss modes) lays out cleanly without crashing and honors `EmojiPickerCatalog` snapshot invariants.

- [ ] **Step 2: Run tests to verify failure**

Run: `cd appleApp && xcodegen generate && xcodebuild test -project Flare.xcodeproj -scheme MacTimelineTests -only-testing:MacTimelineTests/EmojiPickerTests -destination 'platform=macOS'`
Expected: FAIL (`testComposeViewModelAddEmojiKeepsPickerOpenForContinuousInsertion` fails because `addEmoji` still sets `showEmoji = false`)

- [ ] **Step 3: Update `StatusAddReactionSheet.swift` and `appleApp/macos/UI/Navigation/Route.swift`**

- In `StatusAddReactionSheet.swift`:
  - Read `@Environment(\.horizontalSizeClass) private var horizontalSizeClass` (under `#if os(iOS)`).
  - Compute `private var prefersExplicitClose: Bool` via `StatusReactionDismissPolicy.prefersExplicitClose(isCompactWidth: horizontalSizeClass == .compact, isMacOS: ...)` (`isMacOS: true` on macOS, `false` on iOS).
  - Pass `dismissAction: prefersExplicitClose ? .close { dismiss() } : .none` into `EmojiPopup(data: emojiData, dismissAction: ...)`.
  - In `loadingContent` (and `.overlay(alignment: .topTrailing)` when state is not `.success` and `prefersExplicitClose` is `true`): render centered `ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)` and show the compact close button (`xmark`, `"Cancel"`, `.keyboardShortcut(.cancelAction)`) so regular-width iPad and macOS users can always dismiss during loading/error states.
  - On iOS (`#if os(iOS)`): apply `.toolbar(.hidden, for: .navigationBar)`, `.presentationDetents([.medium, .large])`, `.presentationDragIndicator(.visible)`. Remove the old `.toolbar` cancellation item.
- In `appleApp/macos/UI/Navigation/Route.swift:331-333`:
  - Update `.frame(width: 400, height: 300)` to `.frame(width: 400, height: 380)`.

- [ ] **Step 4: Update `ComposeActionBarContent.swift`, `ComposeContentViewModel.swift`, `ComposeScreen.swift`, and `MacComposeScreen.swift`**

- In `ComposeActionBarContent.swift:250-270` (`ComposeEmojiButton`):
  - Replace the `NavigationStack` + `.toolbar` wrapper inside `.popover(isPresented: isPresented, arrowEdge: .bottom)` with `EmojiPopup(data: emojis, dismissAction: .done { isPresented.wrappedValue = false }, onItemClicked: onSelect)`.
  - On `#if os(iOS)`: apply `.frame(idealWidth: 360, idealHeight: 440)`, `.presentationDetents([.medium, .large])`, `.presentationDragIndicator(.visible)`.
  - On `#if os(macOS)`: apply `.frame(width: 380, height: 380)`.
- In `ComposeContentViewModel.swift:51-53`:
  - Keep `public func addEmoji(emoji: UiEmoji)` as a no-op (do not set `showEmoji = false`) so Compose keeps the emoji picker open for continuous insertion.
- In `appleApp/ios/UI/Screen/ComposeScreen.swift:537-553`:
  - In `insert(_ s: String)`, if `uiTextView == nil`, fall back to `viewModel.text += s` before returning so emoji insertion still succeeds if the introspected `UITextView` reference is ever momentarily absent.
- In `appleApp/macos/UI/Screen/MacComposeScreen.swift:373-376`:
  - Remove `showEmojiPopover = false` from `onSelectEmoji` so macOS Compose also stays open for continuous insertion.

- [ ] **Step 5: Run full macOS & iOS build and test verification**

Run:
1. `cd appleApp && xcodegen generate && xcodebuild test -project Flare.xcodeproj -scheme MacTimelineTests -only-testing:MacTimelineTests/EmojiPickerTests -destination 'platform=macOS'`
2. `cd appleApp && xcodebuild build -project Flare.xcodeproj -scheme macOS -destination 'platform=macOS'`
3. `cd appleApp && xcodebuild test -project Flare.xcodeproj -scheme TimelineControllerTests -only-testing:TimelineControllerTests/EmojiPickerPresentationTests -destination 'platform=iOS Simulator,name=iPhone 17 Pro'`

Expected: ALL PASS with zero compiler errors, zero Swift 6 actor-isolation errors, and all tests green.

- [ ] **Step 6: Commit Task 3**

```bash
git add appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/StatusAddReactionSheet.swift appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/ComposeActionBarContent.swift appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/ComposeContentViewModel.swift appleApp/ios/UI/Screen/ComposeScreen.swift appleApp/macos/UI/Screen/MacComposeScreen.swift appleApp/macos/UI/Navigation/Route.swift appleApp/macosTests/EmojiPickerTests.swift appleApp/iosControllerTests/EmojiPickerPresentationTests.swift
git commit -m "feat(apple): adopt half-sheet emoji picker presentation and continuous compose insertion"
```
