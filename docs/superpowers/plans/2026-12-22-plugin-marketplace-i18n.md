# Plugin Marketplace Catalog i18n Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add backward-compatible i18n support for plugin marketplace catalog entries (`name`, `description`) with hybrid maintenance (CI extraction from plugin repos + manual `.github/plugin-catalog-overrides.json`), BCP-47 locale resolution, cross-language search, and Android/Desktop/Apple UI integration.

**Architecture:** Keep `docs/plugins/index.json` at `schemaVersion: 1` with top-level `name`/`description` intact for old clients, adding optional `defaultLocale` and `localizations` fields produced by `.github/scripts/update_plugin_catalog.py` merging plugin-repo `manifest.json` + `locales/*.json` with `.github/plugin-catalog-overrides.json`. In Kotlin (`feature/plugin`), deserialize and leniently sanitize optional i18n fields, resolve `name` and `description` independently with bidirectional same-script Chinese (`zh`) interop and `user → en → defaultLocale → top-level` fallback, search across all localized values, and wire reactive locale resolution into Android, Desktop, and Apple (iOS/macOS) marketplace rows and accessibility labels.

**Tech Stack:** Kotlin Multiplatform (`kotlinx.serialization`, `junit`/`kotlin.test`), Compose Multiplatform / Jetpack Compose, SwiftUI (`FlareAppleUI`, XCTest), Python 3 (`unittest`, `subprocess` git), Ruby (`test_ci_workflow.rb`), GitHub Actions.

**Spec:** `docs/superpowers/specs/2026-12-22-plugin-marketplace-i18n-design.md`

## Global Constraints

- `docs/plugins/index.json` MUST remain `schemaVersion: 1`, total serialized size ≤ `1_048_576` bytes (1 MiB), top-level `name` (non-blank, ≤ 128 chars, no ISO control chars) and `description` (non-blank, ≤ 4096 chars) untouched by CI.
- Valid BCP-47 locale tag pattern: `[A-Za-z]{2,8}(?:-[A-Za-z0-9]{1,8})*` (case-insensitively unique per plugin).
- Per-plugin locale cap: ≤ `32` (`FppLimits.MAX_CATALOG_COUNT`); per-locale file read cap in CI: ≤ `256 KiB` (`262_144` bytes).
- Never mislabel literal non-English manifest strings as `"en"` when `manifest.json` omits `defaultLocale` and has no `locales/*.json`.
- Client catalog validation MUST sanitize invalid optional `defaultLocale` / `localizations` leniently (never failing catalog load), whereas CI MUST fail hard on invalid `.github/plugin-catalog-overrides.json` and > 1 MiB catalog output.
- Fallback order for `name` and `description` independently: `user locale` → `en` (if present) → `defaultLocale` (if present) → top-level `name` / `description`. Chinese (`zh`) matching MUST be bidirectional within the same inferred script (`hans` ↔ `cn`/`sg`, `hant` ↔ `tw`/`hk`/`mo`) and NEVER cross `hans` ↔ `hant`.
- Existing disk caches (`plugin-marketplace-v1/catalog.json`) without `defaultLocale`/`localizations` MUST deserialize cleanly.
- `.github/plugin-catalog-overrides.json` MUST live outside `docs/` so GitHub Pages does not publish it; overrides-only edits on `master` MUST work without breaking `static.yml` or getting reverted by `sync_plugin_catalog_pr.py`.
- `update_plugin_catalog.py` MUST NOT check out or execute third-party plugin code (bare partial clone `--filter=blob:none` only).
- Non-goals: `PluginInstallReviewV1` i18n, Web marketplace, per-locale split files, override deletion tombstones.

## Review Focus

1. **ICU modifiers & POSIX locale strings passed into resolver / Apple UI** (`"zh_Hans_CN@calendar=chinese"`, `"en_US_POSIX@rg=cnzzzz"`, `"C"`, `"POSIX"`, `""`): Kotlin resolver must strip `@...`/`.codeset`/trailing `POSIX` cleanly (treating `C`/`POSIX`/blank as no user locale so fallback proceeds), and Apple UI must fall back from blank/`C`/`POSIX` environment identifiers to `Foundation.Locale.preferredLanguages`. → *Pinned in Task 1 & Task 6.*
2. **Partially invalid localization objects from remote catalog** (`{"name": "\u0007Bad", "description": "Valid English"}` or `{"name": "   ", "description": "Valid English"}`): Client validation must null only the invalid field while preserving the valid field in that locale so `localizedDescription("en")` returns `"Valid English"` while `localizedName("en")` independently falls back. → *Pinned in Task 1.*
3. **Hostile or malformed `locales/` entries in third-party plugin git repos** (git symlink `120000` inside `locales/`, JSON array instead of object, non-string values like `123`/`null`, > 256 KiB blob, > 32 files): `update_plugin_catalog.py` must skip bad/symlinked/oversized files with a `stderr` warning without crashing, leaking symlink targets, or blocking valid locales and release metadata updates. → *Pinned in Task 2.*
4. **Overrides-only update on `master` racing with an open catalog PR on refresh failure**: When a plugin fails to refresh during cron while an open PR has newer `version`/`updatedAt`/`commitSha` and synced locales, `sync_plugin_catalog_pr.py` must preserve the PR's release fields and synced locales AND re-apply `master`'s latest `--overrides` on top so `master`'s freshly merged override is never reverted. → *Pinned in Task 2 & Task 3.*
5. **Empty Android `LocaleList` & accessibility label localization on all UI platforms**: Android must handle an empty `LocalConfiguration.current.locales` without throwing `IndexOutOfBoundsException`, and Android, Desktop, and Apple must localize both visible row title/description and the "More" overflow button's `contentDescription` / `accessibilityLabel`. → *Pinned in Task 4, Task 5, & Task 6.*

---

## File Structure

- **Create:**
  - `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplaceLocalization.kt` — Internal BCP-47 normalization, bidirectional same-script `zh` matching, non-`zh` regional fallback, independent field resolution, and lenient localization sanitization.
  - `.github/plugin-catalog-overrides.json` — Hand-authored per-plugin `defaultLocale` and `localizations` overrides (seeded with `en` and `zh-Hans` for `dev.maxlec.zhihu`, `dev.maxlec.tieba`, `dev.maxlec.reddit`).
