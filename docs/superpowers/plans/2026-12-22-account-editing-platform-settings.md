# Account Editing & Platform Settings Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Deliver a runtime capability-driven Account Editing and Platform Account Settings architecture across Android, Desktop, iOS, and macOS supporting Mastodon (incl. Pleroma), Misskey, Bluesky, Nostr (absorbing Relay management), X (XQT), and external JS plugins (`flare.datasource.account-edit/v1`).

**Architecture:** Introduce `DataSourceCapabilitySet.accountSettings: AccountSettingsCapability?` in `:shared` with two decoupled surfaces: (1) synchronous/in-memory `availability` and static `settingEntries` (`AccountSettingEntry.Navigation`) so entry points and offline-safe settings (such as Nostr Relays) render without network calls or plugin JS boot; and (2) `AccountProfileEditor` loading raw remote drafts (`AccountProfileDraft`) with 4 typed core header slots (`banner`, `avatar`, `displayName`, `bio`) plus declarative extra fields (`Text`, `Toggle`, `KeyValueList`, `SingleSelect`) grouped in `AccountEditSection`s. A single `AccountEditPresenter` drives all 4 native UI stacks, while built-in social modules and `feature/plugin` adapt their native APIs or Wire v1 JS contracts into the same capability.

**Tech Stack:** Kotlin Multiplatform (`:shared`, `:social:mastodon`, `:social:misskey`, `:social:bluesky`, `:social:nostr`, `:social:xqt`, `:feature:plugin`, `:apple-shared`), Compose Multiplatform / Material 3 / Fluent (`:compose-ui`, `:app`, `:desktopApp`), SwiftUI + XcodeGen (`appleApp`), Ktor / Ktorfit / Quartz / Ozone, Kotlinx Serialization, SKIE.

**Spec:** `docs/superpowers/specs/2026-12-22-account-editing-platform-settings-design.md`

## Global Constraints

- Client scope: Android (`:app`, `:compose-ui`), Desktop (`:desktopApp`, `:compose-ui`), iOS (`appleApp/ios`, `FlareAppleUI`), macOS (`appleApp/macos`, `FlareAppleUI`), plus shared KMP modules (`:shared`, `:social:*`, `:feature:plugin`, `:apple-shared`). Web UI (`web/`) is out of scope, except `:shared:compileKotlinWasmJs` MUST pass.
- No Room database schema version bump: post-save profile refresh MUST reuse existing `UserHandler.updateUser(...)` / `userById(...)` on `CacheDatabase`.
- `UiStrings` enum entries MUST only be appended at the end of `UiStrings.kt`; never reorder or delete existing entries.
- No per-platform `when (platformId)` UI form branching across the 4 clients; UI renders purely from `AccountEditState` (only navigation dispatchers switch on sealed `AccountSettingDestination`).
- Entry-point visibility MUST NOT trigger network requests or boot a plugin JavaScript engine.
- `social:nostr` targets Android, JVM, and iOS only (not macOS). `PluginSettingsFacadeV1` WebView settings pages exist on Android, iOS, and macOS only (not Compose Desktop or Web).
- `apple-shared` disables `DefaultArgumentInterop`; all public Kotlin presenter state/model types consumed from Swift MUST remain `@Immutable` and avoid relying on Kotlin default arguments from Swift call sites. Internal data-layer interfaces MUST carry `@HiddenFromObjC`.
- Whenever Swift files are added/removed under `appleApp/`, run `cd appleApp && xcodegen generate`.

## Review Focus

- **Nostr relay timeout/unreachable on `loadDraft()`**: Must fail closed with a retryable error (never falling back to read-only `NostrCache` `UiProfile` or `{}` that would wipe third-party kind-0 keys on save), while static `Manage relays` stays immediately clickable. *(Pinned in Task 2 & Task 6)*
- **Errored profile row in Account Management with static settings**: When a Nostr account's profile fails to load (`UiState.Error`, e.g. dead relays) while `platformAvailable == true` and `hasAccountSettings == true`, Account Management menus on all 4 clients must still expose the `Account settings` entry. *(Pinned in Task 2, Task 9, Task 10, Task 11)*
- **Raw source & unknown field preservation**: Mastodon must load `source.note`/`source.fields` (not HTML), X must load `expanded_url` (not `t.co`), Bluesky must preserve unknown record keys (`pinnedPost`, `labels`, `createdAt`) with `swapRecord = cid`, and Nostr must preserve unknown kind-0 JSON keys (`lud06`, custom client fields). *(Pinned in Task 3, Task 5, Task 6, Task 7)*
- **Partial-failure & explicit-null semantics on Misskey and X**: Misskey `POST i/update` must emit only modified keys and write explicit `JsonNull` when clearing nullable fields/media (bypassing `encodeDefaults = false`); X multi-endpoint saves must invoke only changed endpoints and still refresh local `UserHandler` cache when an earlier step succeeded before a later step failed. *(Pinned in Task 2, Task 4, Task 7)*
- **Plugin sandbox, version gate & upgrade rollout**: Zero JS VM boot for entry visibility; `apiVersion >= 2` + `flare.datasource.profile/v1` required; upgrades adding `account-edit/v1` excluded from silent inheritance in `effectiveOperations`; `permissions.mediaNetwork == false` rejects remote `currentUrl` and `supportsUrlInput = true`; `links[].url` permits `#fragment` while forbidding non-HTTPS/credentials. *(Pinned in Task 8)*

---

## File Structure Overview

- **Shared domain & presenter (`:shared`)**:
  - `shared/src/commonMain/kotlin/dev/dimension/flare/data/datasource/microblog/account/AccountSettingsCapability.kt` — capability, editor, availability, setting entries & destinations.
  - `shared/src/commonMain/kotlin/dev/dimension/flare/data/datasource/microblog/account/AccountProfileDraft.kt` — core slots, `ProfileImageChange`, `TextLengthMode`, `AccountEditSection`, `AccountEditField`, `AccountEditFieldValue`, `AccountProfileSubmission`, validation helpers.
  - `shared/src/commonMain/kotlin/dev/dimension/flare/ui/presenter/settings/AccountEditPresenter.kt` — unified presenter, `AccountEditState`, `AccountEditFormState`.
- **Built-in platform adapters**:
  - `social/mastodon/.../MastodonAccountSettings.kt` (+ `AccountResources.kt`, `MastodonService.kt`, `MastodonDataSource.kt`)
  - `social/misskey/.../MisskeyAccountSettings.kt` (+ `MisskeyMeProfile.kt`, `MisskeyService.kt`, `MisskeyDataSource.kt`)
  - `social/bluesky/.../BlueskyAccountSettings.kt` (+ `BlueskyDataSource.kt`)
  - `social/nostr/.../NostrAccountSettings.kt` (+ `NostrRelayClient.kt`, `NostrService.kt`, `NostrDataSource.kt`)
  - `social/xqt/.../XQTAccountSettings.kt` (+ `V11PostApi.kt`, `XQTService.kt`, `XQTDataSource.kt`)
- **Plugin ABI & adapter (`:feature:plugin`)**:
  - `feature/plugin/.../wire/WireAccountEditV1.kt`, `feature/plugin/.../adapter/PluginAccountSettingsV1.kt`, updates to `PluginAbiV1.kt`, `WireCoreV1.kt`, `PluginManifestValidatorV1.kt`, `PluginAccountV1.kt`, `PluginDataSourceV1.kt`, `PluginWireMapperV1.kt`, `PluginPlatform*.kt`, and `feature/plugin/sdk/` docs/schema/types.
- **4 Native UI Clients**:
  - Compose shared: `compose-ui/.../ProfileHeader.kt`, `TabIcon.kt`, Compose string resources (`values/strings.xml`, `values-zh-rCN/strings.xml`).
  - Android (`:app`): `Route.kt`, `SettingsSelectEntryBuilder.kt`, `ProfileEntryBuilder.kt`, `ProfileScreen.kt`, `AccountsScreen.kt`, `EditTabDialog.kt`, `AccountEditScreen.kt`.
  - Desktop (`:desktopApp`): `Route.kt`, `Router.kt`, `ProfileScreen.kt`, `SettingsScreen.kt`, `EditTabDialog.kt`, `AccountEditScreen.kt`.
  - Apple (`appleApp`): `PresentationMappings.swift`, `Localizable.xcstrings`, `ProfileHeader.swift`, `AccountEditView.swift` (in `FlareAppleUI`), iOS `Route.swift` / `ProfileScreen.swift` / `AccountManagementScreen.swift`, macOS `Route.swift` / `ProfileScreen.swift` / `MacSettingsScreen.swift`.

---

### Task 1: Shared Account Settings & Profile Editing Domain Models, Validation & `UiStrings`

