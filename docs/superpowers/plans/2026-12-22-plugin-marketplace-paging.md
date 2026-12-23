# Plugin Marketplace Pager + RemoteMediator Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Rebuild the Flare plugin marketplace on AndroidX `Pager` + `RemoteMediator` + `PresenterBase` + `PagingState` across `feature:plugin`, Android, Desktop, iOS, and macOS so opening the store always shows cached entries immediately while auto-refreshing via HTTP conditional requests (`ETag`/`Last-Modified` -> `304`), and silently keeps cached entries if a refresh fails.

**Architecture:** `PluginMarketplace` keeps its isolated atomic JSON cache (`plugin-marketplace-v1/catalog.json`) with separated `cacheMutex` (fast cache reads/writes + `catalogRevision: StateFlow<Long>`) and `refreshMutex` (serialized conditional HTTP refreshes). `PluginMarketplacePagingSource` reads disk/memory cache and auto-invalidates on `catalogRevision` changes without races, while `PluginMarketplaceRemoteMediator` returns `LAUNCH_INITIAL_REFRESH` and absorbs refresh errors whenever non-empty cached plugins exist. A new Molecule `PluginMarketplacePresenter : PresenterBase<State>` pairs `Pager.flow.cachedIn(scope)` + `combine(queryFlow)` filtering with an owned `PluginManagementPresenterV1` for install review/confirmation, replacing hand-rolled marketplace loading across all 4 platforms.

**Tech Stack:** Kotlin Multiplatform (`shared`, `feature:plugin`, `apple-shared`), AndroidX Paging 3 (`Pager`, `RemoteMediator`, `PagingSource`, `PagingData.filter`), Cash Molecule (`PresenterBase`, `producePresenter`, `KotlinPresenter`), Ktor Client, Okio, Compose Multiplatform / Material 3 / Compose Fluent, SwiftUI (iOS + macOS, SKIE).

**Spec:** `docs/superpowers/specs/2026-12-22-plugin-marketplace-paging-design.md`

## Global Constraints

- Do not add Room tables or schema migrations to `shared`'s `CacheDatabase`; marketplace persistence stays in `appFiles.directory("plugin-marketplace-v1") / "catalog.json"`.
- Keep `shared` changes strictly limited to making `PagingItems.refreshSuspend()` `public` (`@HiddenFromObjC` class remains unchanged for ObjC/Swift and Web). Do not expose `internal DebugRepository`; log non-cancellation refresh errors via `shared`'s public `tryRun` (rethrow `CancellationException` and non-`Exception` `Throwable`s).
- Preserve all existing marketplace security bounds (`CATALOG_URL = "https://flareapp.moe/plugins/index.json"`, `MAX_CATALOG_BYTES = 1 MiB`, max 500 plugins, `followRedirects = false`, 20s timeout, strict GitHub/icon URL and image validation, commitSha pin checks).
- Preserve backward compatibility with legacy on-disk `catalog.json` files lacking `etag` / `lastModified`.
- `apple-shared` has `DefaultArgumentInterop.Enabled(false)`; `PluginMarketplacePresenter` must expose a public no-arg constructor for Swift and mark parameterized test/internal constructors `@HiddenFromObjC`; every throwing `suspend` method on `PluginMarketplacePresenter.State` must carry `@Throws(Exception::class)`.
- Searching must filter downstream of `Pager.flow.cachedIn(scope)` (no debounce, no `Pager` recreation or network re-fetch on query changes).
- Non-empty cache + refresh failure must silently preserve the cached list (2B semantics) and allow offline search to enter `PagingState.Empty` instead of `PagingState.Error`.
- Keep the repo compiling and existing tests passing after every task; legacy `PluginMarketplace.load` / `PluginManagementPresenterV1` marketplace APIs are retired in Task 6 once all 4 platforms migrate.

## Review Focus

1. **Legacy `catalog.json` without `etag`/`lastModified`**: Existing devices upgrading must read the old JSON cleanly, issue an unconditional `GET` (no `If-None-Match`/`If-Modified-Since`), and upgrade the cache file when `200 OK` returns validator headers. *(Pinned in Task 1 — `PluginMarketplaceTest`)*
2. **Malformed or oversized `ETag` / `Last-Modified` response headers**: Headers containing ISO control characters (e.g. `\r\n`) or exceeding 512 chars must be sanitized to `null` rather than poisoning future requests. *(Pinned in Task 1 — `PluginMarketplaceTest`)*
3. **Backward clock jump in `isStale()`**: When `now() < previous.fetchedAt`, elapsed time is negative (`!in 0 until minInterval`) and `isStale()` must return `true` rather than suppressing refresh indefinitely. *(Pinned in Task 1 — `PluginMarketplaceTest`)*
4. **Empty cached catalog (`plugins = []`) + offline refresh failure**: Only non-empty cached plugins absorb refresh failure; if the cached catalog had zero plugins and refresh fails, `RemoteMediator` must return `MediatorResult.Error` so the user sees `PagingState.Error` with Retry. *(Pinned in Task 1 — `PluginMarketplacePagingTest`)*
5. **Search query retained across refresh and newly matched/unmatched items reflected live**: Refreshing while a query is active must keep `state.query` intact, update between `Success` and `Empty` when remote entries change, and never trigger extra HTTP requests when editing or clearing the query. *(Pinned in Task 2 — `PluginMarketplacePresenterTest`)*

---

## File Structure