- **Modify:**
  - `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplace.kt` — Add `PluginMarketplaceLocalizationV1`, extend `PluginMarketplaceEntryV1` (`defaultLocale`, `localizations`, `localizedName`, `localizedDescription`), extend `PluginMarketplaceStateV1.search()`, wire sanitization in `validatedCatalog()`.
  - `feature/plugin/src/jvmTest/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplaceTest.kt` — Unit tests for locale resolution matrix, lenient sanitization, legacy disk cache, cross-language search, and checked-in catalog validation.
  - `.github/scripts/update_plugin_catalog.py` — Extract `defaultLocale`/`localizations` safely from plugin git snapshots, validate & load `--overrides`, merge with 32-locale override-priority cap, preserve/re-apply on fetch failure, enforce 1 MiB total size cap.
  - `.github/scripts/test_update_plugin_catalog.py` — Unit tests for extraction, safety limits, override validation/merging, failure fallback, and real-repo `.github/plugin-catalog-overrides.json` validation.
  - `.github/scripts/sync_plugin_catalog_pr.py` — Accept `--overrides`, independently preserve `RELEASE_FIELDS` and `LOCALIZATION_FIELDS` on failure + re-apply `master`'s overrides, summarize localization changes in PR body.
  - `.github/scripts/test_sync_plugin_catalog_pr.py` — Unit tests for localization PR diff summaries, independent failure preservation, and `--overrides` re-application.
  - `.github/workflows/static.yml` & `.github/workflows/update-plugin-catalog.yml` — Pass `--overrides .github/plugin-catalog-overrides.json` to `update_plugin_catalog.py` and `sync_plugin_catalog_pr.py`.
  - `.github/scripts/test_ci_workflow.rb` — Assert both workflows pass `--overrides .github/plugin-catalog-overrides.json`.
  - `docs/plugins/index.json` — Seed `defaultLocale` and `localizations` for the 3 existing plugins while preserving top-level `name`/`description`.
  - `desktopApp/src/main/kotlin/dev/dimension/flare/ui/screen/settings/DesktopPluginManagementScreen.kt` — Render localized name/description and `contentDescription` using `java.util.Locale.getDefault().toLanguageTag()`.
  - `desktopApp/src/test/kotlin/dev/dimension/flare/ui/screen/settings/DesktopPluginManagementScreenTest.kt` — Update saved-catalog test for localized `"Zhihu"` + cross-language search, add `Locale.US` vs `Locale.SIMPLIFIED_CHINESE` UI test.
  - `app/src/main/java/dev/dimension/flare/ui/screen/settings/AndroidPluginManagementScreen.kt` — Render localized name/description and `contentDescription` using `LocalConfiguration.current.locales` (with empty-list fallback to `Locale.language`).
  - `app/src/androidTest/java/dev/dimension/flare/ui/screen/settings/PluginMarketplaceScreenTest.kt` — Add locale-switching UI + accessibility label test and empty-locale fallback check.
  - `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/PluginManagementView.swift` — Read `@Environment(\.locale)` in `PluginMarketplaceRow` with blank/`C`/`POSIX` fallback helper; localize row title, description, and `repositoryMenu` `.accessibilityLabel`.
  - `appleApp/macosTests/PluginMarketplaceViewTests.swift` & `appleApp/iosControllerTests/PluginMarketplaceLayoutTests.swift` — Update `PluginMarketplaceEntryV1(...)` init calls for new KMP parameters and add SwiftUI `.environment(\.locale, ...)` localization & accessibility tests.

---

### Task 1: KMP Marketplace i18n Model, Locale Resolver, Validation & Cross-Language Search

**Files:**
- Create: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplaceLocalization.kt`
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplace.kt:37-105,186-216`
- Test: `feature/plugin/src/jvmTest/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplaceTest.kt`

**Interfaces:**
- Consumes: `dev.dimension.flare.common.Locale.language`, `dev.dimension.flare.feature.plugin.manifest.isValidLocaleTag`, `dev.dimension.flare.feature.plugin.installer.FppLimits.MAX_CATALOG_COUNT`
- Produces:
  - `@Serializable public data class PluginMarketplaceLocalizationV1(val name: String? = null, val description: String? = null)`
  - `PluginMarketplaceEntryV1(..., val defaultLocale: String? = null, val localizations: Map<String, PluginMarketplaceLocalizationV1> = emptyMap())`
  - `public fun PluginMarketplaceEntryV1.localizedName(locale: String = Locale.language): String`
  - `public fun PluginMarketplaceEntryV1.localizedDescription(locale: String = Locale.language): String`
  - `PluginMarketplaceStateV1.search(query: String): List<PluginMarketplaceEntryV1>` (matches top-level + all localized `name`/`description` values + `id` + `searchableSource`, never locale keys or `defaultLocale` or `icon`)

- [ ] **Step 1: Write failing unit tests in `PluginMarketplaceTest.kt`**

Add tests covering every requirement and Review Focus items #1 and #2:
1. `localizedNameAndDescriptionResolveBcp47BidirectionalChineseAndFallbacks`:
   - Entry with top-level `name = "知乎"`, `description = "默认中文"`, `defaultLocale = "ja"`, `localizations = mapOf("zh-Hans-CN" to PluginMarketplaceLocalizationV1("知乎简中", "简中简介"), "zh-Hant-TW" to PluginMarketplaceLocalizationV1("知乎繁中", "繁中简介"), "en-US" to PluginMarketplaceLocalizationV1("Zhihu", "English desc"), "ja" to PluginMarketplaceLocalizationV1("知乎JA", "日本語説明"), "pt" to PluginMarketplaceLocalizationV1("Zhihu PT", null))`
   - Assert bidirectional `zh` same-script matching:
     - `zh-CN`, `zh-SG`, `zh-Hans`, `zh-Hans-CN`, `zh-Hans-US`, `zh_Hans_CN@calendar=chinese`, `zh` → `"知乎简中"` / `"简中简介"`
     - `zh-TW`, `zh-HK`, `zh-MO`, `zh-Hant`, `zh-Hant-TW`, `zh-Hant-HK`, `zh-Hant-US` → `"知乎繁中"` / `"繁中简介"`
   - Assert strict no-crossover (`zh-Hant` never hits `zh-Hans`):
     - Entry with only `en` and `zh-Hans`: `localizedName("zh-TW")` → `"Zhihu"` (English fallback, NOT `zh-Hans`); entry with only `zh-Hans` and `defaultLocale = "zh-Hans"`: `localizedName("zh-TW")` → `"知乎简中"` (via `defaultLocale`).
     - Entry with explicit bare `"zh"` + `"en"`: `localizedName("zh-TW")` → bare `"zh"` value before `"en"`.
   - Assert non-`zh` matching & fallback order:
     - `pt-BR` → `localizedName("pt-BR") == "Zhihu PT"`, `localizedDescription("pt-BR") == "English desc"` (independent field fallback to `en` when `pt.description == null`).
     - `en`, `en-GB`, `en_US_POSIX@rg=cnzzzz` → hits `en-US` → `"Zhihu"` / `"English desc"`.
     - `fr-FR`, `""`, `"C"`, `"POSIX"` → misses user locale → prefers `en-US` (`"Zhihu"`).
     - Entry without any `en` localization (`defaultLocale = "ja"`, `localizations = mapOf("ja" to ...)`): `localizedName("fr-FR")` → `"知乎JA"`; entry with empty `localizations`: returns top-level `name`/`description`.
