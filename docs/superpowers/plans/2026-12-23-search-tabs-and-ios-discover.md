# Search Tabs, Live Suggestions, and iOS Discover/Search Redesign Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Refactor Flare's search architecture across `:shared`, all 8 built-in platforms, `:feature:plugin`, and all 5 clients (iOS, macOS, Android, Desktop, Web) to support data-source-declared switchable `SearchTab`s (`Timeline`, `Gallery`, `Users`, `Hashtags`, plus optional single-axis filter), per-account recently searched profiles, 300ms debounced live user/hashtag suggestions, and a native UIKit-backed iOS Discover & Search redesign.

**Architecture:** Introduce `SearchTab` / `SearchSuggestions` contracts on `MicroblogDataSource` and `SearchCapability` with automatic fallback from `searchOperations`; add non-destructive `CacheDatabase` v59→v60 `DbSearchProfileHistory` persistence; extend `PluginManifestV1` / `PluginAbiV1` (`apiVersion >= 2`) with `searchTabs`, `searchPage`, and `suggest` plus automatic bridging to `searchStatus`/`searchUser`; refactor `SearchPresenter` into a single-presenter lazy per-`(tabId, filterId)` model exposing top-level `PagingState` properties compatible with `@WebPresenter`; add `@WebPresenter("searchSuggestions")` `SearchSuggestionsPresenter`; decouple iOS Discover & Search onto UIKit (`UITimelineCollectionView` + `UIGalleryTimelinePagingView`) with a custom suggestions overlay, and cut over macOS, Android, Desktop, and Web to the same presenters.

**Tech Stack:** Kotlin Multiplatform (`:shared`, `:social:*`, `:feature:plugin`, `:apple-shared`, `:web-shared`), Room3 (incl. `wasmJsMain`), Compose Multiplatform (`:compose-ui`, `:app`, `:desktopApp`), SwiftUI + UIKit + XcodeGen (`appleApp`), Svelte 5 + TypeScript + Paraglide (`web`), Node test runner (`feature/plugin/sdk`).

**Spec:** `docs/superpowers/specs/2026-12-23-search-tabs-and-ios-discover-design.md`

## Global Constraints