- `shared/src/commonMain/kotlin/dev/dimension/flare/common/PagingItems.kt` — widen `refreshSuspend()` to `public` so `feature:plugin` can await refresh completion on any `PagingState`.
- `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplace.kt` — dual-lock cache/refresh (`cacheMutex` + `refreshMutex`), conditional HTTP (`ETag`/`Last-Modified`/`304`), `catalogRevision: StateFlow<Long>`, `refresh()`, `isStale()`, `PluginMarketplaceEntryV1.matchesQuery()`.
- `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplacePaging.kt` — `marketplacePagingConfig`, `PluginMarketplacePagingSource`, `PluginMarketplaceRemoteMediator`.
- `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/management/PluginMarketplacePresenter.kt` — Molecule `PresenterBase<PluginMarketplacePresenter.State>` combining `Pager` + local `query` filter + delegated `PluginManagementPresenterV1` install flow.
- `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/management/PluginManagementPresenterV1.kt` — add `inspectMarketplace(entry: PluginMarketplaceEntryV1)` in Task 2; remove legacy `marketplace` state/job/methods in Task 6.
- `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/management/PluginAppleFacadeV1.kt` — remove legacy marketplace forwarding methods in Task 6.
- `app/src/main/java/dev/dimension/flare/ui/screen/settings/AndroidPluginManagementScreen.kt` & `SettingsSelectEntryBuilder.kt` — split `AndroidPluginMarketplaceScreen` consuming `PluginMarketplacePresenter` + `PagingState` + `itemsIndexed`.
- `desktopApp/src/main/kotlin/dev/dimension/flare/ui/screen/settings/DesktopPluginManagementScreen.kt` & `Router.kt` — split `DesktopPluginMarketplaceScreen` consuming `PluginMarketplacePresenter` + `PagingState` + `items`.
- `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/PluginManagementView.swift` — migrate `PluginMarketplaceView` to `KotlinPresenter(presenter: PluginMarketplacePresenter())` + `PagingView` + macOS `controlActiveState` refresh + decoupled `PluginInstallPresentationModifier`.
- Tests:
  - `feature/plugin/src/jvmTest/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplaceTest.kt`
  - `feature/plugin/src/jvmTest/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplacePagingTest.kt`
  - `feature/plugin/src/jvmTest/kotlin/dev/dimension/flare/feature/plugin/management/PluginMarketplacePresenterTest.kt`
  - `feature/plugin/src/jvmTest/kotlin/dev/dimension/flare/feature/plugin/management/PluginManagementPresenterV1Test.kt`
  - `feature/plugin/src/jvmTest/kotlin/dev/dimension/flare/feature/plugin/management/PluginGitHubManagementTest.kt`
  - `app/src/androidTest/java/dev/dimension/flare/ui/screen/settings/PluginMarketplaceScreenTest.kt`
  - `desktopApp/src/test/kotlin/dev/dimension/flare/ui/screen/settings/DesktopPluginManagementScreenTest.kt`

---

### Task 1: `PagingItems.refreshSuspend` Visibility, `PluginMarketplace` Conditional Refresh & Dual Locks, and Paging Source / RemoteMediator