2. `lenientValidationSanitizesBadLocalizationsAndPreservesValidPartialFieldsAndLegacyCache`:
   - Catalog JSON containing: invalid `defaultLocale = "bad locale!"`, invalid locale key `"not_a valid"`, duplicate case-insensitive locale keys (`"en"` and `"EN"` keeping first), > 32 locales (capped at 32), partial invalid entry `"fr": {"name": "\u0007Bad", "description": "Description française"}`, blank name `"de": {"name": "   ", "description": "Deutsch"}`, completely empty entry `"es": {"name": "  ", "description": ""}`, oversized description (`"x".repeat(4097)`).
   - Assert catalog loads without throwing; `defaultLocale == null`; `localizations.size <= 32`; `"fr"` keeps `name == null` and `description == "Description française"` so `localizedDescription("fr") == "Description française"` while `localizedName("fr")` falls back independently; `"de"` keeps `description == "Deutsch"`; `"es"` dropped; `"EN"` duplicate ignored.
   - Write legacy cached JSON without `defaultLocale` or `localizations` to `plugin-marketplace-v1/catalog.json` and assert `cachedCatalog()` reads it cleanly with `defaultLocale == null` and `localizations == emptyMap()`.
3. `searchMatchesAllLocalizedNamesAndDescriptionsWithoutMatchingLocaleKeysOrDefaultLocale`:
   - Entry with `id = "dev.maxlec.zhihu"`, `name = "知乎"`, `description = "中文简介"`, `defaultLocale = "zh-Hans"`, `localizations = mapOf("en" to PluginMarketplaceLocalizationV1("Zhihu", "Trending Q&A"), "ja" to PluginMarketplaceLocalizationV1("知乎日本", "トレンド"))`.
   - Assert `search("Zhihu")`, `search("trending q&a")`, `search("トレンド")`, `search("知乎")` all match.
   - Assert `search("zh-Hans")` and `search("en")` do NOT match (unless substring appears in actual name/description/id/source — pick non-overlapping test strings like `"zz"` / `"zh-hans"` / `"ja"`).

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :feature:plugin:jvmTest --tests "dev.dimension.flare.feature.plugin.marketplace.PluginMarketplaceTest"`
Expected: Compilation FAIL (missing `PluginMarketplaceLocalizationV1`, `defaultLocale`, `localizations`, `localizedName`, `localizedDescription`).

- [ ] **Step 3: Implement `PluginMarketplaceLocalization.kt` and update `PluginMarketplace.kt`**

In `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplaceLocalization.kt`:
- Define internal helpers:
  - `internal fun sanitizeMarketplaceLocaleTag(value: String?): String?` — trims and checks `isValidLocaleTag(value)`.
  - `internal fun sanitizeMarketplaceLocalizations(raw: Map<String, PluginMarketplaceLocalizationV1>): Map<String, PluginMarketplaceLocalizationV1>` — filters `isValidLocaleTag(key)`, deduplicates by `key.lowercase()` keeping first, sanitizes `name` (`isNotBlank() && length <= 128 && none(Char::isISOControl)`) and `description` (`isNotBlank() && length <= 4096`) independently, drops entries where both are `null`, caps at `FppLimits.MAX_CATALOG_COUNT` (32).
  - `internal fun normalizeMarketplaceInputLocale(locale: String): String?` — trims, strips `@...` and `.codeset`, replaces `_` with `-`, drops empty/C/POSIX and trailing `POSIX` segment, validates with `isValidLocaleTag`, returns lowercased tag or `null`.
  - `internal fun resolveMarketplaceLocalizedText(locale: String, defaultLocale: String?, localizations: Map<String, PluginMarketplaceLocalizationV1>, fallback: String, selector: (PluginMarketplaceLocalizationV1) -> String?): String`:
    - Build lowercased index `normalized: Map<String, String>` mapping `key.lowercase()` to non-blank selected value. If empty, return `fallback`.
    - Run `resolveForTag(tag, normalized)` in order: (1) normalized `locale` (if non-null), (2) `"en"`, (3) normalized `defaultLocale` (if non-null), else `fallback`.
    - `resolveForTag` algorithm:
      - Parse `parts = tag.split('-')`, `language = parts[0]`, `script = parts.drop(1).firstOrNull { it.length == 4 && it.all(Char::isLetter) }`, `region = parts.drop(1).firstOrNull { (it.length == 2 && it.all(Char::isLetter)) || (it.length == 3 && it.all(Char::isDigit)) }`.
      - If `language == "zh"`:
        - Helper `inferredZhScript(parts)`: explicit `script` (`"hans"` or `"hant"`) ?: when `region` in `{"cn", "sg"}` → `"hans"`, in `{"tw", "hk", "mo"}` → `"hant"`, else `null`.
        - If `inferredScript != null`: try (a) exact `tag`, (b) `"zh-$inferredScript"`, (c) if both `script != null && region != null`: `"zh-$region"`, (d) other catalog keys starting with `"zh-"` whose `inferredZhScript` equals `inferredScript` (preferring `"zh-cn"` for `"hans"` / `"zh-tw"` for `"hant"`, then sorted by key), (e) `"zh"`.
        - Else (bare `"zh"` or unknown region): try `"zh"`, `"zh-hans"`, then catalog `"zh-*"` keys with `inferredZhScript == "hans"` (preferring `"zh-cn"`, then sorted by key).
      - Else (`language != "zh"`):
        - Try (a) exact `tag`, (b) if `script != null`: `"$language-$script"`, (c) `language`, (d) catalog keys starting with `"$language-"` sorted with same-`script` matches first, then lexicographical by key.

In `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplace.kt`:
- Add `@Serializable public data class PluginMarketplaceLocalizationV1(val name: String? = null, val description: String? = null)`.
- Add `val defaultLocale: String? = null` and `val localizations: Map<String, PluginMarketplaceLocalizationV1> = emptyMap()` to `PluginMarketplaceEntryV1`.
- Add `public fun localizedName(locale: String = Locale.language): String` and `public fun localizedDescription(locale: String = Locale.language): String` delegating to `resolveMarketplaceLocalizedText`.
- Update `PluginMarketplaceStateV1.search(query: String)` to also check `entry.localizations.values.any { it.name?.contains(term, ignoreCase = true) == true || it.description?.contains(term, ignoreCase = true) == true }`.
- Update `validatedCatalog` to set `defaultLocale = sanitizeMarketplaceLocaleTag(entry.defaultLocale)` and `localizations = sanitizeMarketplaceLocalizations(entry.localizations)`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :feature:plugin:jvmTest --tests "dev.dimension.flare.feature.plugin.marketplace.PluginMarketplaceTest"`
Expected: PASS (all existing + new tests green).