**Files:**
- Create: `shared/src/commonMain/kotlin/dev/dimension/flare/data/datasource/microblog/account/AccountSettingsCapability.kt`
- Create: `shared/src/commonMain/kotlin/dev/dimension/flare/data/datasource/microblog/account/AccountProfileDraft.kt`
- Create: `shared/src/commonMain/kotlin/dev/dimension/flare/data/datasource/microblog/account/AccountEditValidation.kt`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/data/datasource/microblog/DataSourceCapabilitySet.kt`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/ui/model/UiStrings.kt`
- Modify: `compose-ui/src/commonMain/kotlin/dev/dimension/flare/ui/component/TabIcon.kt`
- Modify: `compose-ui/src/commonMain/composeResources/values/strings.xml`
- Modify: `compose-ui/src/commonMain/composeResources/values-zh-rCN/strings.xml`
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/settings/EditTabDialog.kt`
- Modify: `desktopApp/src/main/kotlin/dev/dimension/flare/ui/screen/home/EditTabDialog.kt`
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleCore/PresentationMappings.swift`
- Modify: `appleApp/Shared/FlareAppleResource/Resources/Localizable.xcstrings`
- Test: `shared/src/commonTest/kotlin/dev/dimension/flare/data/datasource/microblog/account/AccountEditValidationTest.kt`

**Interfaces:**
- Consumes: `String.graphemeCount()` (`TextUnicode.kt`), `codePointSequence()` (`de.cketti.codepoints.deluxe`), `UiMedia.Image`, `UiText`, `UiIcon`, `UiStrings`, `FileItem`, `ComposeConfig.Media.Compression`, `MicroBlogKey`
- Produces:
  - `DataSourceCapabilitySet.accountSettings: AccountSettingsCapability? = null`
  - `@HiddenFromObjC public interface AccountSettingsDataSource { public val accountSettingsCapability: AccountSettingsCapability }`
  - `public data class AccountSettingsAvailability(val canEditProfile: Boolean = false, val hasAccountSettings: Boolean = false) { val isAvailable: Boolean }`
  - `@HiddenFromObjC public interface AccountSettingsCapability { val availability: Flow<AccountSettingsAvailability>; val settingEntries: Flow<ImmutableList<AccountSettingEntry>>; val profileEditor: AccountProfileEditor? }`
  - `@HiddenFromObjC public interface AccountProfileEditor { suspend fun loadDraft(): AccountProfileDraft; suspend fun saveProfile(draft: AccountProfileDraft, submission: AccountProfileSubmission) }`
  - `public enum class TextLengthMode { CodePoints, Graphemes, Utf16Chars }` + `public fun String.countTextLength(mode: TextLengthMode): Int`
  - `ProfileImageSlot`, `ProfileTextSlot`, `ProfileImageChange`, `AccountEditSection`, `AccountEditField` (`Text`, `Toggle`, `KeyValueList`, `SingleSelect`), `AccountProfileDraft`, `AccountEditFieldValue`, `AccountProfileSubmission`, `AccountSettingEntry.Navigation`, `AccountSettingDestination` (`NostrRelays`, `PluginSettingsPage`, `ExternalUrl`)
  - `AccountEditValidation`: `validateDateYyyyMmDd(value: String): Boolean`, `validateHttpUrl(value: String): Boolean`, `validateTextSlot(slot: ProfileTextSlot, value: String): AccountEditValidationError?`, `validateField(field: AccountEditField, value: AccountEditFieldValue): AccountEditValidationError?`
  - Appended `UiStrings` entries: `AccountEditTitle`, `AccountSettingsTitle`, `AccountEditProfile`, `AccountEditSave`, `AccountEditDiscardTitle`, `AccountEditDiscardMessage`, `AccountEditDiscardConfirm`, `AccountEditDisplayName`, `AccountEditBio`, `AccountEditAvatar`, `AccountEditBanner`, `AccountEditChooseImage`, `AccountEditEnterImageUrl`, `AccountEditRemoveImage`, `AccountEditSectionProfileInfo`, `AccountEditSectionProfileFields`, `AccountEditSectionIdentityLinks`, `AccountEditSectionAccountOptions`, `AccountEditSectionPostingDefaults`, `AccountEditSectionPrivacy`, `AccountEditSectionAccountSettings`, `AccountEditFieldLocation`, `AccountEditFieldWebsite`, `AccountEditFieldBirthday`, `AccountEditFieldName`, `AccountEditFieldNip05`, `AccountEditFieldLud16`, `AccountEditFieldPronouns`, `AccountEditFieldLocked`, `AccountEditFieldBot`, `AccountEditFieldCat`, `AccountEditFieldDiscoverable`, `AccountEditFieldExplorable`, `AccountEditFieldHideOnlineStatus`, `AccountEditFieldAlwaysMarkNsfw`, `AccountEditFieldDefaultPrivacy`, `AccountEditFieldDefaultSensitive`, `AccountEditFieldProtected`, `AccountEditFieldCustomFields`, `AccountEditFieldKeyPlaceholder`, `AccountEditFieldValuePlaceholder`, `AccountEditAddField`, `AccountEditPrivacyPublic`, `AccountEditPrivacyUnlisted`, `AccountEditPrivacyPrivate`, `NostrManageRelays`, `AccountEditErrorTooLong`, `AccountEditErrorBlank`, `AccountEditErrorInvalidUrl`, `AccountEditErrorInvalidDate`

- [ ] **Step 1: Write failing unit tests in `AccountEditValidationTest.kt`**

```kotlin
class AccountEditValidationTest {
    @Test fun countsLengthAcrossAllThreeModes() {
        val familyEmoji = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67" // 1 grapheme, 5 code points, 8 UTF-16 chars
        assertEquals(1, familyEmoji.countTextLength(TextLengthMode.Graphemes))
        assertEquals(5, familyEmoji.countTextLength(TextLengthMode.CodePoints))
        assertEquals(8, familyEmoji.countTextLength(TextLengthMode.Utf16Chars))
    }

    @Test fun validatesBlankAndMaxLengthOnTextSlots() {
        val required = ProfileTextSlot(value = "Alice", maxLength = 5, allowBlank = false)
        assertEquals(AccountEditValidationError.Required, AccountEditValidation.validateTextSlot(required, "   "))
        assertEquals(AccountEditValidationError.TooLong(5), AccountEditValidation.validateTextSlot(required, "123456"))
        assertNull(AccountEditValidation.validateTextSlot(required, "12345"))
    }

    @Test fun validatesDatesAndHttpUrlsAndAllowsBlank() {
        assertTrue(AccountEditValidation.validateDateYyyyMmDd(""))
        assertTrue(AccountEditValidation.validateDateYyyyMmDd("2000-02-29"))
        assertFalse(AccountEditValidation.validateDateYyyyMmDd("2001-02-29"))
        assertFalse(AccountEditValidation.validateDateYyyyMmDd("2000-13-01"))
        assertFalse(AccountEditValidation.validateDateYyyyMmDd("2000/01/01"))

        assertTrue(AccountEditValidation.validateHttpUrl(""))
        assertTrue(AccountEditValidation.validateHttpUrl("https://example.com/a#b"))
        assertTrue(AccountEditValidation.validateHttpUrl("http://example.com"))
        assertFalse(AccountEditValidation.validateHttpUrl("javascript:alert(1)"))
        assertFalse(AccountEditValidation.validateHttpUrl("not a url"))
    }

    @Test fun validatesKeyValueListItemLimitsAndLengths() {
        val field = AccountEditField.KeyValueList(
            id = "fields",
            label = UiStrings.AccountEditFieldCustomFields.asText(),
            items = persistentListOf(),
            maxItems = 2,
            maxKeyLength = 3,
            maxValueLength = 4,
        )
        assertEquals(
            AccountEditValidationError.TooLong(3),
            AccountEditValidation.validateField(
                field,
                AccountEditFieldValue.KeyValueList(listOf(AccountEditField.KeyValueList.Entry("1234", "ok"))),
            ),
        )
        assertNull(
            AccountEditValidation.validateField(
                field,
                AccountEditFieldValue.KeyValueList(listOf(AccountEditField.KeyValueList.Entry("k1", "v1"))),
            ),
        )
    }

    @Test fun legacyCapabilitySetMapsAccountSettingsDataSource() {
        val capability = object : AccountSettingsCapability {
            override val availability = flowOf(AccountSettingsAvailability(canEditProfile = true, hasAccountSettings = true))
        }
        val supported: MicroblogDataSource = FakeAccountSettingsDataSource(capability)
        val unsupported: MicroblogDataSource = UnavailableMicroblogDataSource
        assertSame(capability, supported.capabilities.accountSettings)
        assertNull(unsupported.capabilities.accountSettings)
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :shared:jvmTest --tests "dev.dimension.flare.data.datasource.microblog.account.AccountEditValidationTest"`
Expected: FAIL with unresolved symbols (`AccountEditValidation`, `TextLengthMode`, etc.).