**Files:**
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/common/PagingItems.kt:118`
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplace.kt`
- Create: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplacePaging.kt`
- Modify: `feature/plugin/src/jvmTest/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplaceTest.kt`
- Create: `feature/plugin/src/jvmTest/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplacePagingTest.kt`

**Interfaces:**
- Consumes: `AppFileStore`, `PlatformDispatchers.IO`, `tryRun` (`dev.dimension.flare.data.repository.tryRun`), `androidx.paging.{PagingConfig, PagingSource, RemoteMediator, LoadType, ExperimentalPagingApi}`.
- Produces:
  - `public suspend fun PagingItems<T>.refreshSuspend()` (`shared`)
  - `public fun PluginMarketplaceEntryV1.matchesQuery(query: String): Boolean`
  - `internal val PluginMarketplace.catalogRevision: StateFlow<Long>`
  - `public suspend fun PluginMarketplace.refresh(): PluginMarketplaceCatalogV1`
  - `internal suspend fun PluginMarketplace.isStale(minInterval: Duration): Boolean`
  - `internal val marketplacePagingConfig: PagingConfig`
  - `internal class PluginMarketplacePagingSource(marketplace: PluginMarketplace, scope: CoroutineScope, dispatcher: CoroutineDispatcher = PlatformDispatchers.IO) : PagingSource<Int, PluginMarketplaceEntryV1>`
  - `internal class PluginMarketplaceRemoteMediator(marketplace: PluginMarketplace, dispatcher: CoroutineDispatcher = PlatformDispatchers.IO) : RemoteMediator<Int, PluginMarketplaceEntryV1>`

- [ ] **Step 1: Write failing tests in `PluginMarketplaceTest.kt` and `PluginMarketplacePagingTest.kt`**

In `PluginMarketplaceTest.kt`, replace `catalogCachesAcrossRestartsAndOnlyRefreshesAfterAnHourOrOnRequest` and add tests covering:
- `refreshSendsConditionalHeadersHandles304AndOnlyBumpsRevisionWhenCatalogChanges`:
  - First `refresh()` sends no `If-None-Match` / `If-Modified-Since`, receives `200` with `ETag: "v1"` and `Last-Modified: Tue, 10 Nov 2026 00:00:00 GMT` -> `catalogRevision.value == 1L`.
  - Second `refresh()` sends `If-None-Match: "v1"` and `If-Modified-Since: Tue, 10 Nov 2026 00:00:00 GMT`, receives `304 Not Modified` -> returns cached catalog, `catalogRevision.value == 1L`, disk cache preserved across restart.
  - Third `refresh()` receives `200` with identical catalog and `ETag: "v1b"` -> `catalogRevision.value == 1L`, next request sends `If-None-Match: "v1b"`.
  - Fourth `refresh()` receives `200` with modified catalog -> `catalogRevision.value == 2L`.
- `refreshOnEmptyCacheRejects304`: `304` when `cachedCatalog() == null` throws and leaves cache `null`.
- `legacyCacheWithoutValidatorsDeserializesAndUpgradesOn200` *(Review Focus #1)*: write raw `{"fetchedAt":1000,"catalog":$CATALOG}` to `plugin-marketplace-v1/catalog.json`, verify `cachedCatalog()` succeeds, next `refresh()` sends no validator headers, and upgrades file with returned `ETag`.
- `malformedValidatorHeadersAreDiscarded` *(Review Focus #2)*: `ETag` with `\r\n` or length 513 is ignored (stored as `null`, not echoed on next request).
- `isStaleRespectsCooldownAndBackwardClockJump` *(Review Focus #3)*: after `refresh()` at `time = 10_000L`, `isStale(30.seconds)` is `false` at `10_000L` and `39_999L`, `true` at `40_000L`, and `true` when clock jumps back to `9_000L`.
- `cachedCatalogAndIsStaleDoNotBlockWhileRefreshIsInFlight`: hold a `CompletableDeferred` inside `MockEngine` during `refresh()`, assert `cachedCatalog()` and `isStale(30.seconds)` complete immediately while `refresh()` is still suspended.
- Update `searchMatchesNameDescriptionIdAndSourceWhileExcludingIconUrlAndPreservingOrder` to also test `PluginMarketplaceEntryV1.matchesQuery(query)` (keeping existing `PluginMarketplaceStateV1` coverage until Task 6).

In `PluginMarketplacePagingTest.kt`, add tests covering:
- `remoteMediatorLaunchesInitialRefreshAndEndsPaginationOnAppendAndPrepend`: `initialize() == InitializeAction.LAUNCH_INITIAL_REFRESH`; `LoadType.APPEND` and `LoadType.PREPEND` return `MediatorResult.Success(endOfPaginationReached = true)` without network requests.
- `remoteMediatorAbsorbsRefreshFailureWhenNonEmptyCacheExistsButErrorsWhenCacheEmptyOrEmptyList` *(Review Focus #4)*:
  - Empty disk cache + HTTP 500 -> `MediatorResult.Error`.
  - Cached empty catalog (`plugins = []`) + HTTP 500 -> `MediatorResult.Error`.
  - Cached non-empty catalog + HTTP 500 -> `MediatorResult.Success(endOfPaginationReached = true)` and cached entries intact.
- `pagingSourceReadsCachedCatalogAndInvalidatesWithoutRaceWhenCatalogChanges`:
  - `PagingSource` created while cache empty returns empty `LoadResult.Page(emptyList(), null, null)` and registers invalidation callback.
  - `marketplace.refresh()` updates cache -> `PagingSource.invalid == true`.
  - Pre-invalidated race: `marketplace.refresh()` bumps `catalogRevision` before observer collector runs -> `PagingSource` still invalidates promptly.
  - `PagingSource.invalidate()` cancels its observer job cleanly.

- [ ] **Step 2: Run `:feature:plugin:jvmTest` to verify new tests fail**

Run: `./gradlew :feature:plugin:jvmTest --tests "*PluginMarketplaceTest" --tests "*PluginMarketplacePagingTest"`
Expected: FAIL (missing `refresh()`, `catalogRevision`, `isStale()`, `matchesQuery()`, `PluginMarketplacePagingSource`, `PluginMarketplaceRemoteMediator`).

- [ ] **Step 3: Expose `PagingItems.refreshSuspend()` in `shared`**

In `shared/src/commonMain/kotlin/dev/dimension/flare/common/PagingItems.kt:118`, change `internal suspend fun refreshSuspend(): Unit` to `public suspend fun refreshSuspend(): Unit`.

- [ ] **Step 4: Implement dual-lock `PluginMarketplace` with conditional HTTP and revision tracking**

In `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplace.kt`:
- Add `public fun matchesQuery(query: String): Boolean` on `PluginMarketplaceEntryV1` (blank trimmed query returns `true`; otherwise matches `name`, `description`, `id`, `searchableSource` with `ignoreCase = true`). Update `PluginMarketplaceStateV1.search` to delegate to it (temporary until Task 6 removes `PluginMarketplaceStateV1`).
- Split `mutex` into `private val cacheMutex = Mutex()` and `private val refreshMutex = Mutex()`.
- Extend `CachedCatalog` with `val etag: String? = null, val lastModified: String? = null`.
- Add `private val mutableCatalogRevision = MutableStateFlow(0L)` and `internal val catalogRevision: StateFlow<Long> = mutableCatalogRevision.asStateFlow()`.
- Implement `internal suspend fun isStale(minInterval: Duration): Boolean` under `cacheMutex`.
- Implement `public suspend fun refresh(): PluginMarketplaceCatalogV1` per Spec §5.1:
  - Acquire `refreshMutex`; snapshot `previous = cacheMutex.withLock { readCache() }`.
  - Perform `requestCatalog(previous?.etag, previous?.lastModified)` outside `cacheMutex` (20s timeout, `followRedirects = false`, send `If-None-Match`/`If-Modified-Since` only when `previous != null`, handle `304` and `200`, reject other statuses and oversized responses, sanitize returned `ETag`/`Last-Modified` to `<= 512` chars without ISO control chars).
  - Re-acquire `cacheMutex`:
    - On `NotModified`: require `current = readCache()` non-null, update `fetchedAt = now()` and validators, rewrite disk only if validators changed, do not increment `catalogRevision`.
    - On `Updated`: decode & validate outside or before writing, write atomically inside `cacheMutex`, update `cached`, increment `mutableCatalogRevision` only if `current == null || catalog != current.catalog`.
- Keep temporary `public suspend fun load(forceRefresh: Boolean = false): PluginMarketplaceCatalogV1 = refresh()` until Task 6 deletes it.

- [ ] **Step 5: Implement `PluginMarketplacePaging.kt`**

Create `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplacePaging.kt`:
- `internal val marketplacePagingConfig = PagingConfig(pageSize = 50, prefetchDistance = 1, enablePlaceholders = false, initialLoadSize = 50)`
- `internal class PluginMarketplacePagingSource(private val marketplace: PluginMarketplace, scope: CoroutineScope, private val dispatcher: CoroutineDispatcher = PlatformDispatchers.IO) : PagingSource<Int, PluginMarketplaceEntryV1>()`:
  - Synchronously capture `val baseline = marketplace.catalogRevision.value` in `init`.
  - Launch observer on `scope`: `marketplace.catalogRevision.first { it != baseline }; invalidate()`.
  - Cancel observer in `registerInvalidatedCallback`.
  - `load(params)`: `withContext(dispatcher)` read `marketplace.cachedCatalog()?.plugins.orEmpty()`, return `LoadResult.Page(data, prevKey = null, nextKey = null)`; rethrow `CancellationException`, wrap `Exception` in `LoadResult.Error`.
  - `getRefreshKey(state) = null`.
- `@OptIn(ExperimentalPagingApi::class) internal class PluginMarketplaceRemoteMediator(private val marketplace: PluginMarketplace, private val dispatcher: CoroutineDispatcher = PlatformDispatchers.IO) : RemoteMediator<Int, PluginMarketplaceEntryV1>()`:
  - `override suspend fun initialize(): InitializeAction = InitializeAction.LAUNCH_INITIAL_REFRESH`
  - `override suspend fun load(loadType, state)`:
    - `PREPEND`/`APPEND` -> `MediatorResult.Success(endOfPaginationReached = true)`
    - `REFRESH` -> `withContext(dispatcher)` run `tryRun { marketplace.refresh() }`: on success return `MediatorResult.Success(endOfPaginationReached = true)`; on failure rethrow if `error is CancellationException || error !is Exception`; otherwise if `marketplace.cachedCatalog()?.plugins?.isNotEmpty() == true` return `MediatorResult.Success(endOfPaginationReached = true)` else `MediatorResult.Error(error)`.

- [ ] **Step 6: Run tests and verify pass**

Run: `./gradlew :feature:plugin:jvmTest --tests "*PluginMarketplaceTest" --tests "*PluginMarketplacePagingTest"`
Expected: PASS (all tests green).

- [ ] **Step 7: Commit**

```bash
git add shared/src/commonMain/kotlin/dev/dimension/flare/common/PagingItems.kt \
  feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplace.kt \
  feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplacePaging.kt \
  feature/plugin/src/jvmTest/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplaceTest.kt \
  feature/plugin/src/jvmTest/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplacePagingTest.kt