- Platforms in scope: `:shared`, all 8 `:social:*` modules, `:feature:plugin` + SDK, iOS (`appleApp/ios`), macOS (`appleApp/macos` + `FlareAppleUI`), Android (`:app` + `:compose-ui`), Desktop (`:desktopApp`), and Web (`web/`).
- Keep Discover as a curated multi-section browse screen (Scheme A: Recommended Users + Trending Hashtags + Recommended Posts); keep the existing iOS top-right account switcher (`AvatarView + handle + chevronDown` Menu) untouched.
- Keep `AppDatabase.DbSearchHistory` schema and `AppDatabaseExport` format unchanged (global keyword history); isolate recently searched profiles per `accountType` in `CacheDatabase` v60 (`MIGRATION_59_60`, max 20 per account, recorded only when tapping a user from search suggestions or search results' `Users` tab).
- Keep `MicroblogDataSource.searchStatus` and `searchUser` intact for `StatusInsightTools` (AI Agent) and `EditListMemberPresenter`.
- `SearchTabKind.Gallery` is post-level waterfall cards (cover image + author row) across all 5 clients; do NOT include `showAllImagesInGallery` in `SearchTab`, `SearchState`, or `SearchTabManifestV1`.
- Each `SearchTab` supports at most one filter axis (`SearchTabFilter?`). Do NOT append unused match-mode entries to append-only `UiStrings`.
- `UiStrings` additions MUST be appended strictly at the end of the enum.
- `@WebPresenter` constraints: expose `PagingState<T>` only as top-level properties on `SearchState`; keep `@WebIgnore` on any action taking `UiProfile` and provide `MicroBlogKey`-based actions for Web without modifying `web-presenter-processor`.
- Plugin ABI: keep `supportedApiVersions = setOf(1, 2)`; gate `platform.searchTabs`, `searchPage`, and `suggest` to `apiVersion >= 2`; require `platform.searchTabs` non-empty ↔ `searchPage` paired; bridge first `Timeline`/`Gallery` and `Users` tabs to `searchStatus`/`searchUser` when legacy `posts`/`profiles` are omitted.
- Remote suggestions rate-limit contract: `searchSuggestions(query)` returning `null` triggers default fallback (only when `supportsRemoteSearchSuggestions == true`); returning empty `SearchSuggestions()` explicitly suppresses fallback; debounce is 300ms, max 5 users + 5 hashtags per query; X never falls back to GraphQL on typeahead failure; VVO and Nostr set `supportsRemoteSearchSuggestions = false`.
- Whenever Swift files are added or removed under `appleApp/`, run `xcodegen generate` in `appleApp/`.

## Review Focus

- **X typeahead failure/empty must never trigger GraphQL fallback:** When `1.1/search/typeahead.json` fails (403/215/429/network) or returns empty, `XQTDataSource.searchSuggestions` must return empty `SearchSuggestions()` (never `null`) and `SearchSuggestionsPresenter` must make zero calls to `searchTabs(query)`. (Pinned in Task 3 & Task 5)
- **Stale in-flight debounced suggestions cancelled on fast typing or account switch:** Changing `draftQuery` or `accountType` while a prior remote suggestion call is suspended must discard the stale result and never show wrong-account users. (Pinned in Task 5)
- **Non-destructive `CacheDatabase` v59→v60 upgrade & account/guest cleanup:** Upgrading a populated v59 database preserves existing rows while adding `DbSearchProfileHistory`; deleting an account or clearing a guest plugin wipes only that `accountType`'s profile search history and restores `ProxyRef.forAccountType` on read. (Pinned in Task 2)
- **Plugin ABI v1/v2 gating & legacy bridging:** v1 manifests declaring `searchTabs`/`searchPage`/`suggest` fail validation; v1 plugins with legacy `posts`/`profiles` still work via default tabs; v2 plugins declaring only `searchTabs` + `searchPage` bridge `searchStatus`/`searchUser` and `SearchOperation.Posts`/`Profiles`. (Pinned in Task 4)
- **iOS Discover ↔ Suggestions ↔ Results state transitions without `.searchable` text races:** Tapping a Discover hashtag enters `.results(query)` with active tabs; re-focusing search enters `.suggestions` preserving the committed query until cleared/cancelled; cancelling/clearing returns to `.discover` with zero `DispatchQueue.main.async` fight. (Pinned in Task 7)

---

## File Structure Overview

- **Shared core contracts & persistence (`shared/`):**
  - `data/datasource/microblog/SearchTab.kt` (new) — `SearchTabKind`, `SearchTabFilterOption`, `SearchTabFilter`, `SearchTab`, `SearchSuggestions`
  - `data/datasource/microblog/MicroblogDataSource.kt`, `DataSourceCapabilitySet.kt`, `UnavailableMicroblogDataSource.kt` — `searchTabs`, `supportsRemoteSearchSuggestions`, `searchSuggestions`
  - `ui/model/UiStrings.kt` — append `Users`, `Hashtags`, `Top`, `Latest`, `Creators`, `Realtime`
  - `data/database/cache/model/DbSearchProfileHistory.kt` (new), `dao/SearchProfileHistoryDao.kt` (new), `CacaheDatabase.kt` (v60 + `MIGRATION_59_60`), `ProvideDatabase.kt`, `data/repository/SearchProfileHistoryRepository.kt` (new), `AccountRepository.kt`
  - `ui/presenter/home/SearchPresenter.kt`, `SearchSuggestionsPresenter.kt` (new), `DiscoverPresenter.kt`
- **Built-in platforms (`social/*`):** `xqt`, `bluesky`, `pixiv`, `mastodon`, `misskey`, `vvo`, `fanbox`, `nostr`
- **Plugin system (`feature/plugin/`):** `PluginManifestV1.kt`, `PluginAbiV1.kt`, `WireSearchV1.kt` (new), `WireValidationV1.kt`, `PluginManifestValidatorV1.kt`, `PluginPackageValidator.kt`, `PluginDataSourceV1.kt`, SDK schema/types/docs
- **iOS (`appleApp/ios/`):** `Component/Search/*` (new modular views), `Component/CollectionViewTimeline.swift` & `TimelineCells.swift` (`onUserSelected` + user row bio/followers), `Screen/DiscoverScreen.swift`, `Screen/SearchScreen.swift` (new), `Route/Route.swift`
- **macOS (`appleApp/Shared/FlareAppleCore/` & `appleApp/macos/`):** `DiscoverContentScreen.swift`, `SearchScreen.swift`, `SearchHistorySuggestions.swift`, `PresentationMappings.swift`, `Localizable.xcstrings`
- **Android (`app/` & `compose-ui/`):** `compose-ui/.../TabIcon.kt`, `compose-ui/.../strings.xml`, `app/.../SearchBar.kt`, `DiscoverScreen.kt`, `SearchScreen.kt`
- **Desktop (`desktopApp/`):** `DiscoverScreen.kt`, `SearchScreen.kt`
- **Web (`web/`):** generated presenters, `uiStrings.ts`, `messages/*.json`, `SearchGalleryGrid.svelte` (new), `SearchSuggestionsPanel.svelte` (new), `routes/discover/+page.svelte`, `routes/search/+page.svelte`

---

### Task 1: Shared `SearchTab` / `SearchSuggestions` Contracts & `UiStrings` Localization

**Files:**
- Create: `shared/src/commonMain/kotlin/dev/dimension/flare/data/datasource/microblog/SearchTab.kt`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/data/datasource/microblog/MicroblogDataSource.kt`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/data/datasource/microblog/DataSourceCapabilitySet.kt`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/data/datasource/microblog/UnavailableMicroblogDataSource.kt`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/ui/model/UiStrings.kt`
- Modify: `compose-ui/src/commonMain/kotlin/dev/dimension/flare/ui/component/TabIcon.kt`
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/settings/EditTabDialog.kt`
- Modify: `desktopApp/src/main/kotlin/dev/dimension/flare/ui/screen/home/EditTabDialog.kt`
- Modify: `compose-ui/src/commonMain/composeResources/values/strings.xml` (and `values-zh-rCN/strings.xml`)
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleCore/PresentationMappings.swift`
- Modify: `appleApp/Shared/FlareAppleResource/Resources/Localizable.xcstrings`
- Modify: `web/src/lib/i18n/uiStrings.ts`
- Modify: `web/messages/en.json` and `web/messages/zh-CN.json` (plus other locale files if required by `i18n-catalog-consistency.test.mjs`)
- Test: `shared/src/commonTest/kotlin/dev/dimension/flare/data/datasource/microblog/SearchTabContractTest.kt`

**Interfaces:**
- Consumes: `RemoteLoader<T>`, `UiText`, `UiStrings`, `UiTimelineV2`, `UiProfile`, `UiHashtag`, `SearchOperation`
- Produces:
  - `public enum class SearchTabKind { Timeline, Gallery, Users, Hashtags }`
  - `public data class SearchTabFilterOption(public val id: String, public val title: UiText)`
  - `public data class SearchTabFilter(public val options: ImmutableList<SearchTabFilterOption>, public val defaultOptionId: String)`
  - `public data class SearchTab(public val id: String, public val title: UiText, public val kind: SearchTabKind, public val filter: SearchTabFilter? = null, public val timelineLoader: ((String?) -> RemoteLoader<UiTimelineV2>)? = null, public val userLoader: ((String?) -> RemoteLoader<UiProfile>)? = null, public val hashtagLoader: ((String?) -> RemoteLoader<UiHashtag>)? = null)` with companion builders `timeline(...)`, `gallery(...)`, `users(...)`, `hashtags(...)`
  - `public data class SearchSuggestions(public val users: ImmutableList<UiProfile> = persistentListOf(), public val hashtags: ImmutableList<UiHashtag> = persistentListOf())`
  - `MicroblogDataSource.searchTabs(query: String): ImmutableList<SearchTab>`
  - `MicroblogDataSource.supportsRemoteSearchSuggestions: Boolean` (default `true`)
  - `MicroblogDataSource.searchSuggestions(query: String): SearchSuggestions?` (default `null`)
  - `SearchCapability`: `searchTabs(query: String)`, `supportsRemoteSuggestions: Boolean`, `searchSuggestions(query: String)`, updated `canSearch`
  - Appended `UiStrings` entries (at end, preserving existing order): `Users`, `Hashtags`, `Top`, `Latest`, `Creators`, `Realtime` (reusing existing `Posts`, `Media`, `Popular`, `Oldest`)

- [ ] **Step 1: Write failing contract tests in `SearchTabContractTest.kt`**

```kotlin
class SearchTabContractTest {
    @Test fun defaultSearchTabsFollowSearchOperations() {
        val postsAndUsers = FakeSearchDataSource(setOf(SearchOperation.Posts, SearchOperation.Profiles))
        assertEquals(listOf("posts" to SearchTabKind.Timeline, "users" to SearchTabKind.Users),
            postsAndUsers.searchTabs("kotlin").map { it.id to it.kind })

        val profilesOnly = FakeSearchDataSource(setOf(SearchOperation.Profiles))
        assertEquals(listOf("users" to SearchTabKind.Users),
            profilesOnly.searchTabs("kotlin").map { it.id to it.kind })

        val discoverOnly = FakeSearchDataSource(setOf(SearchOperation.DiscoverHashtags))
        assertTrue(discoverOnly.searchTabs("kotlin").isEmpty())
    }

    @Test fun capabilityCanSearchReflectsCustomDeclaredTabs() {
        val customHashtagsOnly = FakeSearchDataSource(
            ops = setOf(SearchOperation.DiscoverHashtags),
            customTabs = persistentListOf(SearchTab.hashtags(id = "tags", title = UiStrings.Hashtags.asText()) { notSupported() }),
        )
        assertTrue(customHashtagsOnly.capabilities.search!!.canSearch)
        assertFalse(UnavailableMicroblogDataSource.searchTabs("q").isNotEmpty())
        assertFalse(UnavailableMicroblogDataSource.supportsRemoteSearchSuggestions)
    }

    @Test fun factoryBuildersBindMatchingLoaderOnly() {
        val tab = SearchTab.gallery(id = "media", title = UiStrings.Media.asText()) { notSupported() }
        assertEquals(SearchTabKind.Gallery, tab.kind)
        assertNotNull(tab.timelineLoader)
        assertNull(tab.userLoader)
        assertNull(tab.hashtagLoader)
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :shared:jvmTest --tests "dev.dimension.flare.data.datasource.microblog.SearchTabContractTest"`
Expected: FAIL (unresolved `SearchTab`, `SearchTabKind`, `searchTabs`).

- [ ] **Step 3: Implement `SearchTab.kt`, update `MicroblogDataSource`, `DataSourceCapabilitySet`, `UnavailableMicroblogDataSource`, and append `UiStrings` + platform string mappings**

- Create `SearchTab.kt` with `@Immutable` models and companion factory helpers (`timeline`, `gallery`, `users`, `hashtags`). Ensure `SearchTab` does NOT contain `showAllImagesInGallery`.
- In `MicroblogDataSource.kt`, add default `searchTabs(query: String)` deriving from `searchOperations` (`Posts` → `"posts"`/`UiStrings.Posts`, `Profiles` → `"users"`/`UiStrings.Users`), `supportsRemoteSearchSuggestions: Boolean get() = true`, and `suspend fun searchSuggestions(query: String): SearchSuggestions? = null`.
- In `DataSourceCapabilitySet.kt`, expose `searchTabs(query)`, `supportsRemoteSuggestions`, `searchSuggestions(query)` on `SearchCapability`, and make `canSearch` return `supports(SearchOperation.Posts) || supports(SearchOperation.Profiles) || delegate.searchTabs("").isNotEmpty()`; also construct `SearchCapability` in `legacyCapabilitySet()` when `searchOperations.isNotEmpty() || searchTabs("").isNotEmpty()`.
- In `UnavailableMicroblogDataSource.kt`, override `supportsRemoteSearchSuggestions = false` and `searchTabs(query) = persistentListOf()`.
- Append `Users`, `Hashtags`, `Top`, `Latest`, `Creators`, `Realtime` at the very end of `UiStrings.kt`, and add exhaustive switch arms + localization entries in `compose-ui/TabIcon.kt` + `strings.xml`, `app/.../EditTabDialog.kt`, `desktopApp/.../EditTabDialog.kt`, `appleApp/.../PresentationMappings.swift` + `Localizable.xcstrings`, and `web/src/lib/i18n/uiStrings.ts` + `web/messages/*.json`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :shared:jvmTest --tests "dev.dimension.flare.data.datasource.microblog.SearchTabContractTest" :compose-ui:compileCommonMainKotlinMetadata && node --test web/scripts/i18n-catalog-consistency.test.mjs`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add shared/ compose-ui/ appleApp/Shared/ web/
git commit -m "feat(shared): add SearchTab and SearchSuggestions contracts and UiStrings"
```

---

### Task 2: Per-Account `DbSearchProfileHistory` (`CacheDatabase` v59→v60) & Repository

**Files:**
- Create: `shared/src/commonMain/kotlin/dev/dimension/flare/data/database/cache/model/DbSearchProfileHistory.kt`
- Create: `shared/src/commonMain/kotlin/dev/dimension/flare/data/database/cache/dao/SearchProfileHistoryDao.kt`
- Create: `shared/src/commonMain/kotlin/dev/dimension/flare/data/repository/SearchProfileHistoryRepository.kt`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/data/database/cache/CacaheDatabase.kt` (version 59 → 60, register entity + DAO + `MIGRATION_59_60`, clean up in `purgeGuestPluginTimelineAndStatusesInTx`)
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/data/database/ProvideDatabase.kt` (register `CacheDatabase.MIGRATION_59_60`)
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/data/repository/AccountRepository.kt` (clear profile search history on account removal alongside `userDao().deleteHistoryByAccountType`)
- Test: `shared/src/jvmTest/kotlin/dev/dimension/flare/data/database/cache/CacheDatabaseMigration59To60Test.kt`
- Test: `shared/src/jvmTest/kotlin/dev/dimension/flare/data/repository/SearchProfileHistoryRepositoryTest.kt`

**Interfaces:**
- Consumes: `CacheDatabase`, `DbAccountType`, `AccountType`, `MicroBlogKey`, `UiProfile`, `ProxyRef.forAccountType`, `UiProfile.withProxy`
- Produces:
  - `internal data class DbSearchProfileHistory(val accountType: DbAccountType, val userKey: MicroBlogKey, val profile: UiProfile, val searchedAt: Long, @PrimaryKey val _id: String = "$accountType-$userKey")`
  - `internal interface SearchProfileHistoryDao` (`observeByAccountType(accountType, limit)`, `upsert(entry)`, `trimToLimit(accountType, limit)`, `delete(accountType, userKey)`, `deleteByAccountType(accountType)`)
  - `internal class SearchProfileHistoryRepository`:
    - `fun observeRecentProfiles(accountType: AccountType, limit: Int = 20): Flow<ImmutableList<UiProfile>>`
    - `fun recordSearchedProfile(accountType: AccountType, profile: UiProfile)`
    - `fun deleteSearchedProfile(accountType: AccountType, userKey: MicroBlogKey)`
    - `fun clearSearchedProfiles(accountType: AccountType)`
  - `CacheDatabase.MIGRATION_59_60`

- [ ] **Step 1: Write failing migration and repository tests**

In `CacheDatabaseMigration59To60Test.kt`:
- Create a SQLite database at version 59 with existing `DbUser` / `DbStatus` rows (matching v59 schema), open with `buildCacheDatabase` (version 60 + `MIGRATION_59_60`), assert existing rows are preserved, and verify `searchProfileHistoryDao().upsert(...)` + `observeByAccountType(...)` succeed.

In `SearchProfileHistoryRepositoryTest.kt`:
- `isolatesProfilesPerAccountTypeAndHydratesProxy`: record profile for Account A and Account B; assert Account A only sees its own profile with `ProxyRef.forAccountType(accountA)`.
- `evictsOldestBeyondTwentyAndBumpsOnReinsert`: insert 25 distinct profiles, assert count == 20 with newest first; re-record the 20th profile, assert it moves to index 0 without duplicate.
- `deleteSingleAndClearByAccountTypeLeavesOtherAccountIntact`: delete one user, then clear Account A, assert Account B untouched.
- `guestPluginCleanupClearsOnlyMatchingGuestType`: call `cacheDatabase.clearGuestPluginData(platformId)`, assert guest plugin profile history is deleted while other accounts remain.

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :shared:jvmTest --tests "dev.dimension.flare.data.database.cache.CacheDatabaseMigration59To60Test" --tests "dev.dimension.flare.data.repository.SearchProfileHistoryRepositoryTest"`
Expected: FAIL (missing `DbSearchProfileHistory` / `MIGRATION_59_60` / `SearchProfileHistoryRepository`).

- [ ] **Step 3: Implement `DbSearchProfileHistory`, `SearchProfileHistoryDao`, `MIGRATION_59_60`, `SearchProfileHistoryRepository`, and account/guest cleanup**

- Reuse existing `UserConverter` / `StatusConverter` (verify which converter in `CacaheDatabase.kt` serializes `UiProfile` — `DbUser` already stores `content: UiProfile` via existing `@ColumnTypeConverters`, so reuse the exact same converter!).
- In `CacaheDatabase.kt`, bump `CACHE_DATABASE_VERSION = 60`, add `DbSearchProfileHistory::class` to `@Database.entities`, add `abstract fun searchProfileHistoryDao(): SearchProfileHistoryDao`, add `MIGRATION_59_60` creating `DbSearchProfileHistory` and its two indices (`(accountType, userKey)` unique and `(accountType, searchedAt)`), and call `searchProfileHistoryDao().deleteByAccountType(guestType)` in `purgeGuestPluginTimelineAndStatusesInTx`.
- Register `CacheDatabase.MIGRATION_59_60` in `ProvideDatabase.kt` (`buildCacheDatabase`) and clear `searchProfileHistoryDao().deleteByAccountType(...)` in `AccountRepository.kt` where `userDao().deleteHistoryByAccountType(...)` is called.
- In `SearchProfileHistoryRepository`, enforce `MAX_RECENT_PROFILES = 20` inside a write transaction (`upsert` + `trimToLimit`), and hydrate every emitted `UiProfile` with `.withProxy(ProxyRef.forAccountType(accountType))`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :shared:jvmTest --tests "dev.dimension.flare.data.database.cache.*" --tests "dev.dimension.flare.data.repository.SearchProfileHistoryRepositoryTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add shared/
git commit -m "feat(shared): add per-account DbSearchProfileHistory with CacheDatabase migration 59->60"
```

---

### Task 3: Built-in Data Sources Search Tabs & Live Suggestions (All 8 Platforms)

**Files:**
- Modify: `social/xqt/src/commonMain/kotlin/dev/dimension/flare/data/datasource/xqt/SearchStatusPagingSource.kt`
- Modify: `social/xqt/src/commonMain/kotlin/dev/dimension/flare/data/datasource/xqt/XQTDataSource.kt`
- Modify: `social/xqt/src/commonMain/kotlin/dev/dimension/flare/data/network/xqt/api/V11GetApi.kt`
- Create: `social/xqt/src/commonMain/kotlin/dev/dimension/flare/data/network/xqt/model/SearchTypeaheadResponse.kt`
- Modify: `social/bluesky/src/commonMain/kotlin/dev/dimension/flare/data/datasource/bluesky/SearchStatusRemoteMediator.kt`
- Modify: `social/bluesky/src/commonMain/kotlin/dev/dimension/flare/data/datasource/bluesky/BlueskyDataSource.kt`
- Modify: `social/pixiv/src/commonMain/kotlin/dev/dimension/flare/data/network/pixiv/api/PixivAppResources.kt`
- Modify: `social/pixiv/src/commonMain/kotlin/dev/dimension/flare/data/network/pixiv/PixivService.kt`
- Modify: `social/pixiv/src/commonMain/kotlin/dev/dimension/flare/data/network/pixiv/model/PixivModels.kt` (or autocomplete response model file)
- Modify: `social/pixiv/src/commonMain/kotlin/dev/dimension/flare/data/datasource/pixiv/PixivTimelineLoaders.kt`
- Modify: `social/pixiv/src/commonMain/kotlin/dev/dimension/flare/data/datasource/pixiv/PixivDataSource.kt`
- Create: `social/mastodon/src/commonMain/kotlin/dev/dimension/flare/data/datasource/mastodon/SearchHashtagPagingSource.kt`
- Modify: `social/mastodon/src/commonMain/kotlin/dev/dimension/flare/data/datasource/mastodon/MastodonDataSource.kt`
- Modify: `social/mastodon/src/commonMain/kotlin/dev/dimension/flare/data/datasource/guest/mastodon/GuestMastodonDataSource.kt`
- Modify: `social/vvo/src/commonMain/kotlin/dev/dimension/flare/data/datasource/vvo/SearchStatusRemoteMediator.kt`
- Modify: `social/vvo/src/commonMain/kotlin/dev/dimension/flare/data/datasource/vvo/VVODataSource.kt`
- Modify: `social/misskey/src/commonMain/kotlin/dev/dimension/flare/data/datasource/misskey/MisskeyDataSource.kt`
- Modify: `social/fanbox/src/commonMain/kotlin/dev/dimension/flare/data/datasource/fanbox/FanboxDataSource.kt`
- Modify: `social/nostr/src/commonMain/kotlin/dev/dimension/flare/data/datasource/nostr/NostrDataSource.kt`
- Tests:
  - Create: `social/xqt/src/commonTest/kotlin/dev/dimension/flare/data/datasource/xqt/XQTSearchTabsTest.kt`
  - Create: `social/bluesky/src/commonTest/kotlin/dev/dimension/flare/data/datasource/bluesky/BlueskySearchTabsTest.kt`
  - Create: `social/pixiv/src/commonTest/kotlin/dev/dimension/flare/data/datasource/pixiv/PixivSearchTabsTest.kt`
  - Create: `social/mastodon/src/commonTest/kotlin/dev/dimension/flare/data/datasource/mastodon/MastodonSearchTabsTest.kt`
  - Create: `social/vvo/src/commonTest/kotlin/dev/dimension/flare/data/datasource/vvo/VVOSearchTabsTest.kt`
  - Create: `social/fanbox/src/commonTest/kotlin/dev/dimension/flare/data/datasource/fanbox/FanboxSearchTabsTest.kt`
  - Create: `social/nostr/src/commonTest/kotlin/dev/dimension/flare/data/datasource/nostr/NostrSearchTabsTest.kt`

**Interfaces:**
- Consumes: `SearchTab`, `SearchTabKind`, `SearchTabFilter`, `SearchTabFilterOption`, `SearchSuggestions`, `UiStrings` (Task 1)
- Produces: Platform-specific `searchTabs(query)`, `supportsRemoteSearchSuggestions`, and `searchSuggestions(query)` across all 8 built-in platforms.

- [ ] **Step 1: Write failing unit tests for platform search tabs & suggestions**

Pin the following exact behaviors across the platform test files:
- **X (`XQTSearchTabsTest`)**:
  - `searchTabs("swift")` returns `[top(Timeline), latest(Timeline), users(Users), media(Gallery)]` with distinct `pagingKey`s (`Top`, `Latest`, `Media`).
  - `searchSuggestions("mika")` parses `SearchTypeaheadResponse` into up to 5 `users` + up to 5 `topics` (`UiHashtag`).
  - **Review Focus test:** `typeaheadFailureOrEmptyReturnsEmptyNonNullSuggestions` — when `getSearchTypeahead` throws (including 403/215 `LoginExpiredException` or IOException) or returns empty, `searchSuggestions("mika")` returns non-null empty `SearchSuggestions()` (NEVER `null`) so GraphQL fallback is never invoked; `CancellationException` is still rethrown.
- **Bluesky (`BlueskySearchTabsTest`)**:
  - `searchTabs("atproto")` returns `[top(Timeline), latest(Timeline), users(Users)]`; `top` and `latest` pass distinct `sort` values (`top` vs `latest`) and distinct `pagingKey`s.
- **Pixiv (`PixivSearchTabsTest`)**:
  - `searchTabs("original")` returns `[illusts(Gallery, filter=[date_desc, popular, date_asc], default="date_desc"), users(Users)]`.
  - When `PixivCredential.userIsPremium == true`, `popular` calls `searchIllusts(sort = PopularDesc)`; when `false`, calls `popularPreviewIllusts(...)`. Distinct `pagingKey` per sort option.
  - `searchSuggestions("orig")` merges up to 5 autocomplete tags + up to 5 users; if autocomplete throws, users still return (and vice versa).
- **Mastodon (`MastodonSearchTabsTest`)**:
  - Both `MastodonDataSource` and `GuestMastodonDataSource` return `[posts(Timeline), users(Users), hashtags(Hashtags)]`.
  - `searchSuggestions("fedi")` invokes `searchV2(query="fedi", type=null, limit=5)` once and returns both `users` and `hashtags`; on error returns empty `SearchSuggestions()`.
- **VVO (`VVOSearchTabsTest`)**:
  - Returns `[all(Timeline, type=1), realtime(Timeline, type=61), users(Users, type=3)]` with distinct `pagingKey`s, and `supportsRemoteSearchSuggestions == false`.
- **Fanbox & Nostr**:
  - Fanbox returns `[posts(Timeline), creators(Users, title=UiStrings.Creators)]`.
  - Nostr returns `[posts(Timeline), users(Users)]` and `supportsRemoteSearchSuggestions == false`.

- [ ] **Step 2: Run platform tests to verify they fail**

Run: `./gradlew :social:xqt:jvmTest :social:bluesky:jvmTest :social:pixiv:jvmTest :social:mastodon:jvmTest :social:vvo:jvmTest :social:fanbox:jvmTest :social:nostr:jvmTest --tests "*SearchTabsTest"`
Expected: FAIL.

- [ ] **Step 3: Implement search tabs & suggestions across all 8 platforms**

- **XQT**: Add `product: String = "Top"` to `SearchStatusPagingSource` (include `product` in `pagingKey`); replace `Response<Unit>` on `V11GetApi.getSearchTypeahead` with `Response<SearchTypeaheadResponse>` (`users`, `topics`); map `topics` to `UiHashtag(hashtag = topic.topic, description = null, searchContent = topic.topic)` and `users` to `UiProfile` with account profile clickEvent; catch non-`CancellationException` and return `SearchSuggestions()`.
- **Bluesky**: Inspect generated `SearchPostsQueryParams` `sort` parameter type (`SearchPostsSort` / `String`), pass `sort` into `SearchStatusRemoteMediator` (include `sort` in `pagingKey`), declare `top`, `latest`, `users`.
- **Pixiv**: Add `sortOptionId: String` + `credentialFlow: Flow<PixivCredential>` to `PixivSearchTimelineLoader`; add `@GET("v2/search/autocomplete")` to `PixivAppResources` + `PixivService.searchAutoComplete(word)` returning `PixivTagAutoCompleteResponse(tags: List<PixivTag>)` mapped to `UiHashtag(hashtag = name, description = translatedName, searchContent = name)`; run autocomplete + `searchUsers` in parallel inside `coroutineScope` catching non-`CancellationException` per branch.
- **Mastodon & GuestMastodon**: Add `SearchHashtagPagingSource` querying `searchV2(query, type = "hashtags", limit, offset)`; declare `posts`, `users`, `hashtags`; implement `searchSuggestions` via single `searchV2(query, type = null, limit = 5)`.
- **VVO**: Parameterize `SearchStatusRemoteMediator` with `searchType: String = "1"` (`"1"` for `all`, `"61"` for `realtime`, include `searchType` in `pagingKey`); set `supportsRemoteSearchSuggestions = false`.
- **Misskey**: Declare `posts` (`Timeline`) + `users` (`Users`) (already matches default, or explicit).
- **Fanbox**: Declare `posts` (`Timeline`) + `creators` (`Users`, `UiStrings.Creators`).
- **Nostr**: Declare `posts` (`Timeline`) + `users` (`Users`) and set `supportsRemoteSearchSuggestions = false`.

- [ ] **Step 4: Run all social platform tests to verify they pass**

Run: `./gradlew :social:xqt:jvmTest :social:bluesky:jvmTest :social:pixiv:jvmTest :social:mastodon:jvmTest :social:misskey:jvmTest :social:vvo:jvmTest :social:fanbox:jvmTest :social:nostr:jvmTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add social/
git commit -m "feat(social): implement searchTabs and searchSuggestions across built-in platforms"
```

---

### Task 4: Plugin System `searchTabs`, `searchPage`, and `suggest` (`feature/plugin` + SDK)

**Files:**
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/abi/PluginAbiV1.kt`
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/manifest/PluginManifestV1.kt`
- Create: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/wire/WireSearchV1.kt`
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/wire/WireValidationV1.kt`
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/manifest/PluginManifestValidatorV1.kt`
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/installer/PluginPackageValidator.kt`
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/adapter/PluginDataSourceV1.kt`
- Modify: `feature/plugin/sdk/skill/flare-plugin/manifest.schema.json`
- Modify: `feature/plugin/sdk/skill/flare-plugin/flare-plugin.d.ts`
- Modify: `feature/plugin/sdk/skill/flare-plugin/references/manifest.md`
- Modify: `feature/plugin/sdk/skill/flare-plugin/references/capabilities.md`
- Modify: `feature/plugin/AI_AUTHORING.md`
- Tests:
  - Create: `feature/plugin/src/commonTest/kotlin/dev/dimension/flare/feature/plugin/manifest/PluginSearchTabsManifestValidatorTest.kt`
  - Create: `feature/plugin/src/jvmTest/kotlin/dev/dimension/flare/feature/plugin/adapter/PluginSearchTabsAdapterTest.kt`
  - Modify: `feature/plugin/sdk/scripts/schema.test.mjs`

**Interfaces:**
- Consumes: `SearchTab`, `SearchTabKind`, `SearchTabFilter`, `SearchTabFilterOption`, `SearchSuggestions` (Task 1)
- Produces:
  - Manifest: `SearchTabKindV1`, `SearchTabFilterOptionManifestV1`, `SearchTabFilterManifestV1`, `SearchTabManifestV1`, `PluginPlatformManifestV1.searchTabs`
  - ABI: `Capabilities.SEARCH` operations `"searchPage"`, `"suggest"` (gated to `apiVersion >= 2`)
  - Wire: `SearchPageRequestV1`, `SearchSuggestRequestV1`, `SearchSuggestionsV1`
  - `PluginDataSourceV1.searchTabs`, `searchSuggestions`, and legacy `searchStatus`/`searchUser` + `searchOperations` bridging.

- [ ] **Step 1: Write failing validator, adapter, and SDK schema tests**

In `PluginSearchTabsManifestValidatorTest.kt`:
- **Review Focus tests:**
  - `rejectsSearchTabsAndSearchPageAndSuggestOnApiVersion1` (error codes on `apiVersion == 1`).
  - `requiresPairedSearchTabsAndSearchPage` (manifest with `searchTabs` but no `"searchPage"` fails; `"searchPage"` with empty `searchTabs` fails).
  - `validatesUniqueTabIdsAndFilterDefaultOptionId` (duplicate tab ID, empty filter options, or `defaultOptionId` missing from options fails; valid v2 manifest with `timeline`/`gallery`/`users`/`hashtags` tabs + filter + `suggest` passes).
  - `v1LegacyPostsAndProfilesStillValid` (regression check).

In `PluginSearchTabsAdapterTest.kt`:
- `customSearchTabsDispatchSearchPageWithFilterAndParameters` for all 4 `SearchTabKindV1` kinds (`TimelineItemV1`, `ProfileV1`, `HashtagV1`).
- **Review Focus test:** `searchTabsOnlyPluginBridgesLegacySearchStatusAndSearchUser` — v2 plugin declaring `searchTabs` (`gallery` + `users`) + `searchPage` WITHOUT legacy `"posts"` / `"profiles"` exposes `SearchOperation.Posts` & `SearchOperation.Profiles` in `searchOperations`, and `searchStatus("q")` / `searchUser("q")` delegate to the first post/user tab with default filter.
- `legacyPluginFallsBackToDefaultSearchTabs` — v1 plugin with `"posts"` + `"profiles"` produces default `[posts, users]` tabs.
- `suggestOperationReturnsSuggestionsAndSuppressesFallbackOnError` — plugin with `"suggest"` returns mapped users + hashtags, and returns empty `SearchSuggestions()` (non-null) when `"suggest"` throws; plugin without `"suggest"` returns `null`.

In `feature/plugin/sdk/scripts/schema.test.mjs`:
- Add test asserting a v2 manifest with `platform.searchTabs` (`timeline`/`gallery`/`users`/`hashtags` + `filter`) and `capabilities["flare.datasource.search/v1"].operations.{searchPage, suggest}` passes JSON schema validation, and unknown `kind` or `showAllImagesInGallery` fails (`additionalProperties: false`).

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :feature:plugin:jvmTest --tests "*PluginSearchTabs*" && node --test feature/plugin/sdk/scripts/schema.test.mjs`
Expected: FAIL.

- [ ] **Step 3: Implement plugin manifest, ABI, wire types, validator, adapter, and SDK schema/docs**

- Add `SearchTabKindV1`, `SearchTabFilterOptionManifestV1`, `SearchTabFilterManifestV1`, `SearchTabManifestV1` (NO `showAllImagesInGallery`) and `searchTabs: List<SearchTabManifestV1> = emptyList()` to `PluginManifestV1.kt`.
- Add `"searchPage"` and `"suggest"` to `PluginAbiV1.knownCapabilityOperations[Capabilities.SEARCH]`.
- Create `WireSearchV1.kt` with `SearchPageRequestV1`, `SearchSuggestRequestV1(val query: String, val limit: Int = 5)`, `SearchSuggestionsV1`, and validation extensions in `WireValidationV1.kt`.
- In `PluginManifestValidatorV1.kt`, enforce `apiVersion >= 2` for `platform.searchTabs`, `"searchPage"`, and `"suggest"`, paired check `platform.searchTabs.isNotEmpty() == ("searchPage" in searchOps)`, unique IDs, and filter option validation. In `PluginPackageValidator.kt`, collect localized text keys from `platform.searchTabs` titles and filter option titles.
- In `PluginDataSourceV1.kt`, map `searchTabs`, dispatch `searchPage` by `SearchTabKindV1` (using `timelinePageLoader` for `Timeline`/`Gallery`, `pluginRemoteLoader` with `ProfileV1`/`HashtagV1` for `Users`/`Hashtags`), bridge `searchStatus`/`searchUser`/`searchOperations` when legacy `"posts"`/`"profiles"` are absent, and implement `searchSuggestions` via `"suggest"`.
- Update `manifest.schema.json`, `flare-plugin.d.ts`, `references/manifest.md`, `references/capabilities.md`, and `AI_AUTHORING.md`.

- [ ] **Step 4: Run plugin and SDK tests to verify they pass**

Run: `./gradlew :feature:plugin:jvmTest && node --test feature/plugin/sdk/scripts/*.test.mjs`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add feature/plugin/
git commit -m "feat(plugin): support searchTabs, searchPage, and suggest in host API v2 and SDK"
```

---

### Task 5: `SearchPresenter`, `SearchSuggestionsPresenter`, and `DiscoverPresenter` (`shared`)

**Files:**
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/ui/presenter/home/SearchPresenter.kt`
- Create: `shared/src/commonMain/kotlin/dev/dimension/flare/ui/presenter/home/SearchSuggestionsPresenter.kt`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/ui/presenter/home/DiscoverPresenter.kt`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/ui/presenter/home/SearchHistoryPresenter.kt` (add `clearSearchHistory()` temporarily if still referenced until Tasks 6–11 finish)
- Modify: `shared/src/jvmTest/kotlin/dev/dimension/flare/ui/presenter/DiscoverAccountRestorationTest.kt` (adapt to refactored `SearchState`)
- Test: `shared/src/jvmTest/kotlin/dev/dimension/flare/ui/presenter/SearchPresenterTest.kt`
- Test: `shared/src/jvmTest/kotlin/dev/dimension/flare/ui/presenter/SearchSuggestionsPresenterTest.kt`

**Interfaces:**
- Consumes: `SearchTab`, `SearchCapability`, `SearchHistoryRepository`, `SearchProfileHistoryRepository` (Tasks 1–2)
- Produces:
  - `@Immutable public data class SearchTabDescriptor(val id: String, val title: UiText, val kind: SearchTabKind, val filters: ImmutableList<SearchTabFilterOption> = persistentListOf(), val selectedFilterId: String? = null)`
  - `@WebPresenter("search") SearchPresenter(accountType: AccountType, initialQuery: String = "", initialTabId: String? = null, initialFilterId: String? = null)` → `SearchState` (exact top-level properties and actions per Spec §5.5, including `selectedTimeline`, `selectedUsers`, `selectedHashtags`, `selectTab`, `selectFilter`, `recordSelectedUserByKey`)
  - `@WebPresenter("searchSuggestions") SearchSuggestionsPresenter(initialAccountType: AccountType = AccountType.Guest)` → `SearchSuggestionsState` (exact properties and actions per Spec §5.5, including `@WebIgnore recordSearchedProfile`, `recordSearchedProfileByKey`, `clearKeywords`, `clearSearchedProfiles`)
  - `DiscoverState.canSearch: Boolean` (keeping `canSearchPosts` aligned/compatible)

- [ ] **Step 1: Write failing presenter tests**

In `SearchPresenterTest.kt`:
- `lazilyLoadsOnlyActiveTabAndCachesVisitedTabs`: data source with 4 tabs (`top`, `latest`, `users`, `media`); search `"kotlin"` → only `top` loader called (1 load, 0 calls to `latest`/`users`/`media`); `selectTab("users")` → `users` loads; `selectTab("top")` → `top` is NOT re-requested from network; `refreshSuspend()` refreshes ONLY `top`.
- `filterSwitchCreatesNewLoaderAndPreservesPerTabFilter`: Pixiv-style tab with `date_desc`/`popular`/`date_asc`; `selectFilter("popular")` triggers loader with `"popular"`, switching to `users` and back to `illusts` remembers `"popular"`.
- `accountSwitchPreservesMatchingTabIdOrResetsToFirst`: switch from account with `[top, latest, users]` (on `users`) to account with `[posts, users]` → stays on `users`; switch to account with `[posts, creators]` → resets to `posts`.
- `recordSelectedUserByKeyPersistsFromActiveUsersPaging`: select `users` tab, call `recordSelectedUserByKey(user.key)` → writes `UiProfile` into `SearchProfileHistoryRepository` for `selectedAccountType`.

In `SearchSuggestionsPresenterTest.kt`:
- `emptyDraftShowsPerAccountRecentProfilesAndGlobalKeywords` + `clearKeywords` / `clearSearchedProfiles`.
- `localFilteringRespondsImmediatelyBeforeDebounceWindow`: `updateDraftQuery("mi")` immediately filters `recentKeywords` & `recentProfiles` before 300ms elapses and before remote call fires.
- **Review Focus test:** `rapidTypingAndAccountSwitchCancelStaleRemoteSuggestions`: suspend first remote call for `"mi"`, emit `"mika"` (or switch `accountType`), resume first call late → stale results never appear in `suggestedUsers`/`suggestedHashtags`.
- **Review Focus test:** `nullFallsBackToFirstUsersAndHashtagsTabsWhileEmptySuppressesFallback`: data source returning `null` triggers 1 `Refresh(pageSize=5)` on Users + Hashtags tabs; data source returning empty `SearchSuggestions()` triggers 0 tab loader calls; data source with `supportsRemoteSearchSuggestions == false` sets `canSuggest == false` and makes 0 remote calls.

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :shared:jvmTest --tests "dev.dimension.flare.ui.presenter.SearchPresenterTest" --tests "dev.dimension.flare.ui.presenter.SearchSuggestionsPresenterTest"`
Expected: FAIL.

- [ ] **Step 3: Implement `SearchPresenter`, `SearchSuggestionsPresenter`, and `DiscoverPresenter.canSearch`**

- In `SearchPresenter.kt`:
  - Support optional `initialTabId: String? = null` and `initialFilterId: String? = null` (defaulted so existing callers/Web/Swift signatures stay ergonomic; verify `@WebPresenter` supports nullable constructor params, or expose `selectTab`/`selectFilter` invoked by Web URL effect — check `WebPresenterProcessorProvider.kt` constructor parameter rules!).
  - Maintain a `remember(dataSource, query)` map of `Pair<String, String?> -> LazyTabPager` (`Timeline` / `Users` / `Hashtags`) so only activated `(tabId, filterId)` pairs instantiate a `Pager` / `TimelinePresenter`, cached for the lifetime of `(dataSource, query)`.
  - Maintain `selectedTabId` and `selectedFiltersByTab: MutableMap<String, String>` across tab switches; reset caches when `dataSource` or `query` changes while preserving `selectedTabId` if present in the new `tabs`.
  - Expose `selectedTimeline`, `selectedUsers`, `selectedHashtags` directly on `SearchState` (returning `PagingState.Empty {}` for non-active kinds, or `PagingState.Error` on `selectedTimeline` when `serviceState is UiState.Error`).
  - Implement `recordSelectedUserByKey(userKey)` by looking up the loaded `UiProfile` in `selectedUsers` (`PagingState.Success`) and delegating to `SearchProfileHistoryRepository`.
  - Update `rememberDiscoverSearchState(discover)` to delegate cleanly to the new `SearchState`.
- Create `SearchSuggestionsPresenter.kt` annotated `@WebPresenter("searchSuggestions")` with `@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)`:
  - `draftQueryFlow` + `accountTypeFlow` combine with `SearchHistoryRepository.allSearchHistory` and `SearchProfileHistoryRepository.observeRecentProfiles(accountType)` for 0ms local filtering.
  - Remote pipeline: `combine(accountTypeFlow, draftQueryFlow.map { it.trim() })` → `distinctUntilChanged()` → `debounce(300.milliseconds)` → `flatMapLatest` resolving service & calling `searchSuggestions(query)` (or fallback when `null` & `supportsRemoteSuggestions`, capping 5 users + 5 hashtags, deduplicating by key/hashtag, swallowing non-`CancellationException`).
  - Expose `@WebIgnore recordSearchedProfile(profile)` and Web-safe `recordSearchedProfileByKey(userKey)` (resolving from `suggestedUsers` + `recentProfiles`).
- In `DiscoverPresenter.kt`, add `override val canSearch: Boolean = search?.canSearch == true`.

- [ ] **Step 4: Run `:shared` tests to verify they pass**

Run: `./gradlew :shared:jvmTest --tests "dev.dimension.flare.ui.presenter.Search*" --tests "dev.dimension.flare.ui.presenter.DiscoverAccountRestorationTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add shared/
git commit -m "feat(shared): implement lazy multi-tab SearchPresenter and debounced SearchSuggestionsPresenter"
```

---

### Task 6: iOS UIKit User Cell Enhancements & Modular iOS Search/Discover Components (`appleApp/ios`)

**Files:**
- Modify: `appleApp/ios/UI/Component/CollectionViewTimeline.swift` (add optional `onUserSelected: ((UiProfile) -> Void)?` callback, enhance user cell bio/follower display)
- Modify: `appleApp/ios/UI/Component/TimelineCells.swift` (support bio preview + follower count + click hook in `TimelineUserCollectionViewCell` / user cell)
- Create: `appleApp/ios/UI/Component/Search/DiscoverUserCarouselView.swift`
- Create: `appleApp/ios/UI/Component/Search/DiscoverHashtagFlowView.swift`
- Create: `appleApp/ios/UI/Component/Search/IOSSearchTabBar.swift`
- Create: `appleApp/ios/UI/Component/Search/IOSSearchSuggestionsView.swift`
- Create: `appleApp/ios/UI/Component/Search/IOSSearchHashtagListView.swift`
- Create: `appleApp/ios/UI/Component/Search/IOSSearchResultsView.swift`
- Modify: `appleApp/Shared/FlareAppleResource/Resources/Localizable.xcstrings` (add strings for `search_recent_accounts`, `search_recent_queries`, `search_clear_all`, `search_for_query`, `search_ask_ai_query`, `search_suggestions_hashtags`, `search_suggestions_users`, `search_filter`, etc.)

**Interfaces:**
- Consumes: `SearchState`, `SearchSuggestionsState`, `SearchTabDescriptor`, `SearchTabKind`, `UITimelineCollectionView`, `UIGalleryTimelinePagingView`, `FlareTabBarStyle`
- Produces:
  - `UITimelineCollectionView(..., onUserSelected: ((UiProfile) -> Void)? = nil)`
  - `DiscoverUserCarouselView(titleKey: String, state: PagingState<UiProfile>)`
  - `DiscoverHashtagFlowView(state: PagingState<UiHashtag>, canSearch: Bool, onSelect: (String) -> Void)`
  - `IOSSearchTabBar(tabs: [SearchTabDescriptor], selectedTabId: String?, filters: [SearchTabFilterOption], selectedFilterId: String?, onSelectTab: (String) -> Void, onSelectFilter: (String) -> Void)`
  - `IOSSearchSuggestionsView(state: SearchSuggestionsState, agentEnabled: Bool, onSubmitQuery: (String) -> Void, onSelectProfile: (UiProfile) -> Void, onAskAi: (String?) -> Void)`
  - `IOSSearchResultsView(state: SearchState, onSelectHashtag: (String) -> Void, onSelectUser: (UiProfile) -> Void, onRefresh: () async -> Void)`

- [ ] **Step 1: Add `onUserSelected` callback and bio/follower layout to UIKit user cells in `CollectionViewTimeline.swift` & `TimelineCells.swift`**

- Inspect how `.users` cells are configured in `CollectionViewTimeline.swift` & `TimelineCells.swift`; add optional `onUserSelected: ((UiProfile) -> Void)? = nil` on `UITimelineCollectionView` and `UITimelineCollectionViewController`, invoked right before triggering `user.onClicked(...)`.
- Render up to 2 lines of `user.description_` (plain/rich preview) and humanized follower count (`user.matrices.fansCountHumanized`) when `fansCount > 0` inside user rows (keeping accurate `TimelineHeightProviding` / sizing).

- [ ] **Step 2: Create the 6 modular iOS Search & Discover UI components under `appleApp/ios/UI/Component/Search/`**

- `DiscoverUserCarouselView.swift`: section header (`.subheadline.weight(.semibold)` + `.flareSecondaryText()`), edge-to-edge `ScrollView(.horizontal)` with `.padding(.horizontal, 16)` INSIDE `LazyHStack(spacing: 10)`, fixed width `250pt`, `RoundedRectangle(cornerRadius: 18, style: .continuous)` card (`Color.flareSecondarySystemGroupedBackground` + subtle stroke in Plain mode), showing avatar + `RichText(name)` + `UiProfile.Mark` icons + `@handle` + up to 2 lines of `description` (or follower count); 3 skeleton placeholder cards when `.loading`; transparent error card with retry on `.error`.
- `DiscoverHashtagFlowView.swift`: `HFlow(spacing: 8)` with `.padding(.horizontal, 16)`, `12pt` continuous rounded chips showing `item.hashtag` + optional `.caption2` `item.description_` subtitle when non-empty and distinct from `item.hashtag`; skeleton chips when `.loading`; transparent error card on `.error`.
- `IOSSearchTabBar.swift`: mirrors `StatusDetailControls` (`FlareTabBarStyle` pill indicator in Card/Gallery mode, underline + hairline `Divider` in Plain mode) + trailing filter `Menu` when `!filters.isEmpty`; hidden when `tabs.count <= 1 && filters.isEmpty`.
- `IOSSearchSuggestionsView.swift`: scrollable custom overlay (`Color.flareSystemGroupedBackground`, `.scrollDismissesKeyboard(.interactively)`):
  - Empty `draftQuery`: "Recent Accounts" section (horizontal edge-to-edge 44pt avatar bubbles with `✕` remove button + section "Clear" button), "Recent Searches" grouped card (section "Clear" button + rows with tap & delete), and inline "Ask AI" grouped card when `agentEnabled`.
  - Non-empty `draftQuery`: quick action grouped card ("Search `<query>`" + inline "Ask AI `<query>`" when `agentEnabled`), matched local recent profiles & keywords (0ms), "Hashtags" grouped card (with subtle inline `ProgressView` in header while `isLoadingSuggestions`), and "Users" grouped card (avatar + name/marks + handle + follower count).
- `IOSSearchHashtagListView.swift`: grouped card list for `PagingState<UiHashtag>` with loading skeleton, append footer, retry error view, and `ListEmptyView`.
- `IOSSearchResultsView.swift`: `VStack(spacing: 0)` with `IOSSearchTabBar` + switched native content:
  - `.timeline` → `UITimelineCollectionView(data: state.selectedTimeline, detailStatusKey: nil, columnCount: ...)`
  - `.gallery` → `UIGalleryTimelinePagingView(data: state.selectedTimeline)`
  - `.users` → `UITimelineCollectionView(detailStatusKey: nil, userData: state.selectedUsers, columnCount: ..., onUserSelected: onSelectUser)`
  - `.hashtags` → `IOSSearchHashtagListView(data: state.selectedHashtags, onSelect: onSelectHashtag)`
  - Empty / unavailable overlay via `ListEmptyView`.

- [ ] **Step 3: Regenerate Xcode project and verify iOS build**

Run: `cd appleApp && xcodegen generate && xcodebuild -project Flare.xcodeproj -scheme iOS -destination 'generic/platform=iOS Simulator' CODE_SIGNING_ALLOWED=NO build`
Expected: BUILD SUCCEEDED (note: `:apple-shared` Kotlin framework compiles during pre-build script).

- [ ] **Step 4: Commit**

```bash
git add appleApp/
git commit -m "feat(ios): add UIKit-backed search result, suggestions, and Discover UI components"
```

---

### Task 7: iOS `DiscoverScreen` & `SearchScreen` State Machine & Route Integration (`appleApp/ios`)

**Files:**
- Create: `appleApp/ios/Common/DiscoverSearchPhase.swift` (pure testable state machine struct for Discover ↔ Suggestions ↔ Results transitions)
- Modify: `appleApp/ios/UI/Screen/DiscoverScreen.swift`
- Create: `appleApp/ios/UI/Screen/SearchScreen.swift`
- Modify: `appleApp/ios/UI/Route/Route.swift` (remove `.environment(\.timelineListRenderer, nil)` on `.search`, wire to iOS `SearchScreen`)
- Modify: `appleApp/project.yml` (add `DiscoverSearchPhase.swift` to `iOSTests` sources so unit tests run directly without full host)
- Test: `appleApp/iosTests/DiscoverSearchPhaseTests.swift`

**Interfaces:**
- Consumes: `DiscoverPresenter`, `SearchPresenter`, `SearchSuggestionsPresenter` (Task 5), `DiscoverUserCarouselView`, `DiscoverHashtagFlowView`, `IOSSearchSuggestionsView`, `IOSSearchResultsView` (Task 6)
- Produces:
  - `enum DiscoverSearchPhase: Equatable { case discover, suggestions, results(String) }`
  - `struct DiscoverSearchPhaseMachine` with deterministic transitions (`beginEditing()`, `updateDraftText(_:)`, `commitSearch(_:)`, `selectHashtag(_:)`, `cancelSearch()`, `clearSearch()`)
  - Native UIKit-backed iOS `DiscoverScreen` and `SearchScreen`.

- [ ] **Step 1: Write failing unit tests in `DiscoverSearchPhaseTests.swift`**

Pin **Review Focus #5**:
```swift
func testHashtagTapEntersResultsAndCancelReturnsToDiscover() {
    var machine = DiscoverSearchPhaseMachine()
    XCTAssertEqual(machine.phase, .discover)
    machine.selectHashtag("#SwiftUI")
    XCTAssertEqual(machine.phase, .results("#SwiftUI"))
    XCTAssertEqual(machine.committedQuery, "#SwiftUI")
    XCTAssertEqual(machine.searchText, "#SwiftUI")
    machine.cancelSearch()
    XCTAssertEqual(machine.phase, .discover)
    XCTAssertEqual(machine.committedQuery, "")
    XCTAssertEqual(machine.searchText, "")
}

func testRefocusingFromResultsShowsSuggestionsWithoutLosingCommittedQueryUntilCleared() {
    var machine = DiscoverSearchPhaseMachine()
    machine.commitSearch("mika")
    XCTAssertEqual(machine.phase, .results("mika"))
    machine.beginEditing()
    XCTAssertEqual(machine.phase, .suggestions)
    XCTAssertEqual(machine.committedQuery, "mika")
    machine.endEditingWithoutCommit()
    XCTAssertEqual(machine.phase, .results("mika"))
    machine.clearSearch()
    XCTAssertEqual(machine.phase, .discover)
}
```

- [ ] **Step 2: Run iOS unit test to verify it fails**

Run: `cd appleApp && xcodegen generate && xcodebuild -project Flare.xcodeproj -scheme iOS -destination 'platform=iOS Simulator,name=iPhone 16' -only-testing:iOSTests/DiscoverSearchPhaseTests test`
Expected: FAIL (missing `DiscoverSearchPhaseMachine`).

- [ ] **Step 3: Implement `DiscoverSearchPhase.swift`, iOS `DiscoverScreen.swift`, iOS `SearchScreen.swift`, and update `Route.swift`**

- Implement `DiscoverSearchPhaseMachine` with no `DispatchQueue.main.async` workarounds.
- Rewrite `appleApp/ios/UI/Screen/DiscoverScreen.swift`:
  - Keep the existing top-right account switcher Menu (`AvatarView + handle.display + chevronDown`) unchanged!
  - In `.discover` phase: render `UITimelineCollectionView` (`TimelineListBackground(columnPolicy: .adaptive)`) with `accessoryItems` hosting `DiscoverUserCarouselView` + `DiscoverHashtagFlowView` + section header for posts, supporting pull-to-refresh, `tabBarNotificationCenter` single-tap scroll-to-top and double-tap refresh with haptic feedback, and `ListEmptyView` when `hasNoRecommendations`.
  - In `.suggestions` phase: render `IOSSearchSuggestionsView` syncing `draftQuery` and `selectedAccountType` into `SearchSuggestionsPresenter`; tapping a user calls `recordSearchedProfile(user)` + `user.onClicked(...)`; tapping a hashtag calls `commitSearch(tag.searchContent)`.
  - In `.results(query)` phase: render `IOSSearchResultsView` in-place with navigation title displaying the active query (or back/cancel control returning to `.discover`), syncing account switches cleanly to both `SearchPresenter` and `SearchSuggestionsPresenter`.
  - Attach `.searchable(text: ..., isPresented: ...)` cleanly WITHOUT `.searchSuggestions` and WITHOUT the old bottom floating `AskAiSearchAccessory`.
- Create `appleApp/ios/UI/Screen/SearchScreen.swift` for `Route.search(accountType, query)`:
  - Keeps existing top-right account switcher Menu unchanged; starts in `.results(initialQuery)` (or `.suggestions` if `initialQuery` is empty), records initial non-empty query once, and reuses `IOSSearchSuggestionsView` + `IOSSearchResultsView`.
- Update `Route.swift` line 154 to construct the iOS `SearchScreen` without `.environment(\.timelineListRenderer, nil)`.

- [ ] **Step 4: Run iOS unit tests and build**

Run: `cd appleApp && xcodegen generate && xcodebuild -project Flare.xcodeproj -scheme iOS -destination 'platform=iOS Simulator,name=iPhone 16' -only-testing:iOSTests/DiscoverSearchPhaseTests test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add appleApp/
git commit -m "feat(ios): rebuild DiscoverScreen and SearchScreen on UIKit timeline with multi-tab search and live suggestions"
```

---

### Task 8: macOS Discover & Search Multi-Tab + Suggestions Cutover (`FlareAppleUI` + `appleApp/macos`)

**Files:**
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/DiscoverContentScreen.swift`
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/SearchScreen.swift`
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/SearchHistorySuggestions.swift`
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineListRenderer.swift` (remove now-dead `TimelineListUserStrip` / `SearchResultProfileView` if unused, or keep only what macOS/LocalHistory uses)
- Modify: `appleApp/macos/UI/Screen/DiscoverScreen.swift`
- Test: `appleApp/macosTests/MacSearchTabPresentationTests.swift` (new)

**Interfaces:**
- Consumes: `SearchPresenter`, `SearchSuggestionsPresenter`, `DiscoverPresenter` (Task 5), `TimelineGalleryItemView`
- Produces: macOS-clean `DiscoverContentScreen`, `SearchScreen`, and `SearchHistorySuggestions` supporting all 4 `SearchTabKind`s, filter picker, recent searched profiles, Clear All, and 300ms debounced suggestions.

- [ ] **Step 1: Write failing macOS unit test in `MacSearchTabPresentationTests.swift`**

Verify tab/filter bar visibility logic (hidden when `<= 1` tab and no filter; shown when `> 1` tab or filter present) and suggestion section visibility logic (empty draft shows recent profiles + recent keywords; non-empty draft shows matched local + debounced hashtags + users).

- [ ] **Step 2: Run macOS test to verify it fails**

Run: `cd appleApp && xcodegen generate && xcodebuild -project Flare.xcodeproj -scheme MacTimelineTests -only-testing:MacTimelineTests/MacSearchTabPresentationTests test`
Expected: FAIL.

- [ ] **Step 3: Refactor `FlareAppleUI` Discover/Search/Suggestions views for macOS**

- Remove dead `#if os(iOS)` and `timelineListRenderer` branches from `DiscoverContentScreen.swift` and `SearchScreen.swift` (iOS now has dedicated screens from Task 7).
- Wire both screens to `SearchSuggestionsPresenter` and the new `SearchPresenter` API (`tabs`, `selectedTabId`, `selectedTabKind`, `selectedTabFilters`, `selectedFilterId`, `selectedTimeline`, `selectedUsers`, `selectedHashtags`).
- Render a clean macOS tab bar (horizontal pill/segmented buttons + trailing filter `Picker`/Menu) above search results:
  - `.timeline` → `TimelinePagingListContent(data: selectedTimeline)`
  - `.gallery` → adaptive `LazyVGrid` of `TimelineGalleryItemView`
  - `.users` → full paginated `UiProfile` list (with bio preview + `recordSearchedProfile` on tap)
  - `.hashtags` → clickable hashtag list (showing `hashtag` + optional `description`)
- Upgrade `SearchHistorySuggestions` to render recent searched accounts row (with delete/Clear All), recent keywords (with delete/Clear All), and debounced hashtags & users (tapping a user calls `recordSearchedProfile(user)` + opens profile; tapping a hashtag commits search).
- Upgrade Discover hashtag chips on macOS to also display optional `description` subtitle.

- [ ] **Step 4: Run macOS tests and macOS build**

Run: `cd appleApp && xcodegen generate && xcodebuild -project Flare.xcodeproj -scheme MacTimelineTests test && xcodebuild -project Flare.xcodeproj -scheme macOS CODE_SIGNING_ALLOWED=NO build`
Expected: PASS & BUILD SUCCEEDED.

- [ ] **Step 5: Commit**

```bash
git add appleApp/
git commit -m "feat(macos): migrate Discover and Search to multi-tab SearchPresenter and live suggestions"
```

---

### Task 9: Android Discover & Search Multi-Tab + Suggestions Cutover (`app/`)

**Files:**
- Modify: `app/src/main/java/dev/dimension/flare/ui/component/SearchBar.kt`
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/home/DiscoverScreen.kt`
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/home/SearchScreen.kt`
- Modify: `app/src/main/res/values/strings.xml` (and `values-zh-rCN/strings.xml`)
- Modify: `app/src/androidTest/java/dev/dimension/flare/ui/component/EmptyStatesTest.kt`
- Test: `app/src/test/java/dev/dimension/flare/ui/screen/home/SearchTabsAndroidPresenterTest.kt`

**Interfaces:**
- Consumes: `SearchPresenter`, `SearchSuggestionsPresenter`, `DiscoverPresenter` (Task 5), `GalleryTimelineItem` (`compose-ui`)
- Produces: Material 3 multi-tab `searchContent` + upgraded `SearchBar` expanded suggestions (recent accounts strip, Clear All, 300ms debounced hashtags & users).

- [ ] **Step 1: Write failing Android unit/presenter tests**

Verify `searchBarPresenter` wires `SearchSuggestionsPresenter` (`updateDraftQuery`, `updateAccountType`, `clearKeywords`, `clearSearchedProfiles`, `recordSearchedProfile`) and `DiscoverScreen`/`SearchScreen` presenters track `selectedTabKind`, `isRefreshing`, and `selectTab`/`selectFilter`.

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testPlayDebugUnitTest --tests "dev.dimension.flare.ui.screen.home.SearchTabsAndroidPresenterTest"`
Expected: FAIL.

- [ ] **Step 3: Refactor `SearchBar.kt`, `DiscoverScreen.kt`, and `SearchScreen.kt`**

- In `SearchBar.kt`:
  - Replace `SearchHistoryPresenter` with `SearchSuggestionsPresenter`, syncing `queryTextState.text` via `LaunchedEffect` / `snapshotFlow` and syncing active `accountType`.
  - In `ExpandedFullScreenSearchBar`:
    - Empty query: horizontal `LazyRow` of `recentProfiles` (avatar + name + remove icon + "Clear" header button) + "Recent searches" header with "Clear" button + keyword items.
    - Non-empty query: quick "Search `<query>`" item, matched recent keywords/profiles, "Hashtags" section (with inline `CircularProgressIndicator` while `isLoadingSuggestions`), and "Users" section (tapping calls `recordSearchedProfile(user)` + opens profile).
  - Replace `LazyStaggeredGridScope.searchContent(state: SearchState)`:
    - Render full-line tab row (`SecondaryScrollableTabRow` or `LazyRow` of `FilterChip`s) + trailing filter `DropdownMenu` when `tabs.size > 1 || selectedTabFilters.isNotEmpty()`.
    - Switch by `selectedTabKind`:
      - `Timeline` → `status(state.selectedTimeline)`
      - `Gallery` → post-level gallery grid (`GalleryTimelineItem` / `galleryStatus(state.selectedTimeline)`)
      - `Users` → full paginated `UiProfile` list cards (avatar + name + handle + 2-line bio preview, tapping invokes `onUserClick` recording searched profile + navigating)
      - `Hashtags` → paginated `UiHashtag` list items (`hashtag` + optional `description`, tapping commits search)
    - Empty/unavailable state driven by `state.isSearchUnavailable || state.isSelectedTabEmpty`.
- In `DiscoverScreen.kt`, display `hashtag.description` subtitle on Discover hashtag cards when present and pass `state.canSearch` + `state.selectedAccountType` to `SearchBar`.
- Update `EmptyStatesTest.kt` to compile and pass against the new `SearchState` interface.

- [ ] **Step 4: Run Android unit tests and compile debug + androidTest APKs**

Run: `./gradlew :app:testPlayDebugUnitTest :app:compilePlayDebugKotlin :app:compilePlayDebugAndroidTestKotlin`
Expected: PASS & BUILD SUCCESSFUL.

- [ ] **Step 5: Commit**

```bash
git add app/
git commit -m "feat(android): migrate Discover and Search to multi-tab SearchPresenter and live suggestions"
```

---

### Task 10: Desktop Discover & Search Multi-Tab + Suggestions Cutover (`desktopApp/`)

**Files:**
- Modify: `desktopApp/src/main/kotlin/dev/dimension/flare/ui/screen/home/DiscoverScreen.kt`
- Modify: `desktopApp/src/main/kotlin/dev/dimension/flare/ui/screen/home/SearchScreen.kt`
- Modify: `desktopApp/src/main/composeResources/values/strings.xml` (and `values-zh-rCN/strings.xml`)
- Test: `desktopApp/src/test/kotlin/dev/dimension/flare/ui/screen/home/SearchTabsDesktopTest.kt`

**Interfaces:**
- Consumes: `SearchPresenter`, `SearchSuggestionsPresenter`, `DiscoverPresenter` (Task 5), `GalleryTimelineItem` (`compose-ui`)
- Produces: Fluent UI multi-tab `SearchScreen` + upgraded `AutoSuggestionBox` flyout on both Discover and Search.

- [ ] **Step 1: Write failing Desktop test in `SearchTabsDesktopTest.kt`**

Verify Desktop search tab/filter helper logic (selected tab resolution, empty/unavailable state mapping, and suggestion section ordering for empty vs non-empty draft queries).

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :desktopApp:test --tests "dev.dimension.flare.ui.screen.home.SearchTabsDesktopTest"`
Expected: FAIL.

- [ ] **Step 3: Refactor Desktop `DiscoverScreen.kt` and `SearchScreen.kt`**

- Replace `SearchHistoryPresenter` with `SearchSuggestionsPresenter` in both screens, syncing `textState.text` and `selectedAccountType`.
- Upgrade `AutoSuggestionBox` flyout to show sectioned suggestions:
  - Empty query: recent searched profiles (clickable to open profile + remove + Clear All) + recent keywords (clickable to search + delete + Clear All).
  - Non-empty query: matched recents + debounced `suggestedHashtags` (tap to search) + `suggestedUsers` (tap calls `recordSearchedProfile` + opens profile).
- Upgrade `SearchScreen.kt`:
  - Render Fluent `LiteFilter` / `PillButton` row for `state.tabs` + trailing filter dropdown menu for `state.selectedTabFilters`.
  - Render active tab content by `state.selectedTabKind`: `Timeline` (`status(selectedTimeline)`), `Gallery` (multi-column `GalleryTimelineItem` grid), `Users` (full paginated user cards with bio preview + `recordSearchedProfile`), and `Hashtags` (clickable hashtag cards with optional description).
- Show optional `hashtag.description` on Discover hashtag cards.

- [ ] **Step 4: Run Desktop tests and compile**

Run: `./gradlew :desktopApp:test :desktopApp:compileKotlin`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add desktopApp/
git commit -m "feat(desktop): migrate Discover and Search to multi-tab SearchPresenter and live suggestions"
```

---

### Task 11: Web Presenter Codegen + Multi-Tab Search, Post-Level Gallery Grid & Suggestions (`web/`)

**Files:**
- Create: `web/src/lib/components/search/SearchGalleryGrid.svelte`
- Create: `web/src/lib/components/search/SearchSuggestionsPanel.svelte`
- Modify: `web/src/routes/discover/+page.svelte`
- Modify: `web/src/routes/search/+page.svelte`
- Modify: `web/messages/en.json` and `web/messages/zh-CN.json` (plus any locales needed for `i18n-catalog-consistency.test.mjs`)
- Test: `web/scripts/search-route.test.mjs` (new — URL param round-trip for `account`, `q`, `tab`, `filter`)

**Interfaces:**
- Consumes: Generated `@flare/web-presenters/search.svelte` & `@flare/web-presenters/searchSuggestions.svelte` (from Task 5 `@WebPresenter`), `localizedUiText`, `TimelineList`, `UserDisplay`
- Produces: Post-level waterfall `SearchGalleryGrid.svelte`, `SearchSuggestionsPanel.svelte`, URL-synced multi-tab `/search` route, and live-suggestions Discover search bar.

- [ ] **Step 1: Regenerate Web presenters and write failing URL/route helper test**

Run: `cd web && pnpm kotlin:build:dev` (verifies `WebPresenterProcessor` compiles `SearchState` and `SearchSuggestionsState` cleanly with zero sealed-decoder errors!).
Create `web/scripts/search-route.test.mjs` testing `buildSearchUrl({ account, q, tab, filter })` round-trip (omitting empty params, preserving `tab` and `filter`, resetting `filter` when `tab` changes).

- [ ] **Step 2: Run Web test to verify it fails**

Run: `cd web && node --test scripts/search-route.test.mjs`
Expected: FAIL.

- [ ] **Step 3: Implement `SearchGalleryGrid.svelte`, `SearchSuggestionsPanel.svelte`, and update `/discover` & `/search`**

- Extract pure URL helper (e.g. `web/src/lib/deeplink/searchRoute.ts`) and pass `search-route.test.mjs`.
- Create `SearchGalleryGrid.svelte`: responsive CSS multi-column / grid of post-level cards for `PagingState<UiTimelineV2>` (renders cover image `post.images[0]` when present or text fallback + author avatar & display name row + click-to-detail + intersection-observer pagination + loading skeleton + error retry).
- Create `SearchSuggestionsPanel.svelte`: binds `createSearchSuggestionsPresenterController`, renders:
  - Empty draft: horizontal `recentProfiles` strip (avatar + name + remove `×` + Clear All; click calls `recordSearchedProfileByKey` + opens profile) + `recentKeywords` list (delete + Clear All).
  - Non-empty draft: local matches + debounced `suggestedHashtags` (click searches tag) + `suggestedUsers` (click calls `recordSearchedProfileByKey` + opens profile) + subtle loading indicator.
- Update `web/src/routes/discover/+page.svelte`: attach `SearchSuggestionsPanel` dropdown to search input (syncing `discover.selectedAccountType`), show optional `hashtag.description` subtitle on trending hashtag chips, and enable hashtag click whenever `discover.canSearch`.
- Update `web/src/routes/search/+page.svelte`:
  - Parse `?account=&q=&tab=&filter=` and sync `search.selectTab(tab)` / `search.selectFilter(filter)` cleanly with URL updates.
  - Render DaisyUI tab bar for `search.tabs` + `<select>` / dropdown for `search.selectedTabFilters`.
  - Switch content by `search.selectedTabKind`: `Timeline` → `TimelineList`, `Gallery` → `SearchGalleryGrid`, `Users` → full paginated `UserDisplay` list calling `search.recordSelectedUserByKey(user.key)` on click, `Hashtags` → clickable hashtag list.
  - Attach `SearchSuggestionsPanel` to the search input.

- [ ] **Step 4: Run Web checks and codegen tests**

Run: `cd web && pnpm check && pnpm test:codegen`
Expected: PASS (0 svelte-check errors, all `scripts/*.test.mjs` pass).

- [ ] **Step 5: Commit**

```bash
git add web/
git commit -m "feat(web): add multi-tab search, post-level gallery grid, and debounced suggestions"
```

---

### Task 12: Clean Up Legacy `SearchHistoryPresenter` & Full Cross-Platform Verification

**Files:**
- Delete: `shared/src/commonMain/kotlin/dev/dimension/flare/ui/presenter/home/SearchHistoryPresenter.kt` (once `rg SearchHistoryPresenter` confirms zero remaining callers)

**Interfaces:**
- Consumes: All changes from Tasks 1–11
- Produces: Clean repository with zero dead legacy search history presenter code and green builds/tests across all platforms.

- [ ] **Step 1: Verify zero remaining references to `SearchHistoryPresenter` and delete it**

Run: `rg -n "SearchHistoryPresenter|SearchHistoryState" shared/ app/ desktopApp/ appleApp/ web/ feature/`
Remove `SearchHistoryPresenter.kt` once empty.

- [ ] **Step 2: Run full cross-platform test and build verification**

Run in order:
1. `./gradlew :shared:jvmTest :feature:plugin:jvmTest :social:xqt:jvmTest :social:bluesky:jvmTest :social:pixiv:jvmTest :social:mastodon:jvmTest :social:misskey:jvmTest :social:vvo:jvmTest :social:fanbox:jvmTest :social:nostr:jvmTest`
2. `./gradlew :app:testPlayDebugUnitTest :app:compilePlayDebugKotlin :desktopApp:test :desktopApp:compileKotlin`
3. `node --test feature/plugin/sdk/scripts/*.test.mjs`
4. `cd web && pnpm check && pnpm test:codegen`
5. `cd appleApp && xcodegen generate && xcodebuild -project Flare.xcodeproj -scheme iOS -destination 'platform=iOS Simulator,name=iPhone 16' -only-testing:iOSTests test && xcodebuild -project Flare.xcodeproj -scheme MacTimelineTests test`
Expected: All builds and test suites PASS with zero errors.

- [ ] **Step 3: Commit cleanup**

```bash
git add -A
git commit -m "refactor(shared): remove obsolete SearchHistoryPresenter after full cutover"
```