- [ ] **Step 3: Implement domain models, validation helpers, `DataSourceCapabilitySet` wiring, and `UiStrings` mappings**

- Create `AccountSettingsCapability.kt`, `AccountProfileDraft.kt`, and `AccountEditValidation.kt` with the exact signatures in **Interfaces** above.
- Wire `accountSettings: AccountSettingsCapability? = null` into `DataSourceCapabilitySet` and `legacyCapabilitySet()`.
- Append the new `UiStrings` enum constants at the **end** of `UiStrings.kt`.
- Add exhaustive mappings in `TabIcon.kt`, Android `EditTabDialog.kt` (exclude non-tab strings from picker), Desktop `EditTabDialog.kt` (exclude non-tab strings from picker), Compose `strings.xml` + `values-zh-rCN/strings.xml`, Apple `PresentationMappings.swift`, and `appleApp/Shared/FlareAppleResource/Resources/Localizable.xcstrings` (en + zh-Hans).

- [ ] **Step 4: Run verification tests**

Run: `./gradlew :shared:jvmTest --tests "dev.dimension.flare.data.datasource.microblog.account.AccountEditValidationTest" :shared:compileKotlinWasmJs :compose-ui:jvmTest`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add shared/ compose-ui/ app/src/main/java/dev/dimension/flare/ui/screen/settings/EditTabDialog.kt desktopApp/src/main/kotlin/dev/dimension/flare/ui/screen/home/EditTabDialog.kt appleApp/Shared/FlareAppleCore/
git commit -m "feat(shared): add account editing and platform settings domain models"
```

---

### Task 2: `AccountEditPresenter`, `AccountsPresenter` & `ProfilePresenter` Integration

**Files:**
- Create: `shared/src/commonMain/kotlin/dev/dimension/flare/ui/presenter/settings/AccountEditPresenter.kt`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/ui/presenter/settings/AccountsPresenter.kt`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/ui/presenter/profile/ProfilePresenter.kt`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/ui/model/UiAccount.kt` (mark `supportsRelayManagement` `@Deprecated` until Task 11 removes it cleanly after all 4 clients migrate)
- Test: `shared/src/commonTest/kotlin/dev/dimension/flare/ui/presenter/settings/AccountEditPresenterTest.kt`
- Test: `shared/src/commonTest/kotlin/dev/dimension/flare/ui/presenter/settings/AccountsPresenterSettingsAvailabilityTest.kt`
- Test: `shared/src/commonTest/kotlin/dev/dimension/flare/ui/presenter/profile/ProfilePresenterSettingsAvailabilityTest.kt`

**Interfaces:**
- Consumes: `AccountSettingsCapability`, `AccountProfileEditor`, `AccountProfileDraft`, `AccountEditValidation` (Task 1), `AccountRepository`, `accountServiceFlow`, `accountServiceProvider`
- Produces:
  - `public class AccountEditPresenter(private val accountKey: MicroBlogKey) : PresenterBase<AccountEditState>()`
  - `@Immutable public interface AccountEditState` with: `account: UiState<UiAccount>`, `availability: AccountSettingsAvailability`, `settingEntries: ImmutableList<AccountSettingEntry>`, `profileDraftState: UiState<AccountEditFormState>?`, `hasUnsavedChanges: Boolean`, `canSave: Boolean`, `isSaving: Boolean`, `saveError: UiText?`, `saveSucceeded: Boolean`, plus actions `retryLoad()`, `updateDisplayName(String)`, `updateBio(String)`, `setAvatarFile(FileItem)`, `setAvatarUrl(String)`, `removeAvatar()`, `resetAvatar()`, `setBannerFile(FileItem)`, `setBannerUrl(String)`, `removeBanner()`, `resetBanner()`, `updateTextField(String, String)`, `updateToggleField(String, Boolean)`, `updateKeyValueItem(String, Int, String, String)`, `addKeyValueItem(String)`, `removeKeyValueItem(String, Int)`, `updateSingleSelectField(String, String?)`, `clearSaveError()`, `save()`.
  - `@Immutable public data class AccountEditFormState(val banner: EditableImageState?, val avatar: EditableImageState?, val displayName: EditableTextState?, val bio: EditableTextState?, val sections: ImmutableList<EditableSectionState>)` (all validation errors and current length counts computed synchronously in `shared` so 4 native UIs render zero validation logic).
  - `AccountsState.AccountItem.accountSettingsAvailability: AccountSettingsAvailability`
  - `ProfileState.accountSettingsAvailability: AccountSettingsAvailability`

- [ ] **Step 1: Write failing tests for `AccountEditPresenter`, `AccountsPresenter`, and `ProfilePresenter`**