git commit -m "feat(plugin): add conditional refresh, PagingSource, and RemoteMediator for marketplace"
```

---

### Task 2: `PluginMarketplacePresenter` (Molecule `PresenterBase`) & Install Delegation

**Files:**
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/management/PluginManagementPresenterV1.kt:261-285`
- Create: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/management/PluginMarketplacePresenter.kt`
- Create: `feature/plugin/src/jvmTest/kotlin/dev/dimension/flare/feature/plugin/management/PluginMarketplacePresenterTest.kt`

**Interfaces:**
- Consumes: Task 1's `PluginMarketplace` (`refresh`, `cachedCatalog`, `isStale`, `icon`, `catalogRevision`), `marketplacePagingConfig`, `PluginMarketplacePagingSource`, `PluginMarketplaceRemoteMediator`, `PagingItems.refreshSuspend()`, `PluginManagementPresenterV1`.
- Produces:
  - `public suspend fun PluginManagementPresenterV1.inspectMarketplace(entry: PluginMarketplaceEntryV1)`
  - `public class PluginMarketplacePresenter : PresenterBase<PluginMarketplacePresenter.State>` with public no-arg constructor and `@HiddenFromObjC` parameterized constructor.
  - `@Immutable public interface PluginMarketplacePresenter.State` matching Spec §5.3 (`items`, `isRefreshing`, `query`, `busy`, `error`, `pendingInstall`, `needsRepositoryDownloadConfirmation`, `canInstall`, `isInstalled`, `isManaged`, `setQuery`, `refresh`, `refreshIfStale`, `refreshSuspend`, `inspectMarketplace`, `confirmInstall`, `cancelInstall`, `confirmRepositoryDownload`, `cancelRepositoryDownload`, `icon`).

- [ ] **Step 1: Write failing tests in `PluginMarketplacePresenterTest.kt`**

Use `StandardTestDispatcher(testScheduler)`, `Dispatchers.setMain(dispatcher)` / `Dispatchers.resetMain()` (required by `PagingItems.collect` which switches to `Dispatchers.Main`), `moleculeFlow`, and `MockEngine` to assert:
1. `emptyCacheInitialLoadTransitionsFromLoadingToSuccess`: starts in `PagingState.Loading`, resolves to `PagingState.Success` with fetched plugins.
2. `emptyCacheInitialFailureShowsErrorAndRetryRecovers`: first request returns 500 -> `PagingState.Error`; flip mock to 200 and invoke `error.onRetry()` -> transitions to `PagingState.Success`.
3. `cachedCatalogShowsImmediatelyWhileAutoRefreshUpdatesList`: seed disk cache with `[pluginA]`, block `MockEngine` on `CompletableDeferred` returning `[pluginA, pluginB]`; assert `PagingState.Success` immediately exposes `pluginA` with `isRefreshing == true`, then release deferred -> exposes `[pluginA, pluginB]` with `isRefreshing == false`.
4. `cachedCatalogFailureSilentlyPreservesListAndOfflineSearchReturnsEmpty`: seed disk cache with `[pluginA]`, mock returns 500 -> stays `PagingState.Success` with `pluginA`; `setQuery("unmatched")` transitions to `PagingState.Empty` (NOT `PagingState.Error`); `setQuery("")` restores `pluginA`.
5. `refreshSuspendCompletesCleanlyOn304WithoutFlicker`: seed cache with ETag, mock returns 304 -> `state.refreshSuspend()` returns normally and retains items.
6. `searchFiltersLocallyWithoutTriggeringNetworkAndRetainsQueryAcrossRefresh` *(Review Focus #5)*: assert request count remains 1 across `setQuery("知")` / `setQuery("missing")` / `setQuery("")`; set `setQuery("推荐")`, update mock entry description to stop matching, call `refreshSuspend()` -> `state.query == "推荐"` and `state.items` becomes `PagingState.Empty`; clear query -> `PagingState.Success`.
7. `refreshIfStaleSkipsWithinCooldownAndRefreshesAfter30Seconds`: advance fake clock by 29s -> `refreshIfStale()` sends no request; advance to 30s -> sends conditional request.
8. `unusedPresenterStartsNoObserversAndClosingDisposesManagementAndPreview`: uncollected `PluginMarketplacePresenter` adds 0 children to `appScope`; collecting starts management observer; inspecting a marketplace plugin creates a staging preview, and cancelling collection cancels observer and discards preview.
9. `installFromMarketplaceUpdatesIsInstalledAndIsManaged`: inspect + confirm install via `PluginMarketplacePresenter.State` -> `state.isInstalled(id) == true` and `state.isManaged(id) == true`.

- [ ] **Step 2: Run test to verify failure**

Run: `./gradlew :feature:plugin:jvmTest --tests "*PluginMarketplacePresenterTest"`
Expected: FAIL (`PluginMarketplacePresenter` does not exist).

- [ ] **Step 3: Add `inspectMarketplace(entry: PluginMarketplaceEntryV1)` to `PluginManagementPresenterV1`**

In `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/management/PluginManagementPresenterV1.kt`:
- Add `public suspend fun inspectMarketplace(entry: PluginMarketplaceEntryV1)` extracting the core logic from existing `inspectMarketplace(pluginId: String)` (guard `preview == null && pendingDownload == null && gitHubInstall == null`, `requireInstallTargetAvailable(entry.id, fromMarketplace = true)`, `clearPreview()`, fetch `github.catalog(entry.repository, forceRefresh = true)`, select version by `entry.commitSha`, call `prepareGitHub(catalog, version, marketplaceEntry = entry)`).
- Have existing `inspectMarketplace(pluginId: String)` look up entry and delegate to `inspectMarketplace(entry)` temporarily until Task 6 removes it.

- [ ] **Step 4: Implement `PluginMarketplacePresenter.kt`**

Create `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/management/PluginMarketplacePresenter.kt` implementing Spec §5.3:
- Public no-arg constructor resolving `PluginSubsystemV1` and `CoroutineScope` via `koinGet()`; `@HiddenFromObjC` parameterized constructor with `operationDispatcher: CoroutineDispatcher = PlatformDispatchers.IO`.
- Inside `body()`:
  - Create `management = remember(...) { PluginManagementPresenterV1(...) }` and dispose via `DisposableEffect(management) { onDispose { management.close() } }`.
  - Collect `managementState by management.state.collectAsState()`.
  - Hold `var query by remember { mutableStateOf("") }` and `queryFlow = remember { snapshotFlow { query } }`.
  - Build `pages = remember(marketplace, scope, operationDispatcher) { Pager(marketplacePagingConfig, remoteMediator = PluginMarketplaceRemoteMediator(marketplace, operationDispatcher), pagingSourceFactory = { PluginMarketplacePagingSource(marketplace, scope, operationDispatcher) }).flow.cachedIn(scope) }`.
  - Build `filteredPages = remember(pages, queryFlow) { combine(pages, queryFlow) { data, q -> val term = q.trim(); if (term.isEmpty()) data else data.filter { it.matchesQuery(term) } } }`.
  - Collect `items = filteredPages.collectAsPagingItems()` and `listState = items.toPagingState()`.
  - Return `@Immutable` `State` implementation:
    - `isRefreshing = listState.isRefreshing`
    - `refresh()` -> `scope.launch { items.refreshSuspend() }`
    - `refreshSuspend()` -> `items.refreshSuspend()`
    - `refreshIfStale()` -> `scope.launch { if (!listState.isRefreshing && !listState.isLoading && marketplace.isStale(WINDOW_REACTIVATE_COOLDOWN)) items.refreshSuspend() }` (`WINDOW_REACTIVATE_COOLDOWN = 30.seconds`)
    - `inspectMarketplace(entry)` -> `management.inspectMarketplace(entry)`
    - `confirmInstall(addDefaultTabs)` / `cancelInstall()` / `confirmRepositoryDownload()` / `cancelRepositoryDownload()` -> delegate to `management`
    - `icon(entry)` -> `withContext(operationDispatcher) { marketplace.icon(entry) }`
    - Mark all throwing `suspend` methods on `State` with `@Throws(Exception::class)`.

- [ ] **Step 5: Run tests to verify pass**

Run: `./gradlew :feature:plugin:jvmTest --tests "*PluginMarketplacePresenterTest"`
Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/management/PluginManagementPresenterV1.kt \
  feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/management/PluginMarketplacePresenter.kt \
  feature/plugin/src/jvmTest/kotlin/dev/dimension/flare/feature/plugin/management/PluginMarketplacePresenterTest.kt
git commit -m "feat(plugin): add Pager-backed PluginMarketplacePresenter"
```