- [ ] **Step 5: Commit**

```bash
git add feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplaceLocalization.kt \
        feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplace.kt \
        feature/plugin/src/jvmTest/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplaceTest.kt
git commit -m "feat(plugin): add marketplace catalog i18n model, locale resolution, and cross-language search"
```

---

### Task 2: Catalog Refresh Script (`update_plugin_catalog.py`) — Manifest/Locale Extraction & Override Merging

**Files:**
- Modify: `.github/scripts/update_plugin_catalog.py:1-176`
- Test: `.github/scripts/test_update_plugin_catalog.py:1-102`

**Interfaces:**
- Consumes: `docs/plugins/index.json` schema (`schemaVersion: 1`), optional `--overrides <path>` JSON (`schemaVersion: 1`, `plugins: { "<id>": { "defaultLocale"?: str, "localizations"?: { "<locale>": { "name"?: str, "description"?: str } } } }`)
- Produces (imported by Task 3 `sync_plugin_catalog_pr.py`):
  - `REFRESHED_FIELDS = ("version", "updatedAt", "commitSha", "defaultLocale", "localizations")`
  - `LOCALIZATION_FIELDS = ("defaultLocale", "localizations")`
  - `load_overrides(path: Path, known_plugin_ids: Collection[str]) -> dict[str, dict]`
  - `apply_overrides_to_entry(entry: dict, override: dict | None) -> None` (merges `override` onto `entry`'s existing `defaultLocale` / `localizations` with override priority, 32-locale cap, case-insensitive sorted keys, omitting empty fields)
  - `refresh(catalog: dict, use_published_fallback: bool = True, overrides: dict[str, dict] | None = None) -> list[str]`
  - CLI flag `--overrides` on `update_plugin_catalog.py`

- [ ] **Step 1: Write failing unit tests in `.github/scripts/test_update_plugin_catalog.py`**

Add tests covering every extraction, merge, safety, and fallback case (including Review Focus items #3 and #4):
1. `test_extracts_localizations_from_manifest_and_locales_files`:
   - Local git fixture with `manifest.json` using Localized `name` (`{"key": "plugin.name", "fallback": "Sample"}`) and Localized `description` (`{"key": "plugin.description", "fallback": "Sample desc"}`), `defaultLocale: "en"`, plus `locales/en.json` and `locales/zh-Hans.json` → `package_metadata` returns `version`, `updatedAt`, `commitSha`, `defaultLocale: "en"`, `localizations: {"en": {...}, "zh-Hans": {...}}`.
   - Mixed Literal `name: "Reddit"` + Localized `description` with `defaultLocale: "en"` → `en` gets both `name` and `description`; `zh-Hans` gets only `description` (no duplicate literal `name`).
   - Pure Literal `name: "知乎"`, `description: "中文"` with NO `defaultLocale` and NO `locales/` → `defaultLocale` omitted, `localizations` omitted (never fabricates `"en"`).
   - Pure Literal with explicit `defaultLocale: "zh-Hans"` → emits `defaultLocale: "zh-Hans"` and `localizations: {"zh-Hans": {"name": ..., "description": ...}}`.
   - Localized without explicit `defaultLocale`, with `locales/en.json` and `locales/ja.json` → infers `defaultLocale: "en"`; with only `locales/ja.json` → `defaultLocale` omitted.
2. `test_skips_malformed_symlinked_and_oversized_locale_files_without_failing_release`:
   - Local git fixture containing: valid `locales/en.json`, a git symlink `locales/zh-Hans.json` (`120000` mode pointing to `../manifest.json`), malformed JSON `locales/fr.json`, JSON array `locales/de.json`, non-string values `{"plugin.name": 123, "plugin.description": "Valid"}` in `locales/es.json`, control char in `locales/it.json` name, and a > 256 KiB blob `locales/ru.json`.
   - Assert `package_metadata` succeeds, prints warnings to `stderr`, keeps `"en"` and `"es"`'s valid `description`, and skips symlinked/malformed/oversized files.
3. `test_merges_overrides_with_field_level_priority_and_32_locale_cap`:
   - Override modifies only `description` for `"zh-hans"` (different casing from synced `"zh-Hans"`) while keeping synced `name`, overrides key casing to override's casing, adds a brand-new `"en"` locale, and overrides `defaultLocale`.
   - When synced has 32 locales and override adds 2 extra locales → merged result has exactly 32 locales containing BOTH override locales + first 30 sorted synced locales, with a `stderr` warning for the 2 dropped synced locales.
4. `test_rejects_invalid_overrides_file`:
   - Assert `load_overrides` raises `ValueError` for: `schemaVersion != 1`, unknown `pluginId`, invalid BCP-47 locale tag, case-insensitive duplicate locale keys, > 32 locales in override for a single plugin, unknown field inside localization object, empty localization object `{}`, blank/over-128/control-char `name`, blank/over-4096 `description`, invalid `defaultLocale`.
5. `test_failed_refresh_preserves_synced_fields_and_reapplies_local_overrides`:
   - Both with `use_published_fallback=True` (published catalog has `version` + `localizations`, local overrides update `"en"`) and `use_published_fallback=False` (checked-in catalog has `version` + `localizations`, local overrides update `"en"`): when `fetch_snapshot` fails, synced fields are preserved AND local overrides are applied on top.
6. `test_main_rejects_catalog_exceeding_one_mib`:
   - Assert `main` raises / exits non-zero if serialized output would exceed `1_048_576` bytes.

- [ ] **Step 2: Run test to verify it fails**

Run: `python3 -B .github/scripts/test_update_plugin_catalog.py`
Expected: FAIL (missing `load_overrides`, `apply_overrides_to_entry`, localization extraction).

- [ ] **Step 3: Implement extraction, validation, merge, and CLI flag in `.github/scripts/update_plugin_catalog.py`**

Key details pinned by spec:
- Constants: `MAX_CATALOG_BYTES = 1024 * 1024`, `MAX_LOCALE_FILES = 32`, `MAX_LOCALE_BYTES = 256 * 1024`, `LOCALE_TAG = re.compile(r"[A-Za-z]{2,8}(?:-[A-Za-z0-9]{1,8})*")`, `RELEASE_FIELDS = ("version", "updatedAt", "commitSha")`, `LOCALIZATION_FIELDS = ("defaultLocale", "localizations")`, `REFRESHED_FIELDS = RELEASE_FIELDS + LOCALIZATION_FIELDS`.
- Validation helpers: `_valid_name(value)` (`isinstance(str)`, non-blank, `len <= 128`, no char with `ord(c) < 32 or 127 <= ord(c) <= 159`), `_valid_description(value)` (`isinstance(str)`, non-blank, `len <= 4096`).
- In `package_metadata`:
  - Parse `manifest["name"]` and `manifest.get("description")` into `(literal, key, fallback)` tuples.
  - Only when `name_key` or `desc_key` is present, run `git ls-tree -l {commit} -- {prefix}locales/` and filter to direct child regular blobs (`mode in ("100644", "100755")`, `obj_type == "blob"`, stem matches `LOCALE_TAG`, `size <= MAX_LOCALE_BYTES`, up to 32 unique case-insensitive locales; log warning to `stderr` for any skipped entry).
  - Read each valid blob via `git show {blob_oid}`, decode UTF-8 JSON dict, extract valid `name` / `description`.
  - Apply defaultLocale synthesis rule verbatim from Spec §5.3.1 step 2.
  - Return dict containing `version`, `updatedAt`, `commitSha`, and optional `defaultLocale` / `localizations` (omitted when None/empty).
- `load_overrides(path, known_plugin_ids)`: strictly validates every rule in Spec §5.2.
- `merge_localizations(synced_default, synced_locs, override)`: normalizes keys with `.replace("_", "-").lower()`, merges field-by-field with override priority, enforces 32-locale cap reserving all override slots first and dropping excess synced locales deterministically with `stderr` warning, returns `(default_locale, sorted_localizations)`.
- `apply_overrides_to_entry(entry, override)`: calls `merge_localizations` on `entry`'s current `defaultLocale`/`localizations` and updates or pops `defaultLocale`/`localizations` cleanly.
- `published_releases()`: reads all present `REFRESHED_FIELDS` from published entries (not requiring `defaultLocale`/`localizations` to exist).
- `refresh(catalog, use_published_fallback=True, overrides=None)`: on success merges repo `package_metadata` with `overrides.get(entry["id"])`; on failure restores published fallback (if enabled) or keeps checked-in fields, then runs `apply_overrides_to_entry` so local overrides always take effect.
- `main(argv=None)`: adds `--overrides`, validates overrides against `[e["id"] for e in catalog["plugins"]]`, runs `refresh`, checks serialized UTF-8 byte length `<= MAX_CATALOG_BYTES` before writing.

- [ ] **Step 4: Run test to verify it passes**

Run: `python3 -B .github/scripts/test_update_plugin_catalog.py`
Expected: PASS (`OK`).

- [ ] **Step 5: Commit**

```bash
git add .github/scripts/update_plugin_catalog.py .github/scripts/test_update_plugin_catalog.py
git commit -m "feat(ci): extract plugin localizations and merge catalog overrides in update_plugin_catalog"
```

---

### Task 3: PR Sync Script (`sync_plugin_catalog_pr.py`), Initial Overrides, Checked-in Catalog & Workflows

**Files:**
- Create: `.github/plugin-catalog-overrides.json`
- Modify: `docs/plugins/index.json`
- Modify: `.github/scripts/sync_plugin_catalog_pr.py:17-29,78-118,236-440`
- Modify: `.github/scripts/test_sync_plugin_catalog_pr.py`
- Modify: `.github/scripts/test_update_plugin_catalog.py` (add real-repo `.github/plugin-catalog-overrides.json` validation test)
- Modify: `.github/workflows/static.yml:32-36`
- Modify: `.github/workflows/update-plugin-catalog.yml:35-41`
- Modify: `.github/scripts/test_ci_workflow.rb:62-110`
- Modify: `feature/plugin/src/jvmTest/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplaceTest.kt` (extend `checkedInCatalogUsesTheSameValidationAsDownloadedCatalogs`)

**Interfaces:**
- Consumes: `load_overrides`, `apply_overrides_to_entry`, `LOCALIZATION_FIELDS` from `update_plugin_catalog.py`; `PluginMarketplaceEntryV1.localizedName` / `localizedDescription` from Task 1.
- Produces:
  - `sync_pr(..., overrides_path: Optional[str] = None) -> str` and CLI `--overrides` on `sync_plugin_catalog_pr.py`
  - Checked-in `.github/plugin-catalog-overrides.json` and refreshed `docs/plugins/index.json` with `en` & `zh-Hans` localizations for `dev.maxlec.zhihu`, `dev.maxlec.tieba`, `dev.maxlec.reddit`.

- [ ] **Step 1: Write failing tests in `test_sync_plugin_catalog_pr.py`, `test_update_plugin_catalog.py`, `test_ci_workflow.rb`, and `PluginMarketplaceTest.kt`**

1. In `.github/scripts/test_sync_plugin_catalog_pr.py`:
   - `test_summarize_changes_reports_localization_only_and_combined_updates`:
     - Localization-only change (same version/updatedAt/commitSha, added/changed `localizations` or `defaultLocale`) emits `- **知乎** (\`dev.maxlec.zhihu\`): updated localizations (\`en\`, \`zh-Hans\`)` (or notes `defaultLocale` change).
     - Combined version + localization change includes both version delta and localization summary.
   - `test_failed_refresh_preserves_pr_release_and_localizations_and_reapplies_master_overrides` (Review Focus #4):
     - Open PR has newer `version: "0.4.0"` + synced `localizations: {"ja": {"name": "Zhihu JA"}, "en": {"name": "Old EN"}}`.
     - `master` subsequently commits an overrides-only edit in `.github/plugin-catalog-overrides.json` setting `"en": {"name": "Curated EN"}` (leaving `docs/plugins/index.json` untouched on `master`).
     - Cron refresh fails for `dev.maxlec.zhihu`; `update_plugin_catalog.py` wrote `"en": {"name": "Curated EN"}` onto `HEAD`'s `docs/plugins/index.json`.
     - `sync_pr(..., failed_plugins=["dev.maxlec.zhihu"], overrides_path=".github/plugin-catalog-overrides.json")` MUST produce a PR catalog entry containing BOTH `version == "0.4.0"`, synced `"ja"`, AND `master`'s `"en": {"name": "Curated EN"}`.
   - `test_failed_refresh_preserves_pr_release_independently_when_master_co_committed_localizations`:
     - `master` co-committed updated `localizations` in `docs/plugins/index.json` while open PR has newer `version: "0.4.0"`. On refresh failure, PR's `version: "0.4.0"` is still preserved while `master`'s `localizations` stay intact.
   - `test_main_forwards_overrides_flag_to_sync_pr`.
2. In `.github/scripts/test_update_plugin_catalog.py`:
   - `test_checked_in_overrides_file_is_valid_for_checked_in_catalog`: locates repo root via `Path(__file__).resolve().parents[2]` and loads real `.github/plugin-catalog-overrides.json` against real `docs/plugins/index.json` via `load_overrides` (validates schema, IDs, BCP-47 keys, field limits; intentionally does NOT assert value equality with checked-in `docs/plugins/index.json`).
3. In `.github/scripts/test_ci_workflow.rb`:
   - Assert `static.yml` refresh step includes `--overrides .github/plugin-catalog-overrides.json`.
   - Assert `update-plugin-catalog.yml` both `update_plugin_catalog.py` and `sync_plugin_catalog_pr.py` steps include `--overrides .github/plugin-catalog-overrides.json`.
4. In `PluginMarketplaceTest.kt`:
   - Extend `checkedInCatalogUsesTheSameValidationAsDownloadedCatalogs` to verify `dev.maxlec.zhihu`, `dev.maxlec.tieba`, and `dev.maxlec.reddit` resolve English (`"Zhihu"`, `"Baidu Tieba"`, `"Reddit"`) for `"en-US"` and Simplified Chinese (`"知乎"`, `"贴吧"`, `"Reddit"`) for `"zh-CN"` and `"zh-Hans-CN"`, and that `"ja-JP"` falls back to English.

- [ ] **Step 2: Run tests to verify they fail**

Run:
`python3 -B .github/scripts/test_sync_plugin_catalog_pr.py`
`python3 -B .github/scripts/test_update_plugin_catalog.py`
`ruby .github/scripts/test_ci_workflow.rb`
`./gradlew :feature:plugin:jvmTest --tests "dev.dimension.flare.feature.plugin.marketplace.PluginMarketplaceTest.checkedInCatalogUsesTheSameValidationAsDownloadedCatalogs"`
Expected: FAIL across all four suites.

- [ ] **Step 3: Implement `sync_plugin_catalog_pr.py`, create `.github/plugin-catalog-overrides.json`, update `docs/plugins/index.json`, and update workflows**

1. Update `.github/scripts/sync_plugin_catalog_pr.py`:
   - Import `LOCALIZATION_FIELDS`, `apply_overrides_to_entry`, `load_overrides` from `update_plugin_catalog` (ensuring `Path(__file__).resolve().parent` is on `sys.path` if needed).
   - In `_preserve_pending_failed_entries(..., overrides: Optional[Dict[str, dict]] = None)`:
     - Check `RELEASE_FIELDS` (`merge_base == head` and `pr != head`) independently from `LOCALIZATION_FIELDS` (`merge_base == head` and `pr != head`); copy whichever group qualifies from `pr_entry` into `entry`.
     - Whenever an entry was modified (or had a matching override in `overrides`), re-apply `apply_overrides_to_entry(entry, overrides.get(entry["id"]))` if `overrides` is provided.
   - In `summarize_changes(before, after)`:
     - Detect changes in `RELEASE_FIELDS` and/or `LOCALIZATION_FIELDS`; include localized locale list in PR body summary when `defaultLocale` or `localizations` changed.
   - Update `render_pr_body` intro text to mention release and localization metadata.
   - Add `overrides_path: Optional[str] = None` to `sync_pr` and `--overrides` to `main` (resolving relative `overrides_path` against `repo`, i.e., `Path(overrides_path) if Path(overrides_path).is_absolute() else repo / overrides_path`).
2. Create `.github/plugin-catalog-overrides.json` with exact initial translations from Spec §5.2 for `dev.maxlec.zhihu`, `dev.maxlec.tieba`, `dev.maxlec.reddit`.
3. Update `docs/plugins/index.json` with the matching `defaultLocale` and `localizations` for all 3 plugins (preserving top-level `name`, `description`, `repository`, `icon`, `version`, `updatedAt`, `commitSha`).
4. Update `.github/workflows/static.yml`:
   - `run: python3 .github/scripts/update_plugin_catalog.py --overrides .github/plugin-catalog-overrides.json docs/plugins/index.json`
5. Update `.github/workflows/update-plugin-catalog.yml`:
   - Refresh step: `run: python3 .github/scripts/update_plugin_catalog.py --overrides .github/plugin-catalog-overrides.json --no-published-fallback --report "${{ runner.temp }}/plugin-catalog-refresh.json" docs/plugins/index.json`
   - Sync PR step (keep exact existing flag prefix expected by `test_ci_workflow.rb`): `run: python3 .github/scripts/sync_plugin_catalog_pr.py --catalog docs/plugins/index.json --base master --branch chore/update-plugin-catalog --overrides .github/plugin-catalog-overrides.json --refresh-report "${{ runner.temp }}/plugin-catalog-refresh.json"`

- [ ] **Step 4: Run all tests to verify they pass**

Run:
`python3 -B .github/scripts/test_update_plugin_catalog.py && python3 -B .github/scripts/test_sync_plugin_catalog_pr.py && ruby .github/scripts/test_ci_workflow.rb && ./gradlew :feature:plugin:jvmTest --tests "dev.dimension.flare.feature.plugin.marketplace.PluginMarketplaceTest"`
Expected: PASS across all 4 suites.

- [ ] **Step 5: Commit**

```bash
git add .github/plugin-catalog-overrides.json \
        docs/plugins/index.json \
        .github/scripts/sync_plugin_catalog_pr.py \
        .github/scripts/test_sync_plugin_catalog_pr.py \
        .github/scripts/test_update_plugin_catalog.py \
        .github/scripts/test_ci_workflow.rb \
        .github/workflows/static.yml \
        .github/workflows/update-plugin-catalog.yml \
        feature/plugin/src/jvmTest/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplaceTest.kt
git commit -m "feat(plugin): wire catalog overrides, initial i18n entries, and PR sync support"
```

---

### Task 4: Desktop UI & Tests (`desktopApp`)

**Files:**
- Modify: `desktopApp/src/main/kotlin/dev/dimension/flare/ui/screen/settings/DesktopPluginManagementScreen.kt:491-610`
- Test: `desktopApp/src/test/kotlin/dev/dimension/flare/ui/screen/settings/DesktopPluginManagementScreenTest.kt:155-248,362-441`

**Interfaces:**
- Consumes: `PluginMarketplaceEntryV1.localizedName(locale)`, `PluginMarketplaceEntryV1.localizedDescription(locale)`, `PluginMarketplaceLocalizationV1` from Task 1.
- Produces: Localized rendering & accessibility labels in `PluginMarketplaceList` on Desktop.

- [ ] **Step 1: Write/update failing Desktop UI tests in `DesktopPluginManagementScreenTest.kt`**

1. In `marketplaceLoadsTheSavedCatalogAndKeepsRepositoryLinksExternal`:
   - Save and restore `Locale.getDefault()`, pinning `Locale.setDefault(Locale.US)` for deterministic English test execution.
   - Update assertions on the checked-in catalog: displays `"Zhihu"`, `"More: Zhihu"`, AND searching `"知"` and `"推荐"` still displays `"Zhihu"` (verifying cross-language search end-to-end).
2. Add `marketplaceRendersLocalizedNameDescriptionAndAccessibilityLabelForCurrentLocale` (Review Focus #5):
   - Render `PluginMarketplaceList` with a localized `PluginMarketplaceEntryV1` (`name = "知乎"`, `description = "中文简介"`, `defaultLocale = "zh-Hans"`, `localizations = mapOf("en" to PluginMarketplaceLocalizationV1("Zhihu", "English desc"), "zh-Hans" to PluginMarketplaceLocalizationV1("知乎", "中文简介"))`).
   - Under `Locale.US`: assert `"Zhihu"`, `"English desc"`, and `contentDescription = "More: Zhihu"` are displayed.
   - Under `Locale.SIMPLIFIED_CHINESE` (`zh-CN`): re-render and assert `"知乎"`, `"中文简介"`, and localized `"More"` contentDescription containing `"知乎"` are displayed.

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :desktopApp:test --tests "dev.dimension.flare.ui.screen.settings.DesktopPluginManagementScreenTest"`
Expected: FAIL (`"Zhihu"` / `"English desc"` not found because UI still renders raw `entry.name` / `entry.description`).

- [ ] **Step 3: Update `PluginMarketplaceList` in `DesktopPluginManagementScreen.kt`**

Inside `items(plugins, key = { it.id }) { entry -> ... }`:
- Compute `val localeTag = java.util.Locale.getDefault().toLanguageTag()` (at composable level of `PluginMarketplaceList`).
- Resolve `val localizedName = entry.localizedName(localeTag)` and `val localizedDescription = entry.localizedDescription(localeTag)`.
- Pass `name = localizedName` to `PluginListCard`, use `"${stringResource(Res.string.more)}: $localizedName"` for `EllipsisVertical` `contentDescription`, and render `localizedDescription` when `isNotBlank()`.

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :desktopApp:test --tests "dev.dimension.flare.ui.screen.settings.DesktopPluginManagementScreenTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add desktopApp/src/main/kotlin/dev/dimension/flare/ui/screen/settings/DesktopPluginManagementScreen.kt \
        desktopApp/src/test/kotlin/dev/dimension/flare/ui/screen/settings/DesktopPluginManagementScreenTest.kt
git commit -m "feat(desktop): localize plugin marketplace names, descriptions, and accessibility labels"
```

---

### Task 5: Android UI & Instrumented Tests (`app`)

**Files:**
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/settings/AndroidPluginManagementScreen.kt:436-565`
- Test: `app/src/androidTest/java/dev/dimension/flare/ui/screen/settings/PluginMarketplaceScreenTest.kt`

**Interfaces:**
- Consumes: `PluginMarketplaceEntryV1.localizedName(locale)`, `PluginMarketplaceEntryV1.localizedDescription(locale)`, `dev.dimension.flare.common.Locale.language`.
- Produces: Reactive `LocalConfiguration`-driven localized rendering & accessibility labels in `PluginMarketplaceList` on Android, plus `internal fun configurationLocaleTag(configuration: android.content.res.Configuration): String` (safe on empty `LocaleList`).

- [ ] **Step 1: Write failing Android test in `PluginMarketplaceScreenTest.kt`**

Add test `marketplaceDisplaysLocalizedMetadataAndHandlesLocaleChanges` (Review Focus #5):
- Create a `PluginMarketplaceEntryV1` with `en` and `zh-Hans` localizations (`"Zhihu"` / `"English summary"` vs `"知乎"` / `"中文简介"`).
- Render `PluginMarketplaceList` inside `CompositionLocalProvider(LocalConfiguration provides config)`:
  - With `Locale.US`: assert `"Zhihu"`, `"English summary"`, and `"${context.getString(R.string.more)}: Zhihu"` are displayed.
  - Switch `config` to `Locale.SIMPLIFIED_CHINESE` (`zh-CN`): assert `"知乎"`, `"中文简介"`, and `"${context.getString(R.string.more)}: 知乎"` are displayed.
- Also assert `configurationLocaleTag(Configuration().apply { setLocales(LocaleList.getEmptyLocaleList()) })` returns non-blank fallback without throwing `IndexOutOfBoundsException`.

- [ ] **Step 2: Run compile check to verify it fails**

Run: `./gradlew :app:compileDebugAndroidTestKotlin`
Expected: Compilation FAIL (missing `configurationLocaleTag`).

- [ ] **Step 3: Update `AndroidPluginManagementScreen.kt`**

- Add `internal fun configurationLocaleTag(configuration: android.content.res.Configuration): String`:
  - Returns `if (configuration.locales.isEmpty) dev.dimension.flare.common.Locale.language else configuration.locales[0].toLanguageTag()`.
- Inside `PluginMarketplaceList`:
  - Read `val localeTag = configurationLocaleTag(LocalConfiguration.current)`.
  - Inside `itemsIndexed(plugins, key = { _, entry -> entry.id })`:
    - `val localizedName = entry.localizedName(localeTag)`
    - `val localizedDescription = entry.localizedDescription(localeTag)`
    - Pass `name = localizedName`, `description = localizedDescription` to `PluginListRow`, and `"${stringResource(R.string.more)}: $localizedName"` to `EllipsisVertical` `contentDescription`.

- [ ] **Step 4: Run Android compilation & unit test checks**

Run: `./gradlew :app:compileDebugKotlin :app:compileDebugAndroidTestKotlin :app:testDebugUnitTest`
Expected: BUILD SUCCESSFUL. (If an Android emulator/device is available, also run `:app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=dev.dimension.flare.ui.screen.settings.PluginMarketplaceScreenTest`.)

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/dev/dimension/flare/ui/screen/settings/AndroidPluginManagementScreen.kt \
        app/src/androidTest/java/dev/dimension/flare/ui/screen/settings/PluginMarketplaceScreenTest.kt
git commit -m "feat(android): localize plugin marketplace names, descriptions, and accessibility labels"
```

---

### Task 6: Apple UI (iOS & macOS) & XCTests (`appleApp`)

**Files:**
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/PluginManagementView.swift:1351-1407`
- Test: `appleApp/macosTests/PluginMarketplaceViewTests.swift:10-185`
- Test: `appleApp/iosControllerTests/PluginMarketplaceLayoutTests.swift:85-105`

**Interfaces:**
- Consumes: `PluginMarketplaceEntryV1(id:name:description:repository:icon:version:updatedAt:commitSha:defaultLocale:localizations:)`, `PluginMarketplaceLocalizationV1(name:description:)`, `entry.localizedName(locale:)`, `entry.localizedDescription(locale:)` from Task 1 (exported via `KotlinSharedUI`).
- Produces:
  - `internal func marketplaceLocaleIdentifier(environmentIdentifier: String, preferredLanguages: [String] = Foundation.Locale.preferredLanguages) -> String` in `PluginManagementView.swift`
  - Reactive `@Environment(\.locale)` localization in `PluginMarketplaceRow` (title, description, and `repositoryMenu` `.accessibilityLabel`).

- [ ] **Step 1: Update existing Swift test constructors & add failing Swift localization tests**

1. In `appleApp/macosTests/PluginMarketplaceViewTests.swift`:
   - Update all 6 existing `PluginMarketplaceEntryV1(...)` calls to include `defaultLocale: nil, localizations: [:]`.
   - Add `testMarketplaceRowRendersLocalizedNameAndDescriptionAcrossLocales`:
     - Construct `PluginMarketplaceEntryV1` with `defaultLocale: "zh-Hans"`, `localizations: ["en": PluginMarketplaceLocalizationV1(name: "Zhihu", description: "English summary"), "zh-Hans": PluginMarketplaceLocalizationV1(name: "知乎", description: "中文简介")]`.
     - Render `PluginMarketplaceRow` via existing PDF text helper under `.environment(\.locale, Locale(identifier: "en_US"))` → assert text contains `"Zhihu"` and `"Englishsummary"`.
     - Render under `.environment(\.locale, Locale(identifier: "zh_Hans_CN"))` → assert text contains `"知乎"` and `"中文简介"`.
     - Render under `.environment(\.locale, Locale(identifier: "ja_JP"))` → assert fallback to `"Zhihu"`.
   - Add `testMarketplaceLocaleIdentifierFallsBackFromPosixAndBlankIdentifiers` (Review Focus #1):
     - Assert `marketplaceLocaleIdentifier(environmentIdentifier: "zh_Hans_CN@calendar=chinese", preferredLanguages: ["en-US"]) == "zh_Hans_CN@calendar=chinese"`.
     - Assert `marketplaceLocaleIdentifier(environmentIdentifier: "POSIX", preferredLanguages: ["zh-Hans-CN"]) == "zh-Hans-CN"`.
     - Assert `marketplaceLocaleIdentifier(environmentIdentifier: "", preferredLanguages: ["en-US"]) == "en-US"`.
     - Assert `marketplaceLocaleIdentifier(environmentIdentifier: "C", preferredLanguages: ["POSIX", ""]) == "en"`.
2. In `appleApp/iosControllerTests/PluginMarketplaceLayoutTests.swift`:
   - Update `PluginMarketplaceEntryV1(...)` init call at line 86 to include `defaultLocale: nil, localizations: [:]`.
   - Add `testMarketplaceRowUsesLocalizedEntryTextForEnvironmentLocale` verifying `PluginMarketplaceEntryV1.localizedName(locale:)` and `localizedDescription(locale:)` interop on iOS (`en_US`, `zh_Hans_CN`, `zh_Hant_TW`, `ja_JP`).

- [ ] **Step 2: Run macOS test build to verify it fails**

Run:
`xcodegen generate --spec appleApp/project.yml && xcodebuild test -project appleApp/Flare.xcodeproj -scheme MacTimelineTests -only-testing:MacTimelineTests/PluginMarketplaceViewTests CODE_SIGNING_ALLOWED=NO`
Expected: FAIL (`marketplaceLocaleIdentifier` undefined / `PluginMarketplaceRow` still renders raw `entry.name` / `entry.description_`).

- [ ] **Step 3: Update `PluginMarketplaceRow` in `PluginManagementView.swift`**

- Add `internal func marketplaceLocaleIdentifier(environmentIdentifier: String, preferredLanguages: [String] = Foundation.Locale.preferredLanguages) -> String`:
  - Helper `isUsableLocaleIdentifier(_ id: String) -> Bool`: strips `@...` and `.codeset`, trims, rejects empty, `"C"`, `"POSIX"`, or identifiers starting with `"POSIX"` (case-insensitive).
  - Returns `environmentIdentifier` if usable, else first usable entry in `preferredLanguages`, else `"en"`.
- In `PluginMarketplaceRow`:
  - Add `@Environment(\.locale) private var locale`.
  - Compute `private var localeIdentifier: String { marketplaceLocaleIdentifier(environmentIdentifier: locale.identifier) }`, `private var displayName: String { entry.localizedName(locale: localeIdentifier) }`, `private var displayDescription: String { entry.localizedDescription(locale: localeIdentifier) }`.
  - Replace `entry.name` with `displayName` in `pluginListRow(name: displayName, ...)` and `repositoryMenu`'s `.accessibilityLabel(Text(verbatim: "\(String(localized: "more")): \(displayName)"))`.
  - Replace `entry.description_` with `displayDescription` in the description `Text(verbatim: displayDescription)`.

- [ ] **Step 4: Run macOS & iOS tests to verify they pass**

Run:
- `xcodebuild test -project appleApp/Flare.xcodeproj -scheme MacTimelineTests -only-testing:MacTimelineTests/PluginMarketplaceViewTests CODE_SIGNING_ALLOWED=NO`
- `xcodebuild test -project appleApp/Flare.xcodeproj -scheme TimelineControllerTests -destination "platform=iOS Simulator,name=iPhone 16" -only-testing:TimelineControllerTests/PluginMarketplaceLayoutTests CODE_SIGNING_ALLOWED=NO` (adjust simulator name to an installed iOS simulator via `xcrun simctl list devices available`).
Expected: Both test suites PASS.

- [ ] **Step 5: Commit**

```bash
git add appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/PluginManagementView.swift \
        appleApp/macosTests/PluginMarketplaceViewTests.swift \
        appleApp/iosControllerTests/PluginMarketplaceLayoutTests.swift
git commit -m "feat(apple): localize plugin marketplace names, descriptions, and accessibility labels"
```