In `AccountEditPresenterTest.kt` (driving `AccountEditPresenter` / its pure state reducer + fake `AccountSettingsCapability`):
- **Settings-only mode (`canEditProfile = false, hasAccountSettings = true`)**: `profileDraftState == null`, `profileEditor.loadDraft()` is NEVER called, `settingEntries` immediately exposes `NostrRelays(accountKey)`, `canSave == false`.
- **Fail-closed draft load with live static settings (Review Focus #1)**: When `profileEditor.loadDraft()` throws (e.g. Nostr relay timeout), `profileDraftState` is `UiState.Error`, `settingEntries` STILL immediately exposes static `NostrRelays(accountKey)`, and `retryLoad()` re-invokes `loadDraft()`.
- **Dirty tracking & validation**: Modifying displayName/bio/fields/toggles/keyValue/singleSelect/images sets `hasUnsavedChanges = true`; reverting back to initial draft resets `hasUnsavedChanges = false`; invalid URL, invalid `YYYY-MM-DD` date, blank non-blankable `displayName`, or exceeding `maxLength` sets field-level `error` and forces `canSave = false`.
- **Image state transitions**: `setAvatarFile` -> `Upload`, `setAvatarUrl` -> `SetUrl` (validated), `removeAvatar` -> `Remove`, `resetAvatar` -> `Unchanged`.
- **Save failure preserves edits (Review Focus #4)**: When `saveProfile()` throws, `isSaving` returns to `false`, `saveError` is populated, `saveSucceeded` remains `false`, AND all edited form values remain intact for retry.
- **Save success**: When `saveProfile()` succeeds, `saveSucceeded` becomes `true`, `hasUnsavedChanges` becomes `false`, and `saveProfile` received the exact initial `draft` and `AccountProfileSubmission`.

In `AccountsPresenterSettingsAvailabilityTest.kt`:
- **Review Focus #2**: When an account's `profile` flow emits `UiState.Error` while `platformAvailable == true` and `accountSettings.availability` emits `hasAccountSettings = true`, `AccountItem.accountSettingsAvailability.hasAccountSettings` is STILL `true` (so menus remain usable to fix broken relays).
- For accounts without `accountSettings`, `accountSettingsAvailability.isAvailable == false`.

In `ProfilePresenterSettingsAvailabilityTest.kt`:
- `ProfileState.accountSettingsAvailability` reflects the account's capability when `isMe == true`, and is always `AccountSettingsAvailability(false, false)` when viewing another user (`isMe == false`).

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :shared:jvmTest --tests "dev.dimension.flare.ui.presenter.settings.AccountEditPresenterTest" --tests "dev.dimension.flare.ui.presenter.settings.AccountsPresenterSettingsAvailabilityTest" --tests "dev.dimension.flare.ui.presenter.profile.ProfilePresenterSettingsAvailabilityTest"`
Expected: FAIL

- [ ] **Step 3: Implement `AccountEditPresenter` and update `AccountsPresenter` & `ProfilePresenter`**

- Implement `AccountEditPresenter.kt` with a clean internal pure state-holder/reducer for `AccountEditFormState` (making every transition unit-testable without flakiness) and coroutine `save()`/`loadDraft()` lifecycle tied to `accountKey`.
- Merge static `capability.settingEntries` + loaded `draft.dynamicSettingEntries` deduplicated by `id` (static entries first).
- Update `AccountsPresenter.kt`: combine `profileFlow` with `service.capabilities.accountSettings?.availability ?: flowOf(AccountSettingsAvailability())`, ensuring errors on `profileFlow` do NOT swallow `accountSettingsAvailability`.
- Update `ProfilePresenter.kt`: collect `currentService.capabilities.accountSettings?.availability` when `isMeBool && currentService !== UnavailableMicroblogDataSource` and pass into `ProfileState`.
- Annotate `UiAccount.supportsRelayManagement` with `@Deprecated("Use AccountsState.AccountItem.accountSettingsAvailability")` (will be deleted in Task 11).

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :shared:jvmTest --tests "dev.dimension.flare.ui.presenter.settings.AccountEditPresenterTest" --tests "dev.dimension.flare.ui.presenter.settings.AccountsPresenterSettingsAvailabilityTest" --tests "dev.dimension.flare.ui.presenter.profile.ProfilePresenterSettingsAvailabilityTest" :shared:compileKotlinWasmJs`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add shared/
git commit -m "feat(shared): add AccountEditPresenter and expose accountSettingsAvailability in Accounts and Profile presenters"
```

---

### Task 3: Mastodon & Pleroma Account Profile Editor (`:social:mastodon`)

**Files:**
- Modify: `social/mastodon/src/commonMain/kotlin/dev/dimension/flare/data/network/mastodon/api/AccountResources.kt`
- Modify: `social/mastodon/src/commonMain/kotlin/dev/dimension/flare/data/network/mastodon/MastodonService.kt`
- Modify: `social/mastodon/src/commonMain/kotlin/dev/dimension/flare/data/network/mastodon/api/model/Source.kt` (parse `fields` cleanly as `List<Field>?` or raw JSON helper)
- Create: `social/mastodon/src/commonMain/kotlin/dev/dimension/flare/data/datasource/mastodon/MastodonAccountSettings.kt`
- Modify: `social/mastodon/src/commonMain/kotlin/dev/dimension/flare/data/datasource/mastodon/MastodonDataSource.kt`
- Test: `social/mastodon/src/commonTest/kotlin/dev/dimension/flare/data/datasource/mastodon/MastodonAccountProfileEditorTest.kt`

**Interfaces:**
- Consumes: `AccountSettingsDataSource`, `AccountSettingsCapability`, `AccountProfileEditor`, `AccountProfileDraft`, `AccountProfileSubmission`, `ImageCompressor`, `UserHandler.updateUser` (Task 1)
- Produces:
  - `AccountResources`: `@GET("api/v1/accounts/verify_credentials") suspend fun verifyCredentials(): Account`, `@PATCH("api/v1/accounts/update_credentials") suspend fun updateCredentials(@Body body: MultiPartFormDataContent): Account`, `@DELETE("api/v1/profile/avatar") suspend fun deleteAvatar(): Account`, `@DELETE("api/v1/profile/header") suspend fun deleteHeader(): Account`
  - `MastodonDataSource : AccountSettingsDataSource` (inherited by `PleromaDataSource`)

- [ ] **Step 1: Write failing unit tests in `MastodonAccountProfileEditorTest.kt`**

Verify against mock `HttpClient` / Ktor `MockEngine`:
- **Raw source loading (Review Focus #3)**: `verify_credentials` returns `note = "<p>Hello &amp; <a href=\"https://a.com\">link</a></p>"`, `source.note = "Hello & https://a.com"`, `fields = [Field("Web", "<a href=\"...\">a.com</a>")]`, `source.fields = [Field("Web", "https://a.com")]`. Assert `loadDraft().bio.value == "Hello & https://a.com"` and `fields` item value is `"https://a.com"` (never HTML). Also test fallback when `source.fields == null` (strips HTML from `account.fields`).
- **Draft schema**: `displayName` max 30 CodePoints, `bio` max 500 CodePoints, `avatar`/`banner` `supportsUpload = true, canRemove = true, supportsUrlInput = false`, `KeyValueList("fields", maxItems = 4, maxKeyLength = 255, maxValueLength = 255)`, toggles `locked`/`bot`/`discoverable`, `SingleSelect("default_privacy")` (`public`/`unlisted`/`private`), `Toggle("default_sensitive")`.
- **Multipart PATCH submission**: Verifies `PATCH api/v1/accounts/update_credentials` sends `display_name`, `note`, `locked`, `bot`, `discoverable`, `source[privacy]`, `source[sensitive]`, `fields_attributes[0][name]` / `[0][value]`, and attaches `avatar`/`header` file parts only when `ProfileImageChange.Upload` is set; calls `onProfileUpdated(UiProfile)` with rendered response account.
- **Avatar/Header delete + 404/405 fallback (Pleroma & Mastodon <4.2)**: When `avatar = Remove`, calls `DELETE api/v1/profile/avatar`; if server responds `404` or `405`, falls back to including empty `avatar=""` form part in `PATCH update_credentials`.

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :social:mastodon:jvmTest --tests "dev.dimension.flare.data.datasource.mastodon.MastodonAccountProfileEditorTest"`
Expected: FAIL

- [ ] **Step 3: Implement Mastodon/Pleroma network endpoints and `MastodonAccountSettings`**

- Add `verifyCredentials()`, `updateCredentials(...)`, `deleteAvatar()`, `deleteHeader()` to `AccountResources.kt` and multipart helper in `MastodonService.kt`.
- Implement `MastodonAccountSettingsCapability` & `MastodonAccountProfileEditor` in `MastodonAccountSettings.kt`, compressing uploads via `ImageCompressor` (avatar ≤ 2 MiB / 1024×1024; banner ≤ 2 MiB / 2048×1024) and calling `userHandler.updateUser(updated.render(accountKey))` on save.
- Implement `AccountSettingsDataSource` on `MastodonDataSource` (automatically inherited by `PleromaDataSource`).

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :social:mastodon:jvmTest`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add social/mastodon/
git commit -m "feat(mastodon): implement account profile editing for Mastodon and Pleroma"
```

---

### Task 4: Misskey Account Profile Editor (`:social:misskey`)

**Files:**
- Create: `social/misskey/src/commonMain/kotlin/dev/dimension/flare/data/network/misskey/api/model/MisskeyMeProfile.kt`
- Modify: `social/misskey/src/commonMain/kotlin/dev/dimension/flare/data/network/misskey/api/AccountApi.kt` (add lightweight `iMe` returning `MisskeyMeProfile` and `iUpdateRaw` accepting `JsonObject` returning `MisskeyMeProfile`)
- Create: `social/misskey/src/commonMain/kotlin/dev/dimension/flare/data/datasource/misskey/MisskeyAccountSettings.kt`
- Modify: `social/misskey/src/commonMain/kotlin/dev/dimension/flare/data/datasource/misskey/MisskeyDataSource.kt`
- Test: `social/misskey/src/commonTest/kotlin/dev/dimension/flare/data/datasource/misskey/MisskeyAccountProfileEditorTest.kt`

**Interfaces:**
- Consumes: `AccountSettingsDataSource`, `AccountSettingsCapability`, `AccountProfileEditor`, `MisskeyService.upload`, `ImageCompressor`, `UserHandler` (Task 1)
- Produces:
  - `MisskeyMeProfile` (all optional fields nullable/defaulted so accounts without `pinnedPage` or `twoFactorBackupCodes` deserialize safely)
  - `MisskeyDataSource : AccountSettingsDataSource`

- [ ] **Step 1: Write failing unit tests in `MisskeyAccountProfileEditorTest.kt`**

Verify against Ktor `MockEngine`:
- **Resilient `POST i` deserialization**: Response omits `pinnedPage`, `twoFactorBackupCodes`, `location`, `birthday`, `avatarId`, `bannerId`; `loadDraft()` succeeds and populates `displayName` (max 50), `bio` (max 500), `location` (max 50), `birthday` (`InputKind.Date`), `KeyValueList("fields", maxItems = 4)`, and 6 toggles (`is_locked`, `is_bot`, `is_cat`, `is_explorable`, `hide_online_status`, `always_mark_nsfw`).
- **Diff-only `JsonObject` & explicit `JsonNull` (Review Focus #4)**:
  - Editing ONLY `displayName` sends ONLY `{"name":"New Name"}` (untouched keys omitted).
  - Clearing `location` to `""` and setting `avatar = Remove` sends `{"location":null,"avatarId":null}` with literal JSON `null` values!
  - Uploading a new `banner` calls `drive/files/create` (`MisskeyService.upload`) and sends `{"bannerId":"<driveFileId>"}`.
- **Cache refresh**: After `POST i/update` succeeds, refreshes own profile into `UserHandler`.

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :social:misskey:jvmTest --tests "dev.dimension.flare.data.datasource.misskey.MisskeyAccountProfileEditorTest"`
Expected: FAIL

- [ ] **Step 3: Implement `MisskeyMeProfile`, raw `i/update`, and `MisskeyAccountSettings`**

- Add `MisskeyMeProfile` DTO + `iMe` / `iUpdateRaw` endpoints to `AccountApi.kt`.
- Implement `MisskeyAccountSettingsCapability` & `MisskeyAccountProfileEditor` in `MisskeyAccountSettings.kt`, storing initial `MisskeyMeProfile` in `draft.opaqueState` for diffing, building `JsonObject` with `put(key, JsonNull)` when clearing nullable fields (`name`, `description`, `location`, `birthday`, `avatarId`, `bannerId`), and refreshing `userHandler.userById(accountKey.id)` via `fetchSource` on success.
- Implement `AccountSettingsDataSource` on `MisskeyDataSource`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :social:misskey:jvmTest`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add social/misskey/
git commit -m "feat(misskey): implement account profile editing with diff-only JSON updates"
```

---

### Task 5: Bluesky Account Profile Editor (`:social:bluesky`)

**Files:**
- Create: `social/bluesky/src/commonMain/kotlin/dev/dimension/flare/data/datasource/bluesky/BlueskyAccountSettings.kt`
- Modify: `social/bluesky/src/commonMain/kotlin/dev/dimension/flare/data/datasource/bluesky/BlueskyDataSource.kt`
- Test: `social/bluesky/src/commonTest/kotlin/dev/dimension/flare/data/datasource/bluesky/BlueskyAccountProfileEditorTest.kt`

**Interfaces:**
- Consumes: `AccountSettingsDataSource`, `AccountSettingsCapability`, `AccountProfileEditor`, `BlueskyService` (`getRecord`, `putRecord`, `uploadBlob`, `getProfile`), `ImageCompressor`, `UserHandler` (Task 1)
- Produces:
  - `BlueskyDataSource : AccountSettingsDataSource`

- [ ] **Step 1: Write failing unit tests in `BlueskyAccountProfileEditorTest.kt`**

Verify against mock `BlueskyApi` / Ktor `MockEngine`:
- **Unknown field preservation & `swapRecord` (Review Focus #3)**: `getRecord("app.bsky.actor.profile", "self")` returns `cid = "bafy-old"` and JSON containing `{"$type":"app.bsky.actor.profile","displayName":"Old","description":"Bio","pinnedPost":{"uri":"at://...","cid":"..."},"labels":{"$type":"com.atproto.label.defs#selfLabels","values":[]},"createdAt":"2024-01-01T00:00:00Z"}`; `getProfile` supplies avatar/banner CDN URLs. Updating `displayName` and uploading a new avatar calls `uploadBlob` and `putRecord` with `swapRecord = "bafy-old"` while preserving `pinnedPost`, `labels`, `createdAt`, and `"$type"` verbatim.
- **Grapheme limits**: Draft specifies `displayName` max 64 `TextLengthMode.Graphemes`, `bio` max 256 `TextLengthMode.Graphemes`, `avatar`/`banner` `supportsUpload = true, canRemove = true, maxSizeBytes = 950 * 1024`.
- **Brand-new account (`RecordNotFound`)**: When `getRecord` fails with `RecordNotFound`, `loadDraft()` initializes an empty profile draft (`existingCid = null`) and `saveProfile()` writes a valid `$type = "app.bsky.actor.profile"` record with `swapRecord = null`.
- **Remove avatar/banner**: Setting `banner = Remove` removes `"banner"` from the written record JSON.

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :social:bluesky:jvmTest --tests "dev.dimension.flare.data.datasource.bluesky.BlueskyAccountProfileEditorTest"`
Expected: FAIL

- [ ] **Step 3: Implement `BlueskyAccountSettings` and wire into `BlueskyDataSource`**

- Implement `BlueskyAccountSettingsCapability` & `BlueskyAccountProfileEditor` in `BlueskyAccountSettings.kt`.
- Compress uploaded avatar/banner via `ImageCompressor` (`maxSizeBytes = 950L * 1024`, `maxWidth = 2000`, `maxHeight = 2000`) before `uploadBlob`.
- Refresh `userHandler.userById(accountKey.id)` after `putRecord` succeeds.
- Implement `AccountSettingsDataSource` on `BlueskyDataSource`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :social:bluesky:jvmTest`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add social/bluesky/
git commit -m "feat(bluesky): implement ATProto account profile editing preserving unknown record fields"
```

---

### Task 6: Nostr Account Settings (Relays) & Fail-Closed Kind 0 Profile Editor (`:social:nostr`)

**Files:**
- Modify: `social/nostr/src/commonMain/kotlin/dev/dimension/flare/data/network/nostr/NostrRelayClient.kt`
- Modify: `social/nostr/src/commonMain/kotlin/dev/dimension/flare/data/network/nostr/NostrService.kt`
- Create: `social/nostr/src/commonMain/kotlin/dev/dimension/flare/data/datasource/nostr/NostrAccountSettings.kt`
- Modify: `social/nostr/src/commonMain/kotlin/dev/dimension/flare/data/datasource/nostr/NostrDataSource.kt`
- Test: `social/nostr/src/commonTest/kotlin/dev/dimension/flare/data/datasource/nostr/NostrAccountSettingsTest.kt`

**Interfaces:**
- Consumes: `AccountSettingsDataSource`, `AccountSettingsCapability`, `AccountProfileEditor`, `AccountSettingEntry.Navigation`, `AccountSettingDestination.NostrRelays`, `NostrService.uploadMedia`, `NostrService.sendEventBuilder`, `UserHandler.updateUser` (Task 1)
- Produces:
  - `internal sealed interface NostrMetadataFetchResult { data class Found(val event: MetadataEvent) : NostrMetadataFetchResult; data object ConfirmedEmpty : NostrMetadataFetchResult; data class Failed(val message: String) : NostrMetadataFetchResult }`
  - `NostrService.fetchLatestMetadataEventResult(pubKeyHex: String): NostrMetadataFetchResult`
  - `NostrService.publishMetadata(contentJson: JsonObject): UiProfile`
  - `NostrDataSource : AccountSettingsDataSource`

- [ ] **Step 1: Write failing unit tests in `NostrAccountSettingsTest.kt`**

Using existing `QuartzTestRelays` / fake `INostrClient` harness from `social/nostr/src/commonTest`:
- **Read-only `npub` vs signable credential**:
  - When `credential.effectiveSigner == null`: `availability` emits `AccountSettingsAvailability(canEditProfile = false, hasAccountSettings = true)`, `settingEntries` emits `[Navigation(id = "nostr.relays", destination = NostrRelays(accountKey))]`, and `profileEditor` is unavailable (or fails if called).
  - When `credential.effectiveSigner != null`: `availability` emits `AccountSettingsAvailability(canEditProfile = true, hasAccountSettings = true)` and `settingEntries` STILL emits `NostrRelays(accountKey)`.
- **Fail-closed `loadDraft()` (Review Focus #1)**:
  - When all relays time out / fail without EOSE (`NostrMetadataFetchResult.Failed`), `loadDraft()` throws an exception (never falling back to `UiProfile` or `{}`).
  - When at least one relay returns EOSE with 0 kind-0 events (`ConfirmedEmpty`), `loadDraft()` returns an empty draft backed by `{}`.
- **Unknown kind-0 key preservation (Review Focus #3)**:
  - Existing kind-0 JSON `{"name":"alice","display_name":"Alice","about":"hi","lud06":"lnurl...","custom_app_flag":42}`. Editing `display_name` and `bot = true` publishes a signed kind-0 event whose JSON preserves `"lud06":"lnurl..."` and `"custom_app_flag":42` verbatim, and updates `UserHandler`.
- **Avatar/Banner Blossom upload, URL input, and Remove**:
  - Draft sets `supportsUpload = true, supportsUrlInput = true, canRemove = true` on both `avatar` and `banner`.
  - `SetUrl("https://cdn.example/a.png")` writes `"picture": "https://cdn.example/a.png"`; `Remove` deletes `"banner"` key; `Upload` uploads via Blossom (`credential.mediaServerUrl`) and writes the returned URL.

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :social:nostr:jvmTest --tests "dev.dimension.flare.data.datasource.nostr.NostrAccountSettingsTest"`
Expected: FAIL

- [ ] **Step 3: Implement `NostrMetadataFetchResult`, `publishMetadata`, and `NostrAccountSettings`**

- Extend `NostrRelayClient.kt` with a hook/helper that tracks whether any relay sent EOSE (using Quartz `fetchAllWithHooks` / `EOSE` listener) so `NostrService.fetchLatestMetadataEventResult` distinguishes `Found`, `ConfirmedEmpty`, and `Failed`.
- Add `NostrService.publishMetadata(contentJson: JsonObject): UiProfile` signing & publishing a kind-0 `EventTemplate` and returning the newly mapped `UiProfile`.
- Implement `NostrAccountSettingsCapability` & `NostrAccountProfileEditor` in `NostrAccountSettings.kt` and wire into `NostrDataSource`. On save, call `userHandler.updateUser(updatedProfile)` (which writes directly to `CacheDatabase` read by `NostrCache`).

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :social:nostr:jvmTest`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add social/nostr/
git commit -m "feat(nostr): implement fail-closed kind-0 profile editing and declarative relay settings entry"
```

---

### Task 7: X / XQT Account Profile Editor (`:social:xqt`)

**Files:**
- Modify: `social/xqt/src/commonMain/kotlin/dev/dimension/flare/data/network/xqt/api/V11PostApi.kt`
- Modify: `social/xqt/src/commonMain/kotlin/dev/dimension/flare/data/network/xqt/XQTService.kt`
- Create: `social/xqt/src/commonMain/kotlin/dev/dimension/flare/data/datasource/xqt/XQTAccountSettings.kt`
- Modify: `social/xqt/src/commonMain/kotlin/dev/dimension/flare/data/datasource/xqt/XQTDataSource.kt`
- Test: `social/xqt/src/commonTest/kotlin/dev/dimension/flare/data/datasource/xqt/XQTAccountProfileEditorTest.kt`

**Interfaces:**
- Consumes: `AccountSettingsDataSource`, `AccountSettingsCapability`, `AccountProfileEditor`, `ImageCompressor`, `UserHandler` (Task 1), `XQTService`
- Produces:
  - `V11PostApi`: `postUpdateProfile(name, description, location, url, skipStatus = true)`, `postUpdateProfileImage(image: String)`, `postUpdateProfileBanner(banner: String)`, `postRemoveProfileBanner()`, plus `@Field("protected") isProtected: Boolean? = null` on `postUpdateAccountSettings`
  - `XQTDataSource : AccountSettingsDataSource`

- [ ] **Step 1: Write failing unit tests in `XQTAccountProfileEditorTest.kt`**

Verify against mock HTTP / service client:
- **Expanded URL extraction (Review Focus #3)**: User response has `legacy.url = "https://t.co/short123"` and `legacy.entities.url.urls[0].expandedUrl = "https://flare.app"`. Assert `loadDraft()` populates `url` field with `"https://flare.app"` (never `t.co`), `displayName` has `maxLength = 50, allowBlank = false`, `bio` has `maxLength = 160`, `location` has `maxLength = 30`, `url` has `maxLength = 100`, `avatar` has `canRemove = false`, `banner` has `canRemove = true`, and `protected` toggle reflects `legacy.protected`.
- **Diff-only sequential endpoint calls**:
  - Changing only `bio` calls ONLY `1.1/account/update_profile.json` (never calls `update_profile_image.json`, `update_profile_banner.json`, or `account/settings.json`).
  - Uploading avatar + removing banner + toggling `protected` calls `update_profile_image.json`, `remove_profile_banner.json`, and `account/settings.json` with `protected=true`.
- **Partial failure cache refresh (Review Focus #4)**: When `update_profile.json` succeeds (step 1) and `update_profile_image.json` returns HTTP 500 (step 2), `saveProfile()` still refreshes `UserHandler` once for the completed text change AND throws the step-2 error so UI keeps edits intact.

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :social:xqt:jvmTest --tests "dev.dimension.flare.data.datasource.xqt.XQTAccountProfileEditorTest"`
Expected: FAIL

- [ ] **Step 3: Implement X v1.1 profile update endpoints and `XQTAccountSettings`**

- Add the v1.1 profile endpoints to `V11PostApi.kt` (base64 form-encoded `image`/`banner` on `update_profile_image.json` / `update_profile_banner.json`, matching Twitter v1.1 Web API; compressed via `ImageCompressor` to ≤ 2 MiB avatar / ≤ 5 MiB banner).
- Implement `XQTAccountSettingsCapability` & `XQTAccountProfileEditor` in `XQTAccountSettings.kt`, executing only changed steps in sequence, tracking `anySucceeded`, refreshing `userHandler.userById(accountKey.id)` in a `finally` block whenever `anySucceeded == true`, and throwing any step error cleanly.
- Implement `AccountSettingsDataSource` on `XQTDataSource`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :social:xqt:jvmTest`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add social/xqt/
git commit -m "feat(xqt): implement X account profile editing via v1.1 endpoints"
```

---

### Task 8: Plugin ABI `flare.datasource.account-edit/v1`, Host Adapter, Sandbox Guards & SDK Docs (`:feature:plugin`)

**Files:**
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/host/PluginPlatform.kt`
- Modify: `feature/plugin/src/androidJvmMain/kotlin/dev/dimension/flare/feature/plugin/host/PluginPlatform.androidJvm.kt` (or split `supportsPluginSettingsPage` into `androidMain` = `true` & `jvmMain` = `false` + `appleMain` = `true`)
- Create: `feature/plugin/src/androidMain/kotlin/dev/dimension/flare/feature/plugin/host/PluginSettingsSupport.android.kt`
- Create: `feature/plugin/src/jvmMain/kotlin/dev/dimension/flare/feature/plugin/host/PluginSettingsSupport.jvm.kt`
- Create: `feature/plugin/src/appleMain/kotlin/dev/dimension/flare/feature/plugin/host/PluginSettingsSupport.apple.kt`
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/abi/PluginAbiV1.kt`
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/wire/WireCoreV1.kt` (add `HostIconV1.Settings`)
- Create: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/wire/WireAccountEditV1.kt`
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/manifest/PluginManifestValidatorV1.kt`
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/adapter/PluginAccountV1.kt`
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/adapter/PluginWireMapperV1.kt`
- Create: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/adapter/PluginAccountSettingsV1.kt`
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/adapter/PluginDataSourceV1.kt`
- Modify: `feature/plugin/sdk/skill/flare-plugin/ABI.md`
- Modify: `feature/plugin/sdk/skill/flare-plugin/flare-plugin.d.ts`
- Modify: `feature/plugin/sdk/skill/flare-plugin/manifest.schema.json`
- Modify: `feature/plugin/sdk/skill/flare-plugin/references/capabilities.md`
- Modify: `feature/plugin/agent/README.md`
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/authoring/PluginDocumentation.kt`
- Test: `feature/plugin/src/commonTest/kotlin/dev/dimension/flare/feature/plugin/wire/WireAccountEditV1Test.kt`
- Test: `feature/plugin/src/jvmTest/kotlin/dev/dimension/flare/feature/plugin/adapter/PluginAccountEditIntegrationTest.kt`

**Interfaces:**
- Consumes: `AccountSettingsCapability`, `AccountProfileEditor`, `AccountProfileDraft`, `AccountProfileSubmission`, `AccountSettingEntry.Navigation`, `AccountSettingDestination.PluginSettingsPage`, `AccountSettingDestination.ExternalUrl` (Task 1); `PluginAsset`, `ComposeAssetV1`, `PluginWireMapperV1`, `WireValidationV1.requireHttpsUrl`
- Produces:
  - `PluginAbiV1.Capabilities.ACCOUNT_EDIT = "flare.datasource.account-edit/v1"` (`load`, `update`)
  - `HostIconV1.Settings`
  - `WireAccountEditV1.kt`: `AccountEditDraftV1`, `ProfileImageSlotV1`, `ProfileTextSlotV1`, `AccountEditSectionV1`, `AccountEditFieldV1`, `AccountEditLinkV1`, `AccountEditUpdateRequestV1`, `ProfileImageUpdateV1`, `AccountEditFieldValueV1`, `AccountEditUpdateResultV1` + strict `requireValid(allowMediaNetwork: Boolean)`
  - `PluginDataSourceV1.capabilitySet.accountSettings`

- [ ] **Step 1: Write failing Wire validation & JS runtime integration tests**

In `WireAccountEditV1Test.kt`:
- **Sandbox & limits (Review Focus #5)**:
  - Rejects `avatar.currentUrl` / `banner.currentUrl` when `allowMediaNetwork == false`.
  - Rejects `avatar.supportsUrlInput == true` / `banner.supportsUrlInput == true` when `allowMediaNetwork == false`.
  - Allows `links[].url = "https://example.org/settings#security"` (with `#fragment`); rejects `http://...`, `javascript:...`, `https://user:pass@example.org/...`.
  - Rejects > 16 sections, > 64 total fields, `maxItems !in 1..20`, `options.size !in 1..50`, > 16 links, duplicate field IDs, invalid non-ASCII IDs.
  - Accepts `links[].icon = HostIconV1.Settings` and omitted icon (defaults to `Settings`), rejects unknown icon strings.
  - Serializes `AccountEditUpdateRequestV1` with full snapshot `displayName`/`bio`/`values` using tagged `AccountEditFieldValueV1` (`"type": "text" | "toggle" | "keyValueList" | "singleSelect"`).

In `PluginAccountEditIntegrationTest.kt`:
- **Version gate, profile dependency & upgrade rollout (Review Focus #5)**:
  - Manifest with `apiVersion = 1` declaring `flare.datasource.account-edit/v1` fails validation.
  - Manifest with `apiVersion = 2` declaring `account-edit/v1` without `profile/v1` fails validation.
  - Existing account saved before plugin upgrade does NOT automatically inherit `account-edit/v1` in `effectiveOperations`; after `accountCapabilities.negotiate` grants it, `availability` reports `canEditProfile = true`.
  - Reading `dataSource.capabilities.accountSettings?.availability` does NOT boot any JS engine (`runtimePool` invocation count == 0).
- **End-to-end JS flow**:
  - Calls `capabilities.accountEdit.load`, maps localized `WireTextV1` sections + `ExternalUrl` links.
  - Calls `capabilities.accountEdit.update` with text/toggle/keyValue/singleSelect changes + `Upload(fileItem)` validated against `supportedMimeTypes` & `maxBytes` (rejects oversized/disallowed MIME without re-encoding; passes raw `PluginAsset` handle `"avatar"`), and updates `UserHandler` from returned `ProfileV1` (and refreshes `userById` when `profile == null`).
  - Verifies `PluginSettingsPage` entry appears when `manifest.settings != null` and `supportsPluginSettingsPage == true`, and is omitted when `supportsPluginSettingsPage == false`.

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :feature:plugin:jvmTest --tests "dev.dimension.flare.feature.plugin.wire.WireAccountEditV1Test" --tests "dev.dimension.flare.feature.plugin.adapter.PluginAccountEditIntegrationTest"`
Expected: FAIL

- [ ] **Step 3: Implement plugin ABI, Wire DTOs, validator, adapter, and SDK docs**

- Add `internal expect val supportsPluginSettingsPage: Boolean` (`androidMain` = `true`, `appleMain` = `true`, `jvmMain` = `false`).
- Update `PluginAbiV1.kt`, `WireCoreV1.kt`, `PluginManifestValidatorV1.kt`, `PluginAccountV1.kt`, `PluginWireMapperV1.kt`.
- Create `WireAccountEditV1.kt` and `PluginAccountSettingsV1.kt`, and wire into `PluginDataSourceV1.kt`.
- Update `feature/plugin/sdk/skill/flare-plugin/ABI.md`, `flare-plugin.d.ts`, `manifest.schema.json`, `references/capabilities.md`, `feature/plugin/agent/README.md`, and `PluginDocumentation.kt` (verifying `BundledPluginSdkTest` passes).

- [ ] **Step 4: Run plugin tests and SDK schema tests**

Run: `./gradlew :feature:plugin:jvmTest` and `cd feature/plugin/sdk && npm test`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add feature/plugin/
git commit -m "feat(plugin): add flare.datasource.account-edit/v1 capability, sandbox guards, and SDK contract"
```

---

### Task 9: Shared Compose Profile Header Entry & Android Native UI (`:compose-ui`, `:app`)

**Files:**
- Modify: `compose-ui/src/commonMain/kotlin/dev/dimension/flare/ui/component/ProfileHeader.kt`
- Modify: `app/src/main/java/dev/dimension/flare/ui/route/Route.kt`
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/profile/ProfileScreen.kt`
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/profile/ProfileEntryBuilder.kt`
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/settings/AccountsScreen.kt`
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/settings/SettingsSelectEntryBuilder.kt`
- Create: `app/src/main/java/dev/dimension/flare/ui/screen/settings/AccountEditScreen.kt`
- Test: `compose-ui/src/jvmTest/kotlin/dev/dimension/flare/ui/component/ProfileHeaderAccountEditTest.kt`
- Test: `app/src/test/java/dev/dimension/flare/ui/screen/settings/AccountsMenuEntryPolicyTest.kt`

**Interfaces:**
- Consumes: `AccountEditPresenter`, `AccountEditState`, `AccountSettingsAvailability`, `AccountSettingDestination` (Tasks 1–2)
- Produces:
  - `ProfileHeader(..., onEditAccountClick: () -> Unit = {})` showing `PlatformOutlinedButton` in `headerTrailing` when `isMe == true && state.accountSettingsAvailability.isAvailable` (label: `AccountEditProfile` if `canEditProfile`, else `AccountSettingsTitle`)
  - `Route.Settings.AccountEdit(val accountKey: MicroBlogKey)` and Material 3 `AccountEditScreen`

- [ ] **Step 1: Write failing Compose tests in `ProfileHeaderAccountEditTest.kt` and `AccountsMenuEntryPolicyTest.kt`**

- `ProfileHeaderAccountEditTest`:
  - `isMe = true, canEditProfile = true` renders `"Edit profile"` button and invokes `onEditAccountClick`.
  - `isMe = true, canEditProfile = false, hasAccountSettings = true` (read-only Nostr) renders `"Account settings"` button and invokes `onEditAccountClick`.
  - `isMe = true, isAvailable = false` renders neither Follow nor Edit/Settings button.
  - `isMe = false` renders Follow button and never renders Edit/Settings button.
- `AccountsMenuEntryPolicyTest` (**Review Focus #2**):
  - Verifies account menu helper shows `"Edit account"` / `"Account settings"` whenever `account.platformAvailable && item.accountSettingsAvailability.isAvailable`, **including when `item.profile is UiState.Error` and `hasAccountSettings == true`**, and never depends on `supportsRelayManagement`.

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :compose-ui:jvmTest --tests "dev.dimension.flare.ui.component.ProfileHeaderAccountEditTest" :app:testDebugUnitTest --tests "dev.dimension.flare.ui.screen.settings.AccountsMenuEntryPolicyTest"`
Expected: FAIL

- [ ] **Step 3: Implement `ProfileHeader` edit button, Android routes, `AccountsScreen` menu migration, and `AccountEditScreen`**

- Update `ProfileHeader.kt` in `compose-ui` with `onEditAccountClick: () -> Unit = {}`.
- Add `Route.Settings.AccountEdit(val accountKey: MicroBlogKey)` in `app/.../Route.kt`.
- Wire `ProfileEntryBuilder.kt` & `ProfileScreen.kt` to navigate to `Route.Settings.AccountEdit(myAccountKey)`.
- Update `AccountsScreen.kt` & `SettingsSelectEntryBuilder.kt`: replace `if (account.supportsRelayManagement)` + `toNostrRelays` with `toAccountEdit(account.accountKey)` driven by `item.accountSettingsAvailability` (also attach menu action when `profile` is `UiState.Error` and `platformAvailable && hasAccountSettings`).
- Implement Material 3 `AccountEditScreen.kt`:
  - Top bar with back (discard confirmation when `hasUnsavedChanges`), adaptive title (`Edit account` vs `Account settings`), and Save button (only when `canEditProfile`, enabled on `canSave`, progress spinner on `isSaving`).
  - Overlapping Banner + Avatar header editor with action menus (`Choose photo` via `PickVisualMedia(ImageOnly)` -> `FileItem`, `Enter image URL` dialog if `supportsUrlInput`, `Remove` if `canRemove`, `Reset` if modified).
  - Core `displayName` / `bio` text fields with live length counters and validation errors.
  - Declarative `sections` rendering `Text` (`Plain`/`Url`/`Date`), `Toggle`, `KeyValueList` (with add/remove rows), and `SingleSelect` (dropdown/dialog).
  - `Account settings` section rendering `AccountSettingEntry.Navigation` rows immediately even while `profileDraftState` is loading/error, routing `NostrRelays` -> `Route.Settings.NostrRelays`, `PluginSettingsPage` -> `Route.Settings.PluginSettings`, `ExternalUrl` -> `LocalUriHandler.openUri`.

- [ ] **Step 4: Run tests and Android debug compile**

Run: `./gradlew :compose-ui:jvmTest :app:testDebugUnitTest :app:compileDebugKotlin`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add compose-ui/ app/
git commit -m "feat(android): add AccountEditScreen and integrate Profile and Account Management entry points"
```

---

### Task 10: Desktop Fluent UI & Routing (`:desktopApp`)

**Files:**
- Modify: `desktopApp/src/main/kotlin/dev/dimension/flare/ui/route/Route.kt`
- Modify: `desktopApp/src/main/kotlin/dev/dimension/flare/ui/route/Router.kt`
- Modify: `desktopApp/src/main/kotlin/dev/dimension/flare/ui/screen/home/ProfileScreen.kt`
- Modify: `desktopApp/src/main/kotlin/dev/dimension/flare/ui/screen/settings/SettingsScreen.kt`
- Create: `desktopApp/src/main/kotlin/dev/dimension/flare/ui/screen/settings/AccountEditScreen.kt`
- Test: `desktopApp/src/test/kotlin/dev/dimension/flare/ui/screen/settings/DesktopAccountEditMenuTest.kt`

**Interfaces:**
- Consumes: `AccountEditPresenter`, `AccountEditState`, `ProfileHeader` (`onEditAccountClick` from Task 9), `AccountSettingDestination`
- Produces: `Route.AccountEdit(val accountKey: MicroBlogKey)` and Fluent `AccountEditScreen`

- [ ] **Step 1: Write failing Desktop test in `DesktopAccountEditMenuTest.kt`**

- **Review Focus #2**: Verify Desktop account row menu helper exposes Account Edit / Settings for both loaded accounts and errored-profile accounts with `platformAvailable && hasAccountSettings`, and routes `NostrRelays` -> `Route.NostrRelays` and `ExternalUrl` -> external URL callback (and omits `PluginSettingsPage`).

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :desktopApp:test --tests "dev.dimension.flare.ui.screen.settings.DesktopAccountEditMenuTest"`
Expected: FAIL

- [ ] **Step 3: Implement Desktop routes, `ProfileScreen` & `SettingsScreen` wiring, and Fluent `AccountEditScreen`**

- Add `Route.AccountEdit(val accountKey: MicroBlogKey)` in `desktopApp/.../Route.kt` and register in `Router.kt`.
- Wire `ProfileScreen.kt` `onEditAccountClick` to `Route.AccountEdit(accountKey)`.
- Update `SettingsScreen.kt`: replace `if (account.account.supportsRelayManagement)` with unified `toAccountEdit(account.account.accountKey)` menu item on both normal and `user == null` (errored profile with `platformAvailable && hasAccountSettings`) rows.
- Implement Fluent `AccountEditScreen.kt` reusing Desktop `pickImage(window)` (`FileItem`), URL input dialog, banner/avatar header editor, declarative sections, `NostrRelays` & `ExternalUrl` navigation, and unsaved-changes confirmation dialog.

- [ ] **Step 4: Run Desktop tests and compile**

Run: `./gradlew :desktopApp:test :desktopApp:compileKotlin`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add desktopApp/
git commit -m "feat(desktop): add Fluent AccountEditScreen and wire Profile and Settings entry points"
```

---

### Task 11: Apple Shared `AccountEditView`, iOS & macOS Integration + Final Legacy Cleanup

**Files:**
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/ProfileHeader.swift`
- Create: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/AccountEditView.swift`
- Modify: `appleApp/ios/UI/Route/Route.swift`
- Modify: `appleApp/ios/UI/Screen/ProfileScreen.swift`
- Modify: `appleApp/ios/UI/Screen/AccountManagementScreen.swift`
- Modify: `appleApp/macos/UI/Navigation/Route.swift`
- Modify: `appleApp/macos/UI/Screen/ProfileScreen.swift`
- Modify: `appleApp/macos/UI/Screen/MacSettingsScreen.swift`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/ui/model/UiAccount.kt` (remove deprecated `supportsRelayManagement`)
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/data/repository/AccountRepository.kt` (remove `supportsRelayManagement` assignment)
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/model/PlatformMetadata.kt` (remove `PlatformCapability.RelayManagement`)
- Modify: `social/nostr/src/commonMain/kotlin/dev/dimension/flare/data/platform/NostrPlatformSpec.kt` (remove `PlatformCapability.RelayManagement`)
- Modify: `shared/src/commonTest/kotlin/dev/dimension/flare/model/PlatformRegistryTest.kt` (update capability tests to use `MxgaFiltering` / `FirstEmbeddedQuoteTarget`)
- Test: `appleApp/macosTests/AccountEditEntryPolicyTests.swift`
- Test: `appleApp/iosTests/AccountEditViewTests.swift`

**Interfaces:**
- Consumes: `AccountEditPresenter`, `AccountEditState`, `AccountSettingsAvailability`, `AccountSettingDestination`, `PluginSettingsView`, `NostrRelaysScreen` (iOS)
- Produces:
  - Shared SwiftUI `AccountEditView(accountKey:onOpenSettingDestination:onDismiss:)` in `FlareAppleUI`
  - iOS `Route.accountEdit(MicroBlogKey)` + macOS `Route.accountEdit(MicroBlogKey)` / settings sheet
  - Complete removal of hardcoded `supportsRelayManagement` & `PlatformCapability.RelayManagement`

- [ ] **Step 1: Write failing Apple unit tests (`AccountEditEntryPolicyTests.swift` & `AccountEditViewTests.swift`)**

- Verify profile header button label policy (`canEditProfile` -> Edit profile; settings-only -> Account settings; unavailable -> nil; `isMe == false` -> nil).
- **Review Focus #2**: Verify Account Management menu entry helper returns an Account Settings action for errored-profile accounts when `platformAvailable && hasAccountSettings`.
- Verify `AccountEditView` renders settings-only mode (no Save button, settings row visible) and editable mode (banner/avatar header + declarative sections + Save button disabled until dirty).

- [ ] **Step 2: Remove legacy `supportsRelayManagement` / `PlatformCapability.RelayManagement` and link Apple frameworks**

- Clean up `UiAccount.kt`, `AccountRepository.kt`, `PlatformMetadata.kt`, `NostrPlatformSpec.kt`, and `PlatformRegistryTest.kt`.
- Verify zero remaining references via `rg "supportsRelayManagement|RelayManagement" shared/ social/ feature/ compose-ui/ app/ desktopApp/ appleApp/`.
- Link Apple frameworks:
  Run: `./gradlew :apple-shared:linkDebugFrameworkMacosArm64 :apple-shared:linkDebugFrameworkIosSimulatorArm64`

- [ ] **Step 3: Implement `ProfileHeader.swift`, `AccountEditView.swift`, and iOS / macOS wiring**

- Update `ProfileHeader.swift` (`CommonProfileHeader` & `ProfileHeader`) to accept `accountSettingsAvailability: AccountSettingsAvailability` and `onEditAccountClick: (() -> Void)?` (keep existing test-friendly default arguments in Swift so `ProfileShareViewTests.swift` stays green and share cards pass `showsFollowButton: false` / `onEditAccountClick: nil`).
- Implement `AccountEditView.swift` in `FlareAppleUI`:
  - Uses `#if os(iOS)` `PhotosPicker` and `#if os(macOS)` `.fileImporter` converting selected image bytes to `FileItem`.
  - Overlapping banner + avatar header preview with menus (Choose image, Enter URL if `supportsUrlInput`, Remove if `canRemove`, Reset).
  - Core `displayName` / `bio` fields with counters & validation messages, declarative `sections` (`Text`, `Toggle`, `KeyValueList`, `SingleSelect`), and `Account settings` `Navigation` rows invoking `onOpenSettingDestination(destination)`.
  - Unsaved-changes confirmation alert on dismiss and auto-dismiss on `saveSucceeded`.
- Wire **iOS**:
  - `Route.swift`: add `.accountEdit(MicroBlogKey)` routing to `AccountEditView` (handling `.nostrRelays` -> `onNavigate(.nostrRelays(key))`, `.pluginSettingsPage` -> `PluginSettingsView` sheet/push, `.externalUrl` -> `openURL`).
  - `ProfileScreen.swift`: wire `onEditAccount` -> `onNavigate(.accountEdit(myAccountKey))` across all 4 `ProfileHeader` call sites (`horizontalSplitBody`, `verticalSplitBody`, `compatBody`, and `ProfileTimelineCollectionView.Coordinator`).
  - `AccountManagementScreen.swift`: replace `if account.supportsRelayManagement` with unified `NavigationLink(value: Route.accountEdit(account.accountKey))` when `account.platformAvailable && item.accountSettingsAvailability.isAvailable` (on both loaded and errored rows).
- Wire **macOS**:
  - `Route.swift` & `ProfileScreen.swift`: add `.accountEdit(MicroBlogKey)` / sheet presenting `AccountEditView` (handling `.pluginSettingsPage` via `PluginSettingsView` sheet, `.externalUrl` via `openURL`, ignoring `.nostrRelays`).
  - `MacSettingsScreen.swift` (`MacAccountManagementSettingsPane`): add Account Edit / Settings action to `accountMenu` (on both loaded and errored rows when `platformAvailable && isAvailable`), presenting `AccountEditView` in a resizable sheet.

- [ ] **Step 4: Regenerate Xcode project and run full cross-platform verification suite**

Run:
1. `./gradlew :shared:jvmTest :social:mastodon:jvmTest :social:misskey:jvmTest :social:bluesky:jvmTest :social:nostr:jvmTest :social:xqt:jvmTest :feature:plugin:jvmTest :compose-ui:jvmTest :desktopApp:test :app:testDebugUnitTest :shared:compileKotlinWasmJs`
2. `cd feature/plugin/sdk && npm test`
3. `./gradlew :apple-shared:linkDebugFrameworkMacosArm64 :apple-shared:linkDebugFrameworkIosSimulatorArm64`
4. `cd appleApp && xcodegen generate && xcodebuild test -project Flare.xcodeproj -scheme MacTimelineTests -destination 'platform=macOS'`
5. `cd appleApp && xcodebuild test -project Flare.xcodeproj -scheme iOS -only-testing:iOSTests -destination 'platform=iOS Simulator,name=iPhone 16'`
Expected: ALL PASS with zero regressions.

- [ ] **Step 5: Commit**

```bash
git add appleApp/ shared/ social/nostr/
git commit -m "feat(apple): add shared AccountEditView for iOS and macOS and remove legacy RelayManagement flag"
```