---

### Task 3: Android Marketplace Screen & Android UI Tests

**Files:**
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/settings/AndroidPluginManagementScreen.kt`
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/settings/SettingsSelectEntryBuilder.kt:126-135`
- Modify: `app/src/androidTest/java/dev/dimension/flare/ui/screen/settings/PluginMarketplaceScreenTest.kt`

**Interfaces:**
- Consumes: `PluginMarketplacePresenter`, `PluginMarketplacePresenter.State`, `LazyListScope.itemsIndexed(state: PagingState<T>, ...)` (`dev.dimension.flare.ui.common.itemsIndexed`), `PagingState.isSuccess()`, `producePresenter`.
- Produces: `internal fun AndroidPluginMarketplaceScreen(onBack: () -> Unit)` and updated `internal fun PluginMarketplaceScreen(state: PluginMarketplacePresenter.State, onBack: () -> Unit, onManage: () -> Unit)` / `PluginMarketplaceList`.

- [ ] **Step 1: Update `AndroidPluginManagementScreen.kt` and `SettingsSelectEntryBuilder.kt`**

In `AndroidPluginManagementScreen.kt`:
- Add `AndroidPluginMarketplaceScreen(onBack: () -> Unit)`:
  - Obtain state via `val state by producePresenter("plugin_marketplace") { remember { PluginMarketplacePresenter() }.invoke() }`.
  - Render large-repo confirmation dialog (`state.needsRepositoryDownloadConfirmation`), install review dialog (`state.pendingInstall`), `PluginMarketplaceScreen(state = state, onBack = onBack, onManage = onBack)`, and centered `CircularProgressIndicator` when `state.busy`.
- Refactor `PluginMarketplaceScreen(state: PluginMarketplacePresenter.State, onBack: () -> Unit, onManage: () -> Unit)`:
  - Sync `SearchBar` `TextFieldState` to `state.setQuery(...)` via `LaunchedEffect(query) { snapshotFlow { query.text.toString() }.collect(state::setQuery) }`.
  - Collapse search bar and hide keyboard before calling `scope.launchPresenterAction { state.inspectMarketplace(entry) }`.
- Refactor `PluginMarketplaceList(state: PluginMarketplacePresenter.State, onInstall: (PluginMarketplaceEntryV1) -> Unit, onManage: () -> Unit, modifier: Modifier)`:
  - `RefreshContainer(isRefreshing = state.isRefreshing, onRefresh = state::refresh, ...)`.
  - Community notice card when `state.query.isBlank() && state.items.isSuccess()`.
  - Install error item when `state.error != null`.
  - Replace manual `itemsIndexed(plugins)` / error / empty checks with `itemsIndexed(state = state.items, key = { it.id }, ...)`:
    - `loadingContent`: centered `CircularProgressIndicator` (with `loadingCount = 1`).
    - `errorContent`: `Column` with `plugin_marketplace_failed` + `TextButton(onClick = { (state.items as? PagingState.Error)?.onRetry?.invoke() }) { Text(plugin_retry) }` (`PagingStateExt.itemsIndexed` passes only `Throwable` to `errorContent`).
    - `emptyContent`: `ListEmptyView` distinguishing `state.query.isBlank()` (`plugin_marketplace_empty` + `PuzzlePiece`) vs search (`empty_search_results` + `MagnifyingGlass`).
    - `itemContent`: existing `PluginListRow` with `produceState<String?>(null, entry.icon) { value = state.icon(entry) }`, `ListItemDefaults.segmentedShapes2(index, itemCount)`, `state.isManaged(entry.id)`, `state.isInstalled(entry.id)`, `state.canInstall`.
- Remove the `marketplace: Boolean = false` parameter and branch from `AndroidPluginManagementScreen`.
- In `SettingsSelectEntryBuilder.kt:126-135`, route `Route.Settings.PluginMarketplace` to `AndroidPluginMarketplaceScreen(onBack = onBack)`.

- [ ] **Step 2: Update `PluginMarketplaceScreenTest.kt`**

- Introduce a small fake `PluginMarketplacePresenter.State` backed by `Flow<List<PluginMarketplaceEntryV1>>.collectPagingState()` (plus an error flow helper using `flow { throw IOException("offline") }.collectPagingState()`).
- Update existing tests to drive `PluginMarketplaceScreen` through `PluginMarketplacePresenter.State`:
  - `marketplaceDisplaysTheCatalogAndRoutesInstallAndRepositoryActions`
  - `nativeSearchFiltersNamesAndDescriptionsAndRetainsTheQueryDuringRefresh` (wire `setQuery` to filter the test flow so search + refresh + clear-search assertions stay intact)
  - `localDraftsOfferManagementAndEmptyCacheFailureOffersRetry` (replaces old cached-error banner test: verify local draft shows Manage + Local plugin, empty-cache `PagingState.Error` shows `plugin_marketplace_failed` + Retry invokes `onRetry`, and no `plugin_marketplace_cached` banner is shown on cached list)
  - `duplicateNamesShowDistinctRepositoryLinksAndEmptyCatalogHidesNotice`
  - `managedCatalogAndInstalledScreenShowTheirOwnVersionsAndDates`
  - `incompleteLegacyMetadataDoesNotLeaveSeparators`

- [ ] **Step 3: Build Android app and androidTest APK + ktlintCheck**

Run: `./gradlew :app:compileDebugKotlin :app:compileDebugAndroidTestKotlin :app:ktlintCheck`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 4: Commit**

```bash
git add app/src/main/java/dev/dimension/flare/ui/screen/settings/AndroidPluginManagementScreen.kt \
  app/src/main/java/dev/dimension/flare/ui/screen/settings/SettingsSelectEntryBuilder.kt \
  app/src/androidTest/java/dev/dimension/flare/ui/screen/settings/PluginMarketplaceScreenTest.kt
git commit -m "refactor(android): migrate plugin marketplace screen to Pager presenter"
```

---

### Task 4: Desktop Marketplace Screen & Desktop UI Tests

**Files:**
- Modify: `desktopApp/src/main/kotlin/dev/dimension/flare/ui/screen/settings/DesktopPluginManagementScreen.kt`
- Modify: `desktopApp/src/main/kotlin/dev/dimension/flare/ui/route/Router.kt:834-836`
- Modify: `desktopApp/src/test/kotlin/dev/dimension/flare/ui/screen/settings/DesktopPluginManagementScreenTest.kt`

**Interfaces:**
- Consumes: `PluginMarketplacePresenter`, `PluginMarketplacePresenter.State`, `LazyListScope.items(state: PagingState<T>, ...)` (`dev.dimension.flare.ui.common.items`), `PagingState.isSuccess()`, `PagingState.isLoading`, `producePresenter`.
- Produces: `internal fun DesktopPluginMarketplaceScreen(onBack: () -> Unit, presenterFactory: () -> PluginMarketplacePresenter = { PluginMarketplacePresenter() })` and updated `DesktopPluginMarketplaceContent` / `PluginMarketplaceList`.

- [ ] **Step 1: Update `DesktopPluginManagementScreen.kt` and `Router.kt`**

In `DesktopPluginManagementScreen.kt`:
- Add `DesktopPluginMarketplaceScreen(onBack: () -> Unit, presenterFactory: () -> PluginMarketplacePresenter = { PluginMarketplacePresenter() })`:
  - Obtain state via `val state by producePresenter("plugin_marketplace") { remember(presenterFactory) { presenterFactory() }.invoke() }`.
  - Render `DesktopPluginMarketplaceContent(state = state, onBack = onBack)`.
- Add `DesktopPluginMarketplaceContent(state: PluginMarketplacePresenter.State, onBack: () -> Unit)`:
  - Large-repo confirmation `ContentDialog` (`state.needsRepositoryDownloadConfirmation`), `PluginInstallReviewDialog` (`state.pendingInstall`), top bar with back button, `plugin_marketplace` title, and refresh `SubtleButton` (`onClick = state::refresh`, `disabled = state.isRefreshing || state.items.isLoading`).
  - Search `TextField` synced via `LaunchedEffect(marketplaceSearch) { snapshotFlow { marketplaceSearch.text.toString() }.collect(state::setQuery) }`.
  - `PluginMarketplaceList(state = state, onInstall = { entry -> scope.launchPresenterAction { state.inspectMarketplace(entry) } }, onManage = onBack, modifier = Modifier.weight(1f))`.
  - Centered `ProgressRing` when `state.busy`.
- Refactor `PluginMarketplaceList(state: PluginMarketplacePresenter.State, onInstall: (PluginMarketplaceEntryV1) -> Unit, onManage: () -> Unit, modifier: Modifier)`:
  - Community notice `InfoBar` when `state.query.isBlank() && state.items.isSuccess()`.
  - Install error `ErrorInfoBar` when `state.error != null`.
  - Use `items(state = state.items, key = { it.id }, ...)`:
    - `loadingContent`: `ProgressRing` centered (with `loadingCount = 1`).
    - `errorContent`: `InfoBar(title = { Text(plugin_marketplace_failed) }, severity = InfoBarSeverity.Warning, action = { Button(onClick = { (state.items as? PagingState.Error)?.onRetry?.invoke() }) { Text(plugin_retry) } })` (`PagingStateExt.items` passes only `Throwable`).
    - `emptyContent`: `ListEmptyView` distinguishing `state.query.isBlank()` (`plugin_marketplace_empty`) vs search (`search_empty`).
    - `itemContent`: existing `PluginListCard` with `produceState<String?>(null, entry.icon) { value = state.icon(entry) }`.
  - Top `ProgressBar` when `state.isRefreshing`.
- Remove the `marketplace: Boolean = false` parameter and branch from `DesktopPluginManagementScreen` / `DesktopPluginManagementContent`.
- In `desktopApp/src/main/kotlin/dev/dimension/flare/ui/route/Router.kt:834-836`, route `Route.PluginMarketplace` to `DesktopPluginMarketplaceScreen(onBack = onBack)`.

- [ ] **Step 2: Update `DesktopPluginManagementScreenTest.kt`**

- Update `marketplaceLoadsTheSavedCatalogAndKeepsRepositoryLinksExternal`:
  - Seed disk cache and pass a `presenterFactory` backed by a `MockEngine` `PluginMarketplace` (no real internet access; also verify cache displays immediately and refreshes cleanly!).
  - Switch between `DesktopPluginManagementScreen` and `DesktopPluginMarketplaceScreen`.
- Update `storeAndInstalledShowTheirOwnReleaseAndLocalProvenance` and `marketplaceDisambiguatesDuplicateNamesAndWrapsLongTitlesOnNarrowWindow` to use `DesktopPluginMarketplaceContent` / `PluginMarketplaceList` with `PluginMarketplacePresenter.State` (using `PluginMarketplacePresenter` or `collectPagingState()`).

- [ ] **Step 3: Run Desktop tests and ktlintCheck**

Run: `./gradlew :desktopApp:test --tests "*DesktopPluginManagementScreenTest" :desktopApp:ktlintCheck`
Expected: PASS.

- [ ] **Step 4: Commit**

```bash
git add desktopApp/src/main/kotlin/dev/dimension/flare/ui/screen/settings/DesktopPluginManagementScreen.kt \
  desktopApp/src/main/kotlin/dev/dimension/flare/ui/route/Router.kt \
  desktopApp/src/test/kotlin/dev/dimension/flare/ui/screen/settings/DesktopPluginManagementScreenTest.kt
git commit -m "refactor(desktop): migrate plugin marketplace screen to Pager presenter"
```

---

### Task 5: iOS & macOS Marketplace View (`PluginManagementView.swift`)

**Files:**
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/PluginManagementView.swift:715-1015`

**Interfaces:**
- Consumes: `PluginMarketplacePresenter`, `PluginMarketplacePresenterState` (SKIE-generated Swift interface from `PluginMarketplacePresenter.State`), `PagingView` (`FlareAppleUI`), `KotlinPresenter`, SwiftUI `@Environment(\.controlActiveState)` (macOS).
- Produces: Updated `public struct PluginMarketplaceView` (unchanged `public init(onSelectPluginSettings: (() -> Void)? = nil)`) and decoupled `PluginInstallPresentationModifier`.

- [ ] **Step 1: Decouple `PluginInstallPresentationModifier` from `PluginAppleFacadeV1`**

In `PluginManagementView.swift`:
- Update `PluginInstallPresentationModifier` to accept plain state + async closures:
  - `pendingInstall: PluginInstallReviewV1?`
  - `needsRepositoryDownloadConfirmation: Bool`
  - `busy: Bool`
  - `suppressParentDialogs: Bool`
  - `onConfirmInstall: (Bool) async -> Void`
  - `onCancelInstall: () async -> Void`
  - `onConfirmDownload: () async -> Void`
  - `onCancelDownload: () async -> Void`
- Update `PluginManagementView` call site to pass its `facade` closures.

- [ ] **Step 2: Migrate `PluginMarketplaceView` to `PluginMarketplacePresenter` + `PagingView` + macOS `controlActiveState`**

In `PluginManagementView.swift`:
- Replace `@State private var facade: PluginAppleFacadeV1` and `@State private var presenter: KotlinPresenter<PluginManagementStateV1>` with:
  ```swift
  @State private var presenter = KotlinPresenter(presenter: PluginMarketplacePresenter())
  ```
- Remove `.task { facade.loadMarketplace(forceRefresh: false) }`.
- Sync `.searchable(text: $marketplaceQuery, prompt: Text("plugin_marketplace_search"))` via `.onChange(of: marketplaceQuery) { _, newValue in presenter.state.setQuery(query: newValue) }`.
- Update `.refreshable { try? await presenter.state.refreshSuspend() }`.
- On macOS (`#if os(macOS)`):
  - Add `@Environment(\.controlActiveState) private var controlActiveState` and `.onChange(of: controlActiveState) { _, state in if state == .key { presenter.state.refreshIfStale() } }`.
  - Toolbar refresh button calls `presenter.state.refresh()`, disabled when `presenter.state.isRefreshing || isItemsLoading || presenter.state.busy` (where `isItemsLoading` checks `if case .loading = onEnum(of: presenter.state.items) { true } else { false }`).
  - `marketplaceContent` switches on `onEnum(of: presenter.state.items)`:
    - `.loading`: `ProgressView("plugin_marketplace_loading")` (with operation notice above if `state.error != nil`).
    - `.error(let error)`: `ContentUnavailableView` with `"plugin_marketplace_failed"` and bordered-prominent Retry button calling `_ = error.onRetry()`.
    - `.empty`: if `marketplaceQuery.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty`, `ListEmptyView("plugin_marketplace_empty", icon: .puzzlePiece)`, else `ContentUnavailableView.search(text: ...)`.
    - `.success`: `List { marketplaceSections }` rendering community notice (when `showsMarketplaceCommunityNotice(query: marketplaceQuery, hasPlugins: true)`), install `state.error` notice, and `Section { PagingView(data: presenter.state.items, id: { $0.id }, ...) { entry in PluginMarketplaceRow(...) } }`.
- On iOS (`#else`):
  - `List { marketplaceSections }`:
    - Community notice `Section` when `showsMarketplaceCommunityNotice(query: marketplaceQuery, hasPlugins: isItemsSuccess)` (using `if case .success = onEnum(of: presenter.state.items)`).
    - Install `state.error` `Section` when non-nil.
    - `Section` containing `PagingView(data: presenter.state.items, id: { $0.id }, successContent: { entry in PluginMarketplaceRow(...) }, loadingContent: { UiListPlaceholder() }, errorContent: { _, retry in ... plugin_marketplace_failed + plugin_retry calling retry() }, emptyContent: { ... plugin_marketplace_empty / search_empty_title })`.
- Wire `PluginMarketplaceRow` actions:
  - `installed: state.isInstalled(pluginId: entry.id)`
  - `managed: state.isManaged(pluginId: entry.id)`
  - `canInstall: state.canInstall`
  - `onInstall: { Task { try? await state.inspectMarketplace(entry: entry) } }`
  - `onIcon: { try? await state.icon(entry: entry) }`
- Wire `PluginInstallPresentationModifier` with `presenter.state` properties and closures (`try? await state.confirmInstall(addDefaultTabs: $0)`, etc.).

- [ ] **Step 3: Build Apple Kotlin frameworks & compile/test Swift targets**

Run:
```bash
./gradlew :apple-shared:linkDebugFrameworkMacosArm64 :apple-shared:compileKotlinIosSimulatorArm64 --stacktrace
```
Then if `xcodegen` & Xcode are available locally, generate project and run macOS `PluginMarketplaceViewTests` and build iOS `FlareAppleUI`:
```bash
xcodegen generate --spec appleApp/project.yml
xcodebuild test -project Flare.xcodeproj -scheme Flare-macOS -only-testing:Flare-macOSTests/PluginMarketplaceViewTests
xcodebuild build-for-testing -project Flare.xcodeproj -scheme CI-iOS -destination 'generic/platform=iOS Simulator'
```
Expected: Framework links cleanly with SKIE and Swift compiles / `PluginMarketplaceViewTests` passes.

- [ ] **Step 4: Commit**

```bash
git add appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/PluginManagementView.swift
git commit -m "refactor(apple): migrate PluginMarketplaceView to Pager presenter and macOS key-window refresh"
```

---

### Task 6: Remove Legacy Marketplace APIs & Full Cross-Platform Verification

**Files:**
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplace.kt`
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/management/PluginManagementPresenterV1.kt`
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/management/PluginAppleFacadeV1.kt`
- Modify: `feature/plugin/src/jvmTest/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplaceTest.kt`
- Modify: `feature/plugin/src/jvmTest/kotlin/dev/dimension/flare/feature/plugin/management/PluginManagementPresenterV1Test.kt`
- Modify: `feature/plugin/src/jvmTest/kotlin/dev/dimension/flare/feature/plugin/management/PluginGitHubManagementTest.kt`

**Interfaces:**
- Removes: `PluginMarketplace.load(forceRefresh)`, `PluginMarketplaceStateV1`, `PluginManagementStateV1.marketplace`, `PluginManagementStateV1.canInstallFromMarketplace`, `PluginManagementPresenterV1.{marketplaceJob, loadMarketplace, refreshMarketplace, marketplaceIcon, inspectMarketplace(String)}`, `PluginAppleFacadeV1.{loadMarketplace, refreshMarketplace, inspectMarketplace, marketplaceIcon}`.
- Keeps: `PluginManagementPresenterV1.inspectMarketplace(entry: PluginMarketplaceEntryV1)` and `packageUpdateDate()` reading `marketplace.cachedCatalog()`.

- [ ] **Step 1: Delete legacy marketplace APIs from `PluginMarketplace`, `PluginManagementPresenterV1`, and `PluginAppleFacadeV1`**

- In `PluginMarketplace.kt`: delete `PluginMarketplaceStateV1` and temporary `load(forceRefresh)`.
- In `PluginManagementPresenterV1.kt`: remove `marketplace` and `canInstallFromMarketplace` from `PluginManagementStateV1`; remove `marketplaceJob`, `loadMarketplace()`, `refreshMarketplace()`, `marketplaceIcon()`, and `inspectMarketplace(pluginId: String)`; remove `marketplaceJob?.cancel()` from `close()`.
- In `PluginAppleFacadeV1.kt`: remove `loadMarketplace`, `refreshMarketplace`, `inspectMarketplace`, `marketplaceIcon`.

- [ ] **Step 2: Update `PluginMarketplaceTest`, `PluginManagementPresenterV1Test`, and `PluginGitHubManagementTest`**

- `PluginMarketplaceTest.kt`: remove remaining `PluginMarketplaceStateV1` references (use `matchesQuery()` directly).
- `PluginManagementPresenterV1Test.kt`: remove `marketplaceTimeoutReportsAnErrorWithAndWithoutACachedCatalog` (superseded by Task 2's `PluginMarketplacePresenterTest`).
- `PluginGitHubManagementTest.kt`: migrate marketplace helper and tests to load catalog via `marketplace.refresh()` and call `presenter.inspectMarketplace(entry)` (or `PluginMarketplacePresenter`).

- [ ] **Step 3: Verify no stale references and run full verification suite**

Run:
```bash
rg -n "PluginMarketplaceStateV1|loadMarketplace|refreshMarketplace|canInstallFromMarketplace" feature/ app/ desktopApp/ appleApp/ shared/
```
Expected: 0 matches.

Run:
```bash
./gradlew :shared:jvmTest :feature:plugin:jvmTest :desktopApp:test :app:compileDebugKotlin :app:compileDebugAndroidTestKotlin :feature:plugin:ktlintCheck :shared:ktlintCheck :app:ktlintCheck :desktopApp:ktlintCheck :apple-shared:compileKotlinMacosArm64 :apple-shared:compileKotlinIosSimulatorArm64 --stacktrace
```
And re-run Apple build/tests (macOS `PluginMarketplaceViewTests` + iOS build) if available.
Expected: All tests and ktlint checks PASS.

- [ ] **Step 4: Commit**

```bash
git add feature/plugin/
git commit -m "refactor(plugin): remove legacy marketplace loading state and methods"
```
