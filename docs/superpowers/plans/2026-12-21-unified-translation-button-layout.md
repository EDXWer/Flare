# Unified Translation Button Layout Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Unify all text translation controls across Android, Desktop, iOS, and macOS into a single X-style inline `TranslationBar` above translatable text with 4 states (`显示翻译` / `翻译中` / `翻译自 xx` / `翻译失败，点击重试`), backed by language-aware auto-visibility, provider `detectedSourceLanguage` capture, and unified `PreTranslationService` + detail presenter state contracts.

**Architecture:** Introduce a shared `TranslationBarState`, synchronous `LanguageDetector` (Apple `NLLanguageRecognizer`, Android/Desktop pure-Kotlin script + Latin profile scorer), `Locale.displayLanguageName`, and `TranslationBarPolicy` in `:shared`. Unify Posts (timeline + detail + quote + reply preview), Feeds, Profiles, and Pixiv Galleries onto `PreTranslationService` + `DbTranslation` + generalized `DeeplinkEvent.TranslationEvent`, while detail presenters (`Article`, `RSS`, `Manga`, plugin `Gallery`) expose the same `TranslationBarState` and consume one shared `TranslationBar` component per UI stack (Compose, Apple SwiftUI, iOS UIKit, and HTML injection on macOS RSS `WKWebView`).

**Tech Stack:** Kotlin Multiplatform (`:shared`, `:feature:subscription`, `:social:pixiv`, `:apple-shared`), Compose Multiplatform (`:compose-ui`, `:app`, `:desktopApp`), SwiftUI + UIKit + XcodeGen (`appleApp`), Room3 JSON payload serialization, SKIE.

**Spec:** `docs/superpowers/specs/2026-12-21-unified-translation-button-layout-design.md`

## Global Constraints

- Platforms in scope: Android (`:app`, `:compose-ui`), Desktop (`:desktopApp`, `:compose-ui`), iOS (`appleApp/ios`, `FlareAppleUI`), macOS (`appleApp/macos`, `FlareAppleUI`), and KMP shared modules (`:shared`, `:feature:subscription`, `:social:pixiv`, `:apple-shared`). Web (`web/`) is out of scope, except keeping `:shared` `wasmJsMain` compiling cleanly.
- No proprietary or heavy language detection dependencies (no Google Play ML Kit due to F-Droid build; no Lingua jars). Language detection MUST be synchronous so Compose and iOS UIKit `TimelineHeightProviding` heights never jump.
- No Room database schema version bump (`CACHE_DATABASE_VERSION` stays `59`). `detectedSourceLanguage` MUST live inside `TranslationPayload` JSON; new UI-only model properties on cached models MUST be `@Transient` so existing SQLite rows deserialize cleanly and `sourceHash` never changes.
- Exact UI copy (zh-CN / en default): Idle `显示翻译` / `Show translation`; Translating `翻译中` / `Translating…`; Translated `翻译自 %1$s` (`%@`) / `Translated from %1$s` (`%@`); Translated fallback `已翻译` / `Translated`; Failed `翻译失败，点击重试` / `Translation failed, tap to retry`.
- `autoTranslateExcludedLanguages` ONLY suppresses automatic pre-translation (`preTranslate = true`); it MUST NOT hide `TranslationBar` in `Idle`.
- Exclude `TranslationBar` from: Gallery grid/waterfall tiles (`GalleryTimelineItem`, `GalleryPostTileUIView`, `MacGalleryTimelineMasonryView`), share cards (`StatusShareContent`, `ProfileShareContent`, `ProfileShareSheet`), and `AgentChatView` (all honor `showTranslateButton = false` / `showTranslate = false`). Keep `PostActionFamily.Translate` in `...` menu / customizable `PostActionLayout`, keep image translation untouched, and keep AI TLDR working on Post Detail and RSS Detail.
- When adding/removing Swift files under `appleApp/`, run `xcodegen generate` in `appleApp/` so `Flare.xcodeproj` stays synchronized.

## Review Focus

- **Short cross-script text returning unchanged (`SKIPPED_UNCHANGED_REASON`)**: Tapping `显示翻译` on short foreign text like `"WIP"` on a `zh-Hans` UI must hide `TranslationBar` when the provider returns unchanged text (or AI skips as same language), never reverting to a dead `"显示翻译"` button. (Pinned in Task 3 & Task 5)
- **Non-language platform placeholder tags (`"und"`, `"zxx"`, `"qme"`, `"qht"`, `"qam"`, `"art"`)**: Posts carrying X/Twitter non-language tags must fall back to `LanguageDetector` rather than treating `"qme"`/`"und"` as a real language or displaying `"Translated from qme"`. (Pinned in Task 1 & Task 3)
- **Backwards-compatible deserialization & `sourceHash` stability**: Existing persisted `TranslationPayload`, `UiTimelineV2.Post`, `UiTimelineV2.Feed`, and `UiProfile` JSON blobs without the new fields must deserialize without error and compute identical `sourceHash` values. (Pinned in Task 2 & Task 5)
- **Click interception inside clickable rows**: Tapping `TranslationBar` inside a clickable Post, Quote, ReplyPreview, or Feed item must trigger translation without opening the post/article detail screen on Compose, SwiftUI, and iOS UIKit. (Pinned in Task 8, Task 10, Task 11)
- **No leak in share cards, AgentChat, or Gallery grid tiles**: Even when an item has a non-null `translationBar`, `StatusShareContent`, `ProfileShareContent`, `AgentChatView`, and `GalleryTimelineItem` / `GalleryPostTileUIView` must render zero translation bar views. (Pinned in Task 8, Task 10, Task 11)

---

### Task 1: Synchronous `LanguageDetector` & `Locale.displayLanguageName`

**Files:**
- Create: `shared/src/commonMain/kotlin/dev/dimension/flare/data/translation/LanguageDetector.kt`
- Create: `shared/src/androidJvmMain/kotlin/dev/dimension/flare/data/translation/LanguageDetector.androidJvm.kt`
- Create: `shared/src/appleMain/kotlin/dev/dimension/flare/data/translation/LanguageDetector.apple.kt`
- Create: `shared/src/wasmJsMain/kotlin/dev/dimension/flare/data/translation/LanguageDetector.wasmJs.kt`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/common/Locale.kt`
- Modify: `shared/src/androidMain/kotlin/dev/dimension/flare/common/Locale.android.kt`
- Modify: `shared/src/jvmMain/kotlin/dev/dimension/flare/common/Locale.jvm.kt`
- Modify: `shared/src/appleMain/kotlin/dev/dimension/flare/common/Locale.apple.kt`
- Modify: `shared/src/wasmJsMain/kotlin/dev/dimension/flare/common/Locale.wasmJs.kt`
- Test: `shared/src/commonTest/kotlin/dev/dimension/flare/data/translation/LanguageDetectorTest.kt`
- Test: `shared/src/jvmTest/kotlin/dev/dimension/flare/common/LocaleDisplayLanguageNameJvmTest.kt`
- Test: `shared/src/appleTest/kotlin/dev/dimension/flare/common/LocaleAppleTest.kt`

**Interfaces:**
- Consumes: `canonicalTranslationLanguage` (`PreTranslationContentRules.kt`)
- Produces:
  - `public enum class TextScript { Unknown, Latin, Han, JapaneseKana, Hangul, Cyrillic, Arabic, Hebrew, Thai, Devanagari, Greek, Other }`
  - `public data class LanguageDetectionResult(public val languageCode: String?, public val dominantScript: TextScript)`
  - `internal object LanguageDetector { fun detect(text: String): LanguageDetectionResult; fun sanitizeLanguageTag(tag: String?): String?; fun primaryScriptForLanguage(languageTag: String): TextScript }`
  - `public actual object Locale { public actual val language: String; public actual fun displayLanguageName(languageTag: String): String? }`

- [ ] **Step 1: Write failing tests for `LanguageDetector` and `Locale.displayLanguageName`**

In `LanguageDetectorTest.kt`:
```kotlin
@Test fun detectsScriptsAndCjkVariants() {
    assertEquals("ja", LanguageDetector.detect("これはテストです").languageCode)
    assertEquals("ko", LanguageDetector.detect("안녕하세요 반갑습니다").languageCode)
    assertEquals("zh-hans", LanguageDetector.detect("今天我们讨论这个项目的发展计划").languageCode)
    assertEquals("zh-hant", LanguageDetector.detect("今天我們討論這個專案的發展計劃").languageCode)
    assertEquals("zh", LanguageDetector.detect("今日大吉").languageCode)
    assertEquals("ru", LanguageDetector.detect("Привет, как твои дела сегодня?").languageCode)
    assertEquals("ar", LanguageDetector.detect("مرحبا كيف حالك اليوم").languageCode)
    assertEquals("th", LanguageDetector.detect("สวัสดีครับ วันนี้เป็นอย่างไรบ้าง").languageCode)
}

@Test fun detectsMajorLatinLanguagesAndStripsProtectedTokens() {
    assertEquals("en", LanguageDetector.detect("https://example.com @user #tag This is a quick update about the project").languageCode)
    assertEquals("fr", LanguageDetector.detect("Bonjour tout le monde, voici une nouvelle mise à jour pour le projet").languageCode)
    assertEquals("es", LanguageDetector.detect("Hola amigos, esta es una nueva actualización para el proyecto").languageCode)
    assertEquals("de", LanguageDetector.detect("Hallo zusammen, das ist ein neues Update für das Projekt").languageCode)
}

@Test fun shortAmbiguousLatinPreservesScriptWithNullLanguageCode() {
    val result = LanguageDetector.detect("WIP")
    assertNull(result.languageCode)
    assertEquals(TextScript.Latin, result.dominantScript)
}

@Test fun stripsUrlsMentionsHashtagsAndPlaceholders() {
    assertEquals(TextScript.Unknown, LanguageDetector.detect("https://t.co/abc @alice #art 😂🔥").dominantScript)
    for (tag in listOf("", " ", "und", "zxx", "mul", "qme", "qht", "qam", "art", "UND")) {
        assertNull(LanguageDetector.sanitizeLanguageTag(tag))
    }
    assertEquals("ja", LanguageDetector.sanitizeLanguageTag("JA"))
    assertEquals("zh-hans", LanguageDetector.sanitizeLanguageTag("zh_CN"))
}
```

In `LocaleDisplayLanguageNameJvmTest.kt` (and matching cases in `LocaleAppleTest.kt`):
```kotlin
@Test fun formatsLocalizedDisplayLanguageNamesAndRejectsPlaceholders() {
    assertNotNull(Locale.displayLanguageName("ja"))
    assertNotNull(Locale.displayLanguageName("en"))
    assertNotNull(Locale.displayLanguageName("zh-hans"))
    assertNotNull(Locale.displayLanguageName("zh-hant"))
    assertNull(Locale.displayLanguageName("und"))
    assertNull(Locale.displayLanguageName("qme"))
    assertNull(Locale.displayLanguageName(""))
}
```

- [ ] **Step 2: Run tests to verify failure**

Run: `./gradlew :shared:jvmTest --tests "dev.dimension.flare.data.translation.LanguageDetectorTest" --tests "dev.dimension.flare.common.LocaleDisplayLanguageNameJvmTest"`
Expected: FAIL (unresolved symbols `LanguageDetector`, `displayLanguageName`)

- [ ] **Step 3: Implement `LanguageDetector` (common + `androidJvmMain` + `appleMain` + `wasmJsMain`) and `Locale.displayLanguageName`**

- In `LanguageDetector.kt` (`commonMain`):
  - Define `TextScript`, `LanguageDetectionResult`, `LanguageDetector.sanitizeLanguageTag(tag)` (rejecting blanks and `"und"`, `"zxx"`, `"mul"`, `"qme"`, `"qht"`, `"qam"`, `"art"`, normalizing via `canonicalTranslationLanguage`), `LanguageDetector.primaryScriptForLanguage(languageTag)` (mapping `zh*` → `Han`, `ja` → `JapaneseKana`, `ko` → `Hangul`, `ru`/`uk`/`bg`/`sr`/`be` → `Cyrillic`, `ar`/`fa`/`ur` → `Arabic`, `he`/`iw` → `Hebrew`, `th` → `Thai`, `hi`/`mr`/`ne` → `Devanagari`, `el` → `Greek`, standard Latin languages → `Latin`, else `Other`), common preprocessing stripping URLs/`@mentions`/`#hashtags`/emojis/digits/punctuation, common script analyzer (`detectByScript(cleaned)`), and `internal expect fun detectPlatformLanguage(cleanedText: String, script: TextScript): String?`.
- In `LanguageDetector.androidJvm.kt`:
  - For non-Latin scripts return script-derived code (with Simplified vs Traditional frequent-character set for Han returning `"zh-hans"` / `"zh-hant"` / `"zh"`, and Cyrillic/Arabic discriminating chars for `"uk"`/`"sr"`/`"fa"`).
  - For `TextScript.Latin`, implement a compact zero-dependency stopword + diacritic + trigram scorer covering `en`, `es`, `fr`, `de`, `pt`, `it`, `nl`, `vi`, `id`, `tr`, `pl`, `sv`, `no`, `da`, `fi`, `cs`, `ro`, `ca`, `hu`. Return `null` if cleaned alphabetic length < 6 or confidence margin is insufficient (preserving `dominantScript = TextScript.Latin`).
- In `LanguageDetector.apple.kt`:
  - Use `autoreleasepool { NLLanguageRecognizer.dominantLanguageForString(cleanedText) }`, sanitize via `sanitizeLanguageTag`, falling back to `detectByScript` if `NLLanguageRecognizer` returns `null` for non-Latin scripts.
- In `LanguageDetector.wasmJs.kt`:
  - Return `detectByScript(cleanedText)` so WasmJs compiles cleanly.
- In `Locale.*.kt`:
  - Implement `displayLanguageName(languageTag: String): String?`: reject invalid tags via `LanguageDetector.sanitizeLanguageTag`, map `"zh-hans"` → `"zh-Hans"` and `"zh-hant"` → `"zh-Hant"`.
  - Android/JVM: `java.util.Locale.forLanguageTag(bcp47).getDisplayName(java.util.Locale.getDefault())` (return `null` if blank or equals raw tag when unrecognized).
  - Apple: `NSLocale.currentLocale.localizedStringForIdentifier(bcp47) ?: NSLocale.currentLocale.localizedStringForLanguageCode(bcp47)`.
  - WasmJs: return sanitized `bcp47`.

- [ ] **Step 4: Run JVM, WasmJs compile, and Apple tests to verify pass**

Run: `./gradlew :shared:jvmTest --tests "dev.dimension.flare.data.translation.LanguageDetectorTest" --tests "dev.dimension.flare.common.LocaleDisplayLanguageNameJvmTest" :shared:compileKotlinWasmJs`
Expected: PASS (and `./gradlew :shared:macosArm64Test --tests "dev.dimension.flare.common.LocaleAppleTest" --tests "dev.dimension.flare.data.translation.LanguageDetectorTest"` passes on macOS host)

- [ ] **Step 5: Commit**

```bash
git add shared/src/commonMain/kotlin/dev/dimension/flare/data/translation/LanguageDetector.kt \
  shared/src/androidJvmMain/kotlin/dev/dimension/flare/data/translation/LanguageDetector.androidJvm.kt \
  shared/src/appleMain/kotlin/dev/dimension/flare/data/translation/LanguageDetector.apple.kt \
  shared/src/wasmJsMain/kotlin/dev/dimension/flare/data/translation/LanguageDetector.wasmJs.kt \
  shared/src/commonMain/kotlin/dev/dimension/flare/common/Locale.kt \
  shared/src/androidMain/kotlin/dev/dimension/flare/common/Locale.android.kt \
  shared/src/jvmMain/kotlin/dev/dimension/flare/common/Locale.jvm.kt \
  shared/src/appleMain/kotlin/dev/dimension/flare/common/Locale.apple.kt \
  shared/src/wasmJsMain/kotlin/dev/dimension/flare/common/Locale.wasmJs.kt \
  shared/src/commonTest/kotlin/dev/dimension/flare/data/translation/LanguageDetectorTest.kt \
  shared/src/jvmTest/kotlin/dev/dimension/flare/common/LocaleDisplayLanguageNameJvmTest.kt \
  shared/src/appleTest/kotlin/dev/dimension/flare/common/LocaleAppleTest.kt
git commit -m "feat(translation): add synchronous LanguageDetector and Locale.displayLanguageName"
```

---

### Task 2: Capture `detectedSourceLanguage` from Translation Providers & Persist in `TranslationPayload`

**Files:**
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/data/database/cache/model/DbTranslation.kt`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/ui/render/TranslationJson.kt`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/data/translation/PreTranslationModels.kt`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/data/translation/TranslationProvider.kt`
- Test: `shared/src/commonTest/kotlin/dev/dimension/flare/data/translation/TranslationProviderDetectedLanguageTest.kt`
- Modify: `shared/src/commonTest/kotlin/dev/dimension/flare/data/translation/LibreTranslateEngineTest.kt`

**Interfaces:**
- Consumes: `LanguageDetector.sanitizeLanguageTag` (Task 1)
- Produces:
  - `TranslationPayload.detectedSourceLanguage: String? = null` (JSON-serialized, `sourceHash` unchanged when `null`)
  - `TranslationDocument.detectedSourceLanguage: String? = null`
  - `PreTranslationBatchItem.detectedSourceLanguage: String? = null`
  - Engine responses populate `detectedSourceLanguage` for Google Web, DeepL, Google Cloud, and LibreTranslate (`null` for AI / IndexTranslate / Plugin).

- [ ] **Step 1: Write failing tests for provider detected language extraction and legacy JSON / `sourceHash` compatibility**

In `TranslationProviderDetectedLanguageTest.kt`:
- Test legacy `TranslationPayload` JSON without `detectedSourceLanguage` decodes with `detectedSourceLanguage == null`, and `sourcePayload.sourceHash("google")` equals the hash computed with `detectedSourceLanguage = null`.
- Test Google Web `translate_a/single` JSON array `[[["你好","Hello"]],null,"en"]` populates `TranslationDocument.detectedSourceLanguage == "en"` and `PreTranslationBatchItem.detectedSourceLanguage == "en"`.
- Test DeepL JSON `{"translations":[{"detected_source_language":"JA","text":"你好"}]}` populates `detectedSourceLanguage == "ja"`.
- Test Google Cloud JSON `{"data":{"translations":[{"translatedText":"你好","detectedSourceLanguage":"fr"}]}}` populates `detectedSourceLanguage == "fr"`.
- Test LibreTranslate single-object `detectedLanguage: {"confidence":99,"language":"de"}` and array `detectedLanguage: [{"language":"de"}]` both populate `detectedSourceLanguage == "de"`.

- [ ] **Step 2: Run tests to verify failure**

Run: `./gradlew :shared:jvmTest --tests "dev.dimension.flare.data.translation.TranslationProviderDetectedLanguageTest" --tests "dev.dimension.flare.data.translation.LibreTranslateEngineTest"`
Expected: FAIL (`detectedSourceLanguage` does not exist)

- [ ] **Step 3: Add `detectedSourceLanguage: String? = null` to DTOs and parse in `TranslationProvider.kt`**

- Add `val detectedSourceLanguage: String? = null` to `TranslationPayload`, `TranslationDocument`, and `PreTranslationBatchItem`.
- In `TranslationProvider.kt`:
  - Update internal chunk translation helpers to return `Pair<String, String?>` (translated text + sanitized detected language) or a small internal `TranslatedSegment(text: String, detectedSourceLanguage: String?)` data class.
  - Extract from:
    - `GoogleWebTranslationEngine`: `response.getOrNull(2)?.jsonPrimitive?.contentOrNull`
    - `DeepLTranslationEngine`: `@SerialName("detected_source_language") val detectedSourceLanguage: String? = null` on `DeepLTranslation`
    - `GoogleCloudTranslationEngine`: `@SerialName("detectedSourceLanguage") val detectedSourceLanguage: String? = null` on `GoogleCloudTranslation`
    - `LibreTranslateEngine`: `val detectedLanguage: JsonElement? = null` on `LibreTranslateResponse` (supporting both `JsonObject` and `JsonArray` of objects with `"language"`).
  - In `GoogleWebTranslationDocumentSupport.applyTranslations` (both `TranslationDocument` and `PreTranslationBatchDocument`), resolve each document/item's dominant `detectedSourceLanguage` (weighted by character length of non-blank tokens, sanitized via `LanguageDetector.sanitizeLanguageTag`) and set it on `TranslationDocument` / `PreTranslationBatchItem`.
  - Allow injecting `httpClientFactory` on `GoogleWebTranslationEngine` / `DeepLTranslationEngine` / `GoogleCloudTranslationEngine` (matching `LibreTranslateEngine`) or extract internal response-parsing helpers for deterministic unit testing.

- [ ] **Step 4: Run translation unit tests**

Run: `./gradlew :shared:jvmTest --tests "dev.dimension.flare.data.translation.*"`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add shared/src/commonMain/kotlin/dev/dimension/flare/data/database/cache/model/DbTranslation.kt \
  shared/src/commonMain/kotlin/dev/dimension/flare/ui/render/TranslationJson.kt \
  shared/src/commonMain/kotlin/dev/dimension/flare/data/translation/PreTranslationModels.kt \
  shared/src/commonMain/kotlin/dev/dimension/flare/data/translation/TranslationProvider.kt \
  shared/src/commonTest/kotlin/dev/dimension/flare/data/translation/TranslationProviderDetectedLanguageTest.kt \
  shared/src/commonTest/kotlin/dev/dimension/flare/data/translation/LibreTranslateEngineTest.kt
git commit -m "feat(translation): capture detectedSourceLanguage from translation engines"
```

---

### Task 3: `TranslationBarState` & `TranslationBarPolicy`

**Files:**
- Create: `shared/src/commonMain/kotlin/dev/dimension/flare/ui/model/TranslationBarState.kt`
- Create: `shared/src/commonMain/kotlin/dev/dimension/flare/data/translation/TranslationBarPolicy.kt`
- Test: `shared/src/commonTest/kotlin/dev/dimension/flare/data/translation/TranslationBarPolicyTest.kt`

**Interfaces:**
- Consumes: `TranslationDisplayState`, `ClickEvent`, `TranslationStatus`, `PreTranslationStoreSupport`, `PreTranslationContentRules`, `LanguageDetector`, `Locale.displayLanguageName`
- Produces:
  - `public data class TranslationBarState(public val status: Status, public val sourceLanguageCode: String? = null, public val sourceLanguageDisplayName: String? = null, public val clickEvent: ClickEvent = ClickEvent.Noop)` with `public enum class Status { Idle, Translating, Translated, Failed }`
  - `public object TranslationBarPolicy`:
    - `public fun resolve(sourceLanguages: List<String>, sampleText: String, hasTranslatableContent: Boolean, displayState: TranslationDisplayState, detectedSourceLanguage: String?, targetLanguage: String, canTriggerTranslation: Boolean, suppressedAsUnchangedOrSameLanguage: Boolean = false, translateClickEvent: ClickEvent = ClickEvent.Noop, showOriginalClickEvent: ClickEvent = ClickEvent.Noop, retryClickEvent: ClickEvent = ClickEvent.Noop, displayLanguageName: (String) -> String? = Locale::displayLanguageName): TranslationBarState?`
    - `public fun shouldSkipAutoTranslation(sourceLanguages: List<String>, sampleText: String, targetLanguage: String, excludedLanguages: List<String>): Boolean`

- [ ] **Step 1: Write failing tests in `TranslationBarPolicyTest.kt`**

Cover all rules and Review Focus items:
- `Idle` hidden when `!canTriggerTranslation` or `!hasTranslatableContent`.
- `Idle` hidden when platform `sourceLanguages` matches `targetLanguage` (including generic `"zh"` matching `"zh-hans"` and `"zh-hant"`, while explicit `"zh-hant"` on `"zh-hans"` target shows `Idle`).
- `Idle` STILL SHOWN when source language is in `autoTranslateExcludedLanguages` (while `shouldSkipAutoTranslation` returns `true`!).
- Placeholder platform tags (`"und"`, `"qme"`, `"zxx"`, `"qht"`, `"qam"`, `"art"`) ignored → falls back to `LanguageDetector.detect(sampleText)`.
- Short cross-script text (`"WIP"` with empty `sourceLanguages` on `"zh-hans"` target) shows `Idle` with `sourceLanguageCode == null`; short same-script text (`"WIP"` on `"en"` target) hides `Idle`.
- `suppressedAsUnchangedOrSameLanguage = true` (when `DbTranslation.status == Skipped` with `SKIPPED_UNCHANGED_REASON` or `SKIPPED_AI_SAME_LANGUAGE_REASON`) hides `Idle` (returns `null` instead of dead `"显示翻译"` button).
- `Translated` priority for `sourceLanguageCode` / `sourceLanguageDisplayName`: valid platform `sourceLanguages` → `detectedSourceLanguage` → local `LanguageDetector.detect(sampleText).languageCode` → `null` (fallback `"已翻译"`).
- `Translating` always returns `Status.Translating` with `ClickEvent.Noop`; `Failed` always returns `Status.Failed` with `retryClickEvent`.
- `shouldSkipAutoTranslation`: uses valid platform `sourceLanguages` first; if absent/placeholder, calls `LanguageDetector.detect(sampleText)` and skips ONLY when `languageCode != null` and matches `targetLanguage` or `excludedLanguages` (does NOT skip when `languageCode == null`).

- [ ] **Step 2: Run test to verify failure**

Run: `./gradlew :shared:jvmTest --tests "dev.dimension.flare.data.translation.TranslationBarPolicyTest"`
Expected: FAIL (`TranslationBarPolicy` not defined)

- [ ] **Step 3: Implement `TranslationBarState.kt` and `TranslationBarPolicy.kt`**

Follow exact interface above and rules from Spec Section 5.1 & 5.3. Note: `TranslationBarState` and `TranslationBarPolicy` are `public` so `:feature:subscription` (`RssDetailTranslatePresenter`) and Apple Swift (`KotlinSharedUI`) can consume them cleanly.

- [ ] **Step 4: Run test to verify pass**

Run: `./gradlew :shared:jvmTest --tests "dev.dimension.flare.data.translation.TranslationBarPolicyTest"`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add shared/src/commonMain/kotlin/dev/dimension/flare/ui/model/TranslationBarState.kt \
  shared/src/commonMain/kotlin/dev/dimension/flare/data/translation/TranslationBarPolicy.kt \
  shared/src/commonTest/kotlin/dev/dimension/flare/data/translation/TranslationBarPolicyTest.kt
git commit -m "feat(translation): add TranslationBarState model and TranslationBarPolicy"
```

---

### Task 4: Generalized `DeeplinkEvent.TranslationEvent`, `PreTranslationService` (Profile + Guest/Feed + Auto-Skip), & `UserHandler`

**Files:**
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/ui/model/DeeplinkEvent.kt`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/ui/presenter/home/DeepLinkPresenter.kt`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/data/translation/PreTranslationService.kt`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/data/datasource/microblog/handler/UserHandler.kt`
- Test: `shared/src/commonTest/kotlin/dev/dimension/flare/ui/model/DeeplinkEventTranslationTest.kt`
- Modify: `shared/src/commonTest/kotlin/dev/dimension/flare/data/datasource/microblog/handler/UserHandlerTest.kt`
- Modify: `shared/src/commonTest/kotlin/dev/dimension/flare/data/translation/PlatformTranslationServiceTest.kt` (or add `PreTranslationServiceProfileAndFeedTest.kt`)

**Interfaces:**
- Consumes: `TranslationBarPolicy.shouldSkipAutoTranslation` (Task 3), `TranslationPayload.detectedSourceLanguage` & `PreTranslationBatchItem.detectedSourceLanguage` (Task 2)
- Produces:
  - `DeeplinkEvent(val accountKey: MicroBlogKey? = null, val translationEvent: TranslationEvent? = null, val postEvent: PostEvent? = null)` with `TranslationEvent` variants:
    - `TranslateStatus(val accountType: AccountType, val statusKey: MicroBlogKey)`
    - `ShowOriginalStatus(val accountType: AccountType, val statusKey: MicroBlogKey)`
    - `RetryStatus(val accountType: AccountType, val statusKey: MicroBlogKey)`
    - `TranslateProfile(val userKey: MicroBlogKey)`
    - `ShowOriginalProfile(val userKey: MicroBlogKey)`
    - `RetryProfile(val userKey: MicroBlogKey)`
  - `PreTranslationService`: adds `fun retryProfile(userKey: MicroBlogKey)` and `fun setProfileDisplayMode(userKey: MicroBlogKey, mode: TranslationDisplayMode)`.
  - `OnlinePreTranslationService`:
    - `retryStatus` & `retryProfile` support manual triggers (bypassing `preTranslate`, `autoTranslateExcludedLanguages`, and `shouldSkipForMatchingSourceLanguage`, while keeping empty/non-translatable checks) and work for any `DbAccountType` (including `AccountType.Guest`, `GuestHost`, `GuestPlugin`) and `UiTimelineV2.Feed`.
    - `prepareCandidate` (auto pre-translation) uses `TranslationBarPolicy.shouldSkipAutoTranslation` when platform `sourceLanguages` is empty/placeholder.
    - `translatedDbTranslation` persists `translatedItem.detectedSourceLanguage` onto `TranslationPayload`.
  - `UserHandler.translatedUserFlow` always subscribes to `translationDao().find(Profile, ...)` regardless of `autoDisplayEnabled`.

- [ ] **Step 1: Write failing tests**

- In `DeeplinkEventTranslationTest.kt`: round-trip encode/decode `DeeplinkEvent` for `TranslateStatus(AccountType.Guest, ...)`, `ShowOriginalStatus(AccountType.Specific(...), ...)`, `TranslateProfile(userKey)`, `ShowOriginalProfile(userKey)`, `RetryProfile(userKey)`.
- In `UserHandlerTest.kt`: test that when `preTranslate = false`, calling `preTranslationService.retryProfile(userKey)` translates the cached profile and emits updated `UiProfile`, and `setProfileDisplayMode(userKey, TranslationDisplayMode.Original)` switches back to original.
- In `PreTranslationServiceProfileAndFeedTest.kt`:
  - Test manual `retryStatus(AccountType.Guest, feedKey)` translates a cached `UiTimelineV2.Feed` even when `preTranslate = false` and persists `detectedSourceLanguage` into `DbTranslation.payload`.
  - Test auto `enqueueStatuses` with `preTranslate = true` and empty `sourceLanguages` skips a same-language or excluded-language post via `LanguageDetector`.
  - Test manual `retryStatus` on a post previously skipped as `SKIPPED_EXCLUDED_LANGUAGE_REASON` or matching-language still runs translation.

- [ ] **Step 2: Run tests to verify failure**

Run: `./gradlew :shared:jvmTest --tests "dev.dimension.flare.ui.model.DeeplinkEventTranslationTest" --tests "dev.dimension.flare.data.datasource.microblog.handler.UserHandlerTest" --tests "dev.dimension.flare.data.translation.PreTranslationServiceProfileAndFeedTest"`
Expected: FAIL

- [ ] **Step 3: Implement changes in `DeeplinkEvent.kt`, `DeepLinkPresenter.kt`, `PreTranslationService.kt`, `UserHandler.kt` (and update call sites in `TranslationDisplay.kt` / `GalleryDataSource.kt` for the renamed `TranslationEvent` variants)**

- Update `DeeplinkEvent.kt` (`accountKey: MicroBlogKey? = null`, enforce `postEvent != null` requires `accountKey != null`, replace the 3 `TranslationEvent` subtypes with the 6 status/profile subtypes above).
- Update `DeepLinkPresenter.kt` to dispatch all 6 `TranslationEvent` subtypes to `preTranslationService`.
- Update `PreTranslationService.kt`:
  - Add `retryProfile(userKey)` and `setProfileDisplayMode(userKey, mode)` to interface, `NoopPreTranslationService`, and `OnlinePreTranslationService`.
  - In `prepareCandidate`: add `isManualRequest: Boolean = false` parameter. When `!isManualRequest`, use `TranslationBarPolicy.shouldSkipAutoTranslation(sourceLanguages, sampleText, targetLanguage, autoTranslateExcludedLanguages)` for language skip checks. When `isManualRequest`, skip same-language & excluded-language checks and allow translating even if `existing?.status == Skipped` (unless `SKIPPED_NON_TRANSLATABLE_ONLY_REASON` / `SKIPPED_EMPTY_REASON`).
  - In `translatedDbTranslation`: copy `detectedSourceLanguage = translatedItem.detectedSourceLanguage` onto `translatedPayload`.
  - In `prepareRetryCandidates`: handle `DbStatus` containing either `Post` or `Feed`, for any `DbAccountType`.
- Update `UserHandler.kt`: remove the `!translationDisplayOptions.autoDisplayEnabled` early return in `translatedUserFlow` so `translationDao().find(Profile, ...)` is always observed whenever `translationEnabled` is true.

- [ ] **Step 4: Run tests to verify pass**

Run: `./gradlew :shared:jvmTest --tests "dev.dimension.flare.ui.model.DeeplinkEventTranslationTest" --tests "dev.dimension.flare.data.datasource.microblog.handler.UserHandlerTest" --tests "dev.dimension.flare.data.translation.*" --tests "dev.dimension.flare.data.database.cache.model.TranslationDisplayTest"`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add shared/src/commonMain/kotlin/dev/dimension/flare/ui/model/DeeplinkEvent.kt \
  shared/src/commonMain/kotlin/dev/dimension/flare/ui/presenter/home/DeepLinkPresenter.kt \
  shared/src/commonMain/kotlin/dev/dimension/flare/data/translation/PreTranslationService.kt \
  shared/src/commonMain/kotlin/dev/dimension/flare/data/datasource/microblog/handler/UserHandler.kt \
  shared/src/commonMain/kotlin/dev/dimension/flare/data/database/cache/model/TranslationDisplay.kt \
  shared/src/commonMain/kotlin/dev/dimension/flare/data/datasource/microblog/datasource/GalleryDataSource.kt \
  shared/src/commonTest/kotlin/dev/dimension/flare/ui/model/DeeplinkEventTranslationTest.kt \
  shared/src/commonTest/kotlin/dev/dimension/flare/data/datasource/microblog/handler/UserHandlerTest.kt \
  shared/src/commonTest/kotlin/dev/dimension/flare/data/translation/PreTranslationServiceProfileAndFeedTest.kt
git commit -m "feat(translation): generalize TranslationEvent and PreTranslationService for profiles, feeds, and guest accounts"
```

---

### Task 5: Unify `TranslationDisplay` for `Post`, `Feed`, and `Profile`

**Files:**
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/ui/model/UiTimelineV2.kt`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/ui/model/UiProfile.kt`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/data/translation/TranslationSupport.kt`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/data/database/cache/model/TranslationDisplay.kt`
- Modify: `shared/src/commonTest/kotlin/dev/dimension/flare/data/database/cache/model/TranslationDisplayTest.kt`

**Interfaces:**
- Consumes: `TranslationBarState`, `TranslationBarPolicy`, generalized `DeeplinkEvent.TranslationEvent` (Tasks 3–4)
- Produces:
  - `UiTimelineV2.Post`: `@Transient public val translationBar: TranslationBarState? = null`, `@Transient public val detectedSourceLanguage: String? = null` (both included in `renderHash`)
  - `UiTimelineV2.Feed`: `@Transient public val translationBar: TranslationBarState? = null`, `@Transient public val translatedTitle: String? = null`, `@Transient public val translatedDescription: String? = null` + helpers `visibleTitle(showOriginal: Boolean): String?` / `visibleDescription(showOriginal: Boolean): String?` (included in `renderHash`)
  - `UiProfile`: `@Transient public val descriptionTranslation: UiRichText? = null`, `@Transient public val translationBar: TranslationBarState? = null` + helper `public fun visibleDescriptions(showOriginal: Boolean): List<UiRichText>`
  - `TranslationDisplayOptions(translationEnabled, autoDisplayEnabled, providerCacheKey, preferPlatformTranslation, targetLanguage = Locale.language, showOriginalWithTranslation = false)`

- [ ] **Step 1: Write failing tests in `TranslationDisplayTest.kt`**

Add test cases verifying:
- `Post.applyTranslation` populates `translationBar` (`Idle` for foreign text, `null` for same-language text, `Translating`, `Translated` with localized display name from platform/provider/local detector, `Failed` with `RetryStatus`, and `null` when `status == Skipped` with `SKIPPED_UNCHANGED_REASON` or `SKIPPED_AI_SAME_LANGUAGE_REASON`), updates `renderHash` when `translationBar` changes, and propagates into `quotes` and `replyPreview.items`.
- `Post.applyTranslation` with `translationEnabled = false` leaves `translationBar == null`.
- `Feed.applyTranslation` respects `TranslationDisplayMode.Original` / `Translated` / `Auto`, populates `translationBar` with `Guest` / `Specific` `TranslationEvent`, preserves original `title`/`description` while exposing bilingual `visibleTitle`/`visibleDescription`, and updates `renderHash`.
- `UiProfile.applyTranslation` works even when `autoDisplayEnabled = false` (manual `displayMode == Translated`), populates `descriptionTranslation`, `visibleDescriptions(showOriginal)`, and `translationBar` with `TranslateProfile`/`ShowOriginalProfile`/`RetryProfile` click events.
- Legacy JSON deserialization test: decode JSON for `UiTimelineV2.Post`, `UiTimelineV2.Feed`, and `UiProfile` without any of the new `@Transient` fields succeeds with `translationBar == null`.

- [ ] **Step 2: Run test to verify failure**

Run: `./gradlew :shared:jvmTest --tests "dev.dimension.flare.data.database.cache.model.TranslationDisplayTest"`
Expected: FAIL

- [ ] **Step 3: Update `UiTimelineV2.kt`, `UiProfile.kt`, `TranslationSupport.kt`, and `TranslationDisplay.kt`**

- Add `@Transient` fields and helpers to `UiTimelineV2.Post`, `UiTimelineV2.Feed`, and `UiProfile` (keep secondary constructors binary/source-compatible where existing callers pass positional args).
- Include `translationBar` (and `translatedTitle`/`translatedDescription` on `Feed`) in `renderHash`.
- Update `TranslationDisplayOptions` and `TranslationSettingsSupport.displayOptions(settings)` to pass `targetLanguage = Locale.language` and `showOriginalWithTranslation = settings.translateConfig.showOriginalWithTranslation`.
- Update `TranslationDisplay.kt`:
  - Use `TranslationBarPolicy.resolve(...)` for `Post`, `Feed`, and `Profile`.
  - Pass `suppressedAsUnchangedOrSameLanguage = translation?.status == TranslationStatus.Skipped && (translation.statusReason == PreTranslationStoreSupport.SKIPPED_UNCHANGED_REASON || translation.statusReason == PreTranslationStoreSupport.SKIPPED_AI_SAME_LANGUAGE_REASON)`.
  - Keep `PostActionFamily.Translate` prepended to `More` menu on `Post` (using `accountType` via `TranslateStatus`/`ShowOriginalStatus`/`RetryStatus`).
  - For `Feed` and `Profile`, preserve original `title`/`description` and store translations in `translatedTitle`/`translatedDescription`/`descriptionTranslation`, switching display based on `shouldShowTranslated`.

- [ ] **Step 4: Run tests across `:shared`**

Run: `./gradlew :shared:jvmTest --tests "dev.dimension.flare.data.database.cache.model.TranslationDisplayTest" --tests "dev.dimension.flare.ui.presenter.status.StatusShareTranslationTest"`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add shared/src/commonMain/kotlin/dev/dimension/flare/ui/model/UiTimelineV2.kt \
  shared/src/commonMain/kotlin/dev/dimension/flare/ui/model/UiProfile.kt \
  shared/src/commonMain/kotlin/dev/dimension/flare/data/translation/TranslationSupport.kt \
  shared/src/commonMain/kotlin/dev/dimension/flare/data/database/cache/model/TranslationDisplay.kt \
  shared/src/commonTest/kotlin/dev/dimension/flare/data/database/cache/model/TranslationDisplayTest.kt
git commit -m "feat(translation): compute unified TranslationBarState in TranslationDisplay for posts, feeds, and profiles"
```

---

### Task 6: Unify Detail Presenters (`Article`, `RSS Detail`, `Manga`, and `Gallery` incl. Plugin Gallery)

**Files:**
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/data/translation/ArticleTranslationService.kt`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/ui/presenter/article/ArticleTranslatePresenter.kt`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/data/translation/HtmlArticleTranslationService.kt`
- Modify: `feature/subscription/src/commonMain/kotlin/dev/dimension/flare/ui/presenter/home/rss/RssDetailTranslatePresenter.kt`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/ui/presenter/manga/MangaTranslatePresenter.kt`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/data/datasource/microblog/datasource/GalleryDataSource.kt`
- Modify: `social/pixiv/src/commonMain/kotlin/dev/dimension/flare/data/datasource/pixiv/PixivMapper.kt`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/ui/presenter/gallery/GalleryTranslation.kt`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/ui/presenter/gallery/GalleryDetailPresenter.kt`
- Test: `shared/src/commonTest/kotlin/dev/dimension/flare/ui/presenter/article/ArticleTranslatePresenterTest.kt`
- Test: `feature/subscription/src/commonTest/kotlin/dev/dimension/flare/ui/presenter/home/rss/RssDetailTranslatePresenterTest.kt`
- Test: `shared/src/jvmTest/kotlin/dev/dimension/flare/ui/presenter/manga/MangaDetailPresenterTest.kt`
- Test: `shared/src/commonTest/kotlin/dev/dimension/flare/ui/presenter/gallery/GalleryTranslationTest.kt`

**Interfaces:**
- Consumes: `TranslationBarState`, `TranslationBarPolicy`, `TranslationDocument.detectedSourceLanguage` (Tasks 2–3)
- Produces:
  - `ArticleTranslatePresenter.State.translationBar: TranslationBarState?`
  - `RssDetailTranslatePresenter.State.translationBar: TranslationBarState?`
  - `MangaTranslatePresenter.State.translationBar: TranslationBarState?`
  - `GalleryDetail.sourceLanguages: SerializableImmutableList<String> = persistentListOf()`, `GalleryDetail.Translation.detectedSourceLanguage: String? = null`
  - `GalleryDetailPresenter.State`: adds `public val translationBar: TranslationBarState?`, `public fun onTranslationBarClick()` (handles both Pixiv DB-backed translation via `PreTranslationService` and plugin galleries where `detail.translation == null` via on-demand translation).

- [ ] **Step 1: Write failing tests in the 4 presenter test files**

- `ArticleTranslatePresenterTest`: verify `state.translationBar` transitions `Idle` → `Translating` → `Translated(sourceLanguageDisplayName)` → `Idle` on `toggleTranslation()`, shows `Failed` on error, stays `Idle` (not auto-translated) when language is in `autoTranslateExcludedLanguages`, and auto-skips via `LanguageDetector` when `sourceLanguages` is empty and text matches `targetLanguage`.
- `RssDetailTranslatePresenterTest`: same 4-state `translationBar` checks + `detectedSourceLanguage` propagation from `HtmlArticleTranslationService` + excluded language still showing `Idle`.
- `MangaDetailPresenterTest`: verify `translationBar` on `MangaTranslatePresenter.State` (including title-only manga with `content = null` still producing `translationBar != null` when title is foreign!).
- `GalleryTranslationTest`: verify `GalleryDetailPresenter` exposes `translationBar` for both Pixiv (`detail.translation != null`, carrying `detectedSourceLanguage` and toggling via `PreTranslationService`) AND plugin gallery (`detail.translation == null`, translating `title` + `content` on demand and supporting bilingual mode + `retry`).

- [ ] **Step 2: Run tests to verify failure**

Run: `./gradlew :shared:jvmTest --tests "dev.dimension.flare.ui.presenter.article.ArticleTranslatePresenterTest" --tests "dev.dimension.flare.ui.presenter.manga.MangaDetailPresenterTest" --tests "dev.dimension.flare.ui.presenter.gallery.GalleryTranslationTest" :feature:subscription:jvmTest --tests "dev.dimension.flare.ui.presenter.home.rss.RssDetailTranslatePresenterTest"`
Expected: FAIL

- [ ] **Step 3: Implement `detectedSourceLanguage` propagation and `translationBar` across all 4 presenters & services**

- `ArticleTranslationService`: add `internal data class TranslatedArticleResult(val article: UiArticle, val detectedSourceLanguage: String?)` (or `translateWithMetadata`), reading `TranslationDocument.detectedSourceLanguage` from the decoded JSON response.
- `HtmlArticleTranslationService`: add `internal data class TranslatedHtmlResult(val html: UiState<String>, val title: UiState<String>, val detectedSourceLanguage: String?)` (keeping existing `translate` overload for source compatibility if needed).
- `MangaTranslatePresenter`: propagate `detectedSourceLanguage` from `translateMangaDetail` and compute `translationBar` using `TranslationBarPolicy.resolve` + `TranslationBarPolicy.shouldSkipAutoTranslation`.
- `PixivMapper.toGalleryDetail`: pass `sourceLanguages = sourceLanguages` and `detectedSourceLanguage = detectedSourceLanguage` (produced on `UiTimelineV2.Post` in Task 5) into `GalleryDetail` / `GalleryDetail.Translation`.
- `GalleryDetailPresenter`:
  - When `detail.translation != null` (Pixiv): resolve `translationBar` from `detail.translation` + `detail.sourceLanguages` + `TranslationBarPolicy`, and implement `onTranslationBarClick()` calling `preTranslationService` directly (same semantics as `TranslateStatus`/`ShowOriginalStatus`/`RetryStatus`).
  - When `detail.translation == null` (Plugin Gallery): run an internal `GalleryOnDemandTranslatePresenter` (mirroring `MangaTranslatePresenter`) translating `detail.title` + `detail.content`, applying `withTranslation(showOriginal)`, and exposing `translationBar` + `onTranslationBarClick()`.

- [ ] **Step 4: Run all presenter tests**

Run: `./gradlew :shared:jvmTest --tests "dev.dimension.flare.ui.presenter.article.*" --tests "dev.dimension.flare.ui.presenter.manga.*" --tests "dev.dimension.flare.ui.presenter.gallery.*" --tests "dev.dimension.flare.data.translation.*" :feature:subscription:jvmTest --tests "dev.dimension.flare.ui.presenter.home.rss.*"`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add shared/src/commonMain/kotlin/dev/dimension/flare/data/translation/ArticleTranslationService.kt \
  shared/src/commonMain/kotlin/dev/dimension/flare/ui/presenter/article/ArticleTranslatePresenter.kt \
  shared/src/commonMain/kotlin/dev/dimension/flare/data/translation/HtmlArticleTranslationService.kt \
  feature/subscription/src/commonMain/kotlin/dev/dimension/flare/ui/presenter/home/rss/RssDetailTranslatePresenter.kt \
  shared/src/commonMain/kotlin/dev/dimension/flare/ui/presenter/manga/MangaTranslatePresenter.kt \
  shared/src/commonMain/kotlin/dev/dimension/flare/data/datasource/microblog/datasource/GalleryDataSource.kt \
  shared/src/commonMain/kotlin/dev/dimension/flare/ui/model/UiTimelineV2.kt \
  shared/src/commonMain/kotlin/dev/dimension/flare/data/database/cache/model/TranslationDisplay.kt \
  social/pixiv/src/commonMain/kotlin/dev/dimension/flare/data/datasource/pixiv/PixivMapper.kt \
  shared/src/commonMain/kotlin/dev/dimension/flare/ui/presenter/gallery/GalleryTranslation.kt \
  shared/src/commonMain/kotlin/dev/dimension/flare/ui/presenter/gallery/GalleryDetailPresenter.kt \
  shared/src/commonTest/kotlin/dev/dimension/flare/ui/presenter/article/ArticleTranslatePresenterTest.kt \
  feature/subscription/src/commonTest/kotlin/dev/dimension/flare/ui/presenter/home/rss/RssDetailTranslatePresenterTest.kt \
  shared/src/jvmTest/kotlin/dev/dimension/flare/ui/presenter/manga/MangaDetailPresenterTest.kt \
  shared/src/commonTest/kotlin/dev/dimension/flare/ui/presenter/gallery/GalleryTranslationTest.kt
git commit -m "feat(translation): expose unified TranslationBarState in Article, RSS, Manga, and Gallery presenters"
```

---

### Task 7: Shared Compose `TranslationBar` Component & Localization Resources (`compose-ui`)

**Files:**
- Modify: `compose-ui/src/commonMain/composeResources/values/strings.xml`
- Modify: `compose-ui/src/commonMain/composeResources/values-zh-rCN/strings.xml`
- Create: `compose-ui/src/commonMain/kotlin/dev/dimension/flare/ui/component/TranslationBar.kt`
- Test: `compose-ui/src/jvmTest/kotlin/dev/dimension/flare/ui/component/TranslationBarTest.kt`

**Interfaces:**
- Consumes: `TranslationBarState` (Task 3)
- Produces:
  - `public fun TranslationBar(state: TranslationBarState, onClick: () -> Unit, modifier: Modifier = Modifier)`
  - `public fun TranslationBar(state: TranslationBarState, modifier: Modifier = Modifier)` (convenience overload firing `state.clickEvent` via `LocalUriHandler.current`)
  - Resource strings: `Res.string.translation_bar_show`, `Res.string.translation_bar_translating`, `Res.string.translation_bar_translated_from`, `Res.string.translation_bar_translated_fallback`, `Res.string.translation_bar_failed_retry`

- [ ] **Step 1: Add Compose string resources in `values/strings.xml` and `values-zh-rCN/strings.xml`**

Add exact strings from Global Constraints:
- `values/strings.xml`:
  - `translation_bar_show`: `Show translation`
  - `translation_bar_translating`: `Translating…`
  - `translation_bar_translated_from`: `Translated from %1$s`
  - `translation_bar_translated_fallback`: `Translated`
  - `translation_bar_failed_retry`: `Translation failed, tap to retry`
- `values-zh-rCN/strings.xml`:
  - `translation_bar_show`: `显示翻译`
  - `translation_bar_translating`: `翻译中`
  - `translation_bar_translated_from`: `翻译自 %1$s`
  - `translation_bar_translated_fallback`: `已翻译`
  - `translation_bar_failed_retry`: `翻译失败，点击重试`

- [ ] **Step 2: Write failing Compose UI test in `TranslationBarTest.kt`**

Verify with Compose Desktop UI testing rule (`createComposeRule()`):
- `Idle` renders `"Show translation"` (or localized equivalent) and invokes `onClick` once on tap.
- `Translating` renders `"Translating…"` and does NOT invoke `onClick` on tap.
- `Translated(sourceLanguageDisplayName = "Japanese")` renders `"Translated from Japanese"` and invokes `onClick` on tap.
- `Translated(sourceLanguageDisplayName = null)` renders `"Translated"` and invokes `onClick` on tap.
- `Failed` renders `"Translation failed, tap to retry"` and invokes `onClick` on tap.

- [ ] **Step 3: Implement `TranslationBar.kt`**

- Implement `TranslationBar` in `compose-ui`:
  - Single-row leading-aligned `Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically)` with compact vertical tap padding (`2.dp`–`4.dp`), `PlatformTheme.typography.caption`, `maxLines = 1`, `TextOverflow.Ellipsis`.
  - Colors: `Idle` / `Translated` → `PlatformTheme.colorScheme.primary`; `Translating` → `StatusComponentDefaults.secondaryColor` (with `12.dp` `PlatformCircularProgressIndicator`); `Failed` → `PlatformTheme.colorScheme.error` (with `FontAwesomeIcons.Solid.TriangleExclamation`).
  - Icon: `FontAwesomeIcons.Solid.Language` (`12.dp`) for `Idle` / `Translated`.
  - Clickable (`Role.Button`, `pointerHoverIcon(PointerIcon.Hand)`) for `Idle`, `Translated`, `Failed`; non-clickable when `Translating`.
  - Legacy files (`TranslateResult.kt`, `StatusTranslatePresenter.kt` translate helpers, `TranslationButton.kt`, `GalleryTranslationButton.kt`) are deleted in Tasks 8–9 once their last callers are replaced so every commit stays compilable.

- [ ] **Step 4: Run Compose UI test**

Run: `./gradlew :compose-ui:jvmTest --tests "dev.dimension.flare.ui.component.TranslationBarTest"`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add compose-ui/src/commonMain/composeResources/values/strings.xml \
  compose-ui/src/commonMain/composeResources/values-zh-rCN/strings.xml \
  compose-ui/src/commonMain/kotlin/dev/dimension/flare/ui/component/TranslationBar.kt \
  compose-ui/src/jvmTest/kotlin/dev/dimension/flare/ui/component/TranslationBarTest.kt
git commit -m "feat(compose-ui): add shared TranslationBar component and localized strings"
```

---

### Task 8: Integrate `TranslationBar` into Compose Timeline, Quote, ReplyPreview, Feed, & Profile (`compose-ui`)

**Files:**
- Modify: `compose-ui/src/commonMain/kotlin/dev/dimension/flare/ui/component/status/CommonStatusComponent.kt`
- Modify: `compose-ui/src/commonMain/kotlin/dev/dimension/flare/ui/component/status/ReplyPreviewComponent.kt`
- Modify: `compose-ui/src/commonMain/kotlin/dev/dimension/flare/ui/component/status/FeedComponent.kt`
- Modify: `compose-ui/src/commonMain/kotlin/dev/dimension/flare/ui/component/ProfileHeader.kt`
- Modify: `compose-ui/src/commonMain/kotlin/dev/dimension/flare/ui/component/profile/ProfileShareContent.kt`
- Delete: `compose-ui/src/commonMain/kotlin/dev/dimension/flare/ui/component/status/TranslateResult.kt`
- Modify: `compose-ui/src/commonMain/kotlin/dev/dimension/flare/ui/component/status/StatusTranslatePresenter.kt`
- Test: `compose-ui/src/jvmTest/kotlin/dev/dimension/flare/ui/component/status/TranslationBarIntegrationTest.kt`
- Modify: `compose-ui/src/jvmTest/kotlin/dev/dimension/flare/ui/component/CommonProfileHeaderTest.kt`
- Modify: `compose-ui/src/jvmTest/kotlin/dev/dimension/flare/ui/component/profile/ProfileShareContentTest.kt`

**Interfaces:**
- Consumes: `TranslationBar` (Task 7), `UiTimelineV2.Post.translationBar`, `UiTimelineV2.Feed.translationBar` / `visibleTitle` / `visibleDescription`, `UiProfile.translationBar` / `visibleDescriptions` (Task 5)
- Produces: Clean Compose timeline/detail/quote/reply-preview/feed/profile rendering with `TranslationBar` above text and zero legacy header badges or detail-bottom translate buttons.

- [ ] **Step 1: Write failing Compose integration tests in `TranslationBarIntegrationTest.kt`**

Assert:
- `CommonStatusComponent` renders `TranslationBar` above CW (if CW present) or body (if no CW) in timeline, detail (`isDetail = true`), and quote (`isQuote = true`) modes; does NOT render old header `TranslationDisplayBadge` or detail-bottom `"Translate"` button; STILL renders TLDR button when `isDetail && aiConfig.tldr && content.isLongText`.
- Tapping `TranslationBar` inside a clickable `CommonStatusComponent`, `ReplyPreviewComponent`, or `FeedComponent` triggers `TranslationBar`'s deeplink URI and does NOT invoke the outer post/feed click event.
- `StatusShareContent` (`showTranslateButton = false`), `ProfileShareContent`, and `GalleryTimelineItem` (for both `GalleryPostTile` and `GalleryFeedTile`) render NO `TranslationBar` even when `translationBar != null`.
- `ProfileHeader` renders `TranslationBar` directly above `description` and renders bilingual `visibleDescriptions(showOriginal)`, with NO handle-row `TranslationDisplayBadge`.

- [ ] **Step 2: Run test to verify failure**

Run: `./gradlew :compose-ui:jvmTest --tests "dev.dimension.flare.ui.component.status.TranslationBarIntegrationTest"`
Expected: FAIL

- [ ] **Step 3: Update Compose components and remove legacy badges/detail translator**

- `CommonStatusComponent.kt`:
  - Remove `TranslationDisplayBadge` from `dateContent` and delete `internal fun TranslationDisplayBadge(...)`.
  - Render `item.translationBar?.takeIf { appearanceSettings.showTranslateButton && !isGalleryFallback }` directly above `StatusContentComponent` (after `replyToHandle`, before CW/body).
  - Replace `TranslationComponent` below body/poll with `StatusTldrComponent` rendered ONLY when `isDetail && timelineAppearance.aiConfig.tldr && item.content.original.isLongText`.
  - Delete `TranslateResult.kt` and remove `statusTranslatePresenter`/`translateText` from `StatusTranslatePresenter.kt`.
- `ReplyPreviewComponent.kt`:
  - Inside `ReplyPreviewRow`, render `reply.translationBar?.takeIf { appearance.showTranslateButton }` directly below the author header row and above `contents`.
- `FeedComponent.kt`:
  - Remove `TranslationDisplayBadge` from header row.
  - Render `data.translationBar?.takeIf { LocalTimelineAppearance.current.showTranslateButton }` directly below the source/time header row and above `title`/`description`.
  - Render `data.visibleTitle(showOriginal)` and `data.visibleDescription(showOriginal)`.
- `ProfileHeader.kt` & `ProfileShareContent.kt`:
  - Remove `TranslationDisplayBadge` from `ProfileMarksAndTranslation`.
  - Add `showTranslateButton: Boolean = true` parameter to `ProfileHeader` / `ProfileHeaderSuccess` (default `true`; `ProfileShareContent` does not use `ProfileHeader`, verify `CommonProfileHeader` receives no `TranslationBar` from `ProfileShareContent`).
  - Inside `ProfileHeaderSuccess` `content`, render `user.translationBar?.takeIf { showTranslateButton }` directly above `user.visibleDescriptions(showOriginal)`.

- [ ] **Step 4: Run all `:compose-ui` tests**

Run: `./gradlew :compose-ui:jvmTest`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add compose-ui/
git commit -m "feat(compose-ui): integrate TranslationBar into posts, quotes, reply previews, feeds, and profiles"
```

---

### Task 9: Update Android & Desktop Detail Screens (`Article`, `RSS Detail`, `Gallery Detail`, `Manga Detail`)

**Files:**
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/article/ArticleScreen.kt`
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/rss/RssDetailScreen.kt`
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/gallery/GalleryDetailScreen.kt`
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/manga/MangaDetailScreen.kt`
- Modify: `desktopApp/src/main/kotlin/dev/dimension/flare/ui/screen/article/ArticleScreen.kt`
- Modify: `desktopApp/src/main/kotlin/dev/dimension/flare/ui/screen/rss/RssDetailScreen.kt`
- Modify: `desktopApp/src/main/kotlin/dev/dimension/flare/ui/screen/gallery/GalleryDetailScreen.kt`
- Modify: `desktopApp/src/main/kotlin/dev/dimension/flare/ui/screen/manga/MangaDetailScreen.kt`
- Delete: `compose-ui/src/commonMain/kotlin/dev/dimension/flare/ui/component/TranslationButton.kt`
- Delete: `compose-ui/src/commonMain/kotlin/dev/dimension/flare/ui/component/GalleryTranslationButton.kt`
- Test: `app/src/test/java/dev/dimension/flare/ui/screen/manga/MangaDetailScreenTest.kt`
- Test: `desktopApp/src/test/kotlin/dev/dimension/flare/ui/screen/manga/MangaScreenTest.kt`

**Interfaces:**
- Consumes: `TranslationBar` (Task 7), `translationBar` on `ArticleTranslatePresenter.State`, `RssDetailTranslatePresenter.State`, `MangaTranslatePresenter.State`, `GalleryDetailPresenter.State` (Task 6)
- Produces: All 4 detail screens on Android and Desktop follow Scheme 2 (`TranslationBar` above body; title-only fallback on Gallery & Manga), with zero toolbar/card/action-row icon buttons or standalone progress/retry controls left.

- [ ] **Step 1: Update/add failing tests in `MangaDetailScreenTest.kt` and `MangaScreenTest.kt`**

Assert:
- Top bar / action row no longer shows the icon-only `TranslationButton`.
- `TranslationBar` renders inside `MangaAndroidSynopsisAndTagsCard` / `MangaSynopsisAndTagsCard` above the synopsis, and ALSO renders when `hasRenderableSynopsis() == false` if `translation.translationBar != null` (title-only manga).
- Tapping `TranslationBar` in `Idle` / `Translated` invokes `toggleTranslation()`; tapping in `Failed` invokes `retry()`.

- [ ] **Step 2: Run tests to verify failure**

Run: `./gradlew :app:testDebugUnitTest --tests "dev.dimension.flare.ui.screen.manga.MangaDetailScreenTest" :desktopApp:test --tests "dev.dimension.flare.ui.screen.manga.MangaScreenTest"`
Expected: FAIL

- [ ] **Step 3: Update all 8 Android & Desktop detail screen files and delete legacy Compose button files**

Apply Scheme 2 across both `app/` and `desktopApp/`:
- **ArticleScreen**: Remove `TranslationButton` from top bar/toolbar, remove `LinearProgressIndicator`/`ProgressBar` and `TranslationRetryButton`. Right after the `"divider"` item and directly before `article.content.blocks`, render `translation?.translationBar` inside `ArticleBodyContainer` (click: `Failed` → `retry()`, `Idle`/`Translated` → `toggleTranslation()`).
- **RssDetailScreen**: Remove `TranslationButton` from top bar/toolbar (keep TLDR button!), remove `LinearWavyProgressIndicator`/`ProgressBar` and bottom `TranslationRetryButton`. Directly below `HorizontalDivider()` (and below the TLDR card if visible) and directly above `RssRichText`, render `state.translateState?.translationBar`.
- **GalleryDetailScreen**: Remove `GalleryTranslationButton(detail)` from `GalleryAuthorCard`. Pass `translationBar = state.translationBar` and `onTranslationBarClick = state::onTranslationBarClick` into `GalleryDetailInfoCard`; render `TranslationBar` below `GalleryMetadata(detail)` and directly above `GalleryBody(detail)` (renders even when `detail.content == null` so title-only artworks remain translatable!).
- **MangaDetailScreen**: Remove `TranslationButton` from Android top bar and Desktop action button row, remove standalone `LinearProgressIndicator`/`ProgressBar` and `TranslationRetryButton` in hero. Show `MangaAndroidSynopsisAndTagsCard` / `MangaSynopsisAndTagsCard` whenever `detail.hasRenderableSynopsis() || detail.tagGroups.any { it.tags.isNotEmpty() } || translation?.translationBar != null`, placing `TranslationBar` at the top of that card directly above the synopsis (or above tags / standalone when title-only).
- Delete `TranslationButton.kt` and `GalleryTranslationButton.kt` from `compose-ui` once zero references remain.

- [ ] **Step 4: Run Gradle tests & compilation across Android, Desktop, Compose-UI, Shared, Subscription**

Run: `./gradlew :shared:jvmTest :feature:subscription:jvmTest :compose-ui:jvmTest :desktopApp:test :app:testDebugUnitTest :app:compileDebugKotlin :desktopApp:compileKotlin`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add app/ desktopApp/ compose-ui/
git commit -m "feat(android,desktop): place unified TranslationBar in Article, RSS, Gallery, and Manga detail screens"
```

---

### Task 10: Apple Localization, SwiftUI `TranslationBarView`, & Shared `FlareAppleUI` Components

**Files:**
- Modify: `appleApp/Shared/FlareAppleResource/Resources/Localizable.xcstrings`
- Create: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TranslationBarView.swift`
- Delete: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/TranslateStatusComponent.swift`
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/TranslateView.swift` (remove `StatusTranslateView` translate button & `TranslateTextView`; rename/simplify to TLDR-only `StatusTldrView` + `TLDRView` + `TLDRTextView`)
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/TimelineView.swift`
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/StatusView.swift`
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/ReplyPreviewView.swift`
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/FeedView.swift`
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/ProfileHeader.swift`
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/ProfileShareContent.swift`
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/ArticleScreen.swift`
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/MangaDetailComponents.swift`
- Test: `appleApp/macosTests/TranslationBarViewTests.swift`
- Modify: `appleApp/macosTests/ProfileShareViewTests.swift`

**Interfaces:**
- Consumes: `TranslationBarState` (from `KotlinSharedUI` via `:apple-shared`), `UiTimelineV2.Post.translationBar`, `UiTimelineV2.Feed.translationBar` / `visibleTitle` / `visibleDescription`, `UiProfile.translationBar` / `visibleDescriptions`, `ArticleTranslatePresenterState.translationBar`, `MangaTranslatePresenterState.translationBar`
- Produces:
  - `public struct TranslationBarView: View` with `public init(state: TranslationBarState, onTap: (() -> Void)? = nil)` (when `onTap == nil`, invokes `state.clickEvent` via `@Environment(\.openURL)` and `AppleUriLauncher`)
  - `public enum TranslationBarFormatting { public static func label(for state: TranslationBarState) -> String }` (shared between SwiftUI `TranslationBarView`, iOS UIKit `TranslationBarUIView`, and macOS RSS `WKWebView` HTML generator so all 3 Apple renderers produce identical localized text!)
  - `MangaSynopsisAndTagsCardView.init(detail: UiMangaDetail, translation: (any MangaTranslatePresenterState)? = nil)` (default `nil` keeps iOS/macOS `MangaDetailScreen` compiling until Task 12 wires `translation`)

- [ ] **Step 1: Add localization keys to `Localizable.xcstrings` and create `TranslationBarView.swift`**

- Add keys in `Localizable.xcstrings` (matching Global Constraints for `en` and `zh-Hans`):
  - `"translation_bar_show"` (`"Show translation"` / `"显示翻译"`)
  - `"translation_bar_translating"` (`"Translating…"` / `"翻译中"`)
  - `"translation_bar_translated_from"` (`"Translated from %@"` / `"翻译自 %@"`)
  - `"translation_bar_translated_fallback"` (`"Translated"` / `"已翻译"`)
  - `"translation_bar_failed_retry"` (`"Translation failed, tap to retry"` / `"翻译失败，点击重试"`)
- Create `TranslationBarView.swift` containing:
  - `public enum TranslationBarFormatting { public static func label(for state: TranslationBarState) -> String }`
  - `public struct TranslationBarView: View`: single leading-aligned `HStack(spacing: 4)`, `.font(.caption)`, `lineLimit(1)`:
    - `.idle` / `.translated`: `Image(fontAwesome: .language)` + label, `.foregroundStyle(.tint)`, wrapped in `Button` with `.buttonStyle(.plain)` and `.contentShape(Rectangle())`.
    - `.translating`: `ProgressView().controlSize(.mini)` + label, `.foregroundStyle(.secondary)`, non-interactive.
    - `.failed`: `Image(fontAwesome: .triangleExclamation)` + label, `.foregroundStyle(.red)`, wrapped in `Button` with `.buttonStyle(.plain)`.

- [ ] **Step 2: Update `FlareAppleUI` views (`StatusView`, `ReplyPreviewView`, `FeedView`, `ProfileHeader`, `ArticleScreen`, `MangaDetailComponents`, `TranslateView`)**

- `StatusView.swift`:
  - Remove header `TranslateStatusComponent` and delete `TranslateStatusComponent.swift`.
  - Render `TranslationBarView(state: bar)` when `showTranslate && !isGalleryFallback`, directly above CW (if CW exists) or body text (if no CW).
  - Replace `StatusTranslateView(...)` at detail bottom with `StatusTldrView(...)` rendered ONLY when `isDetail && showTranslate && aiConfig.tldr && data.content.original.isLongText`.
  - Pass `showTranslate: showTranslate` into `ReplyPreviewView`.
- `ReplyPreviewView.swift`:
  - Add `showTranslate: Bool = true` init parameter; inside `replyRow`, render `TranslationBarView(state: bar)` directly below the author header row and above `contents` (SwiftUI `Button` prevents `.onTapGesture` row navigation).
- `TimelineView.swift` & `FeedView.swift`:
  - Add `showTranslate: Bool = true` parameter to `FeedView` and pass `showTranslate` from `TimelineView` (ensuring `StatusShareContent` hides `TranslationBarView` on Feed items too); remove header `TranslateStatusComponent`; render `TranslationBarView(state: bar)` below header and above `title`/`description`; read `data.visibleTitle(showOriginal:)` / `data.visibleDescription(showOriginal:)` using `@Environment(\.translateConfig.showOriginalWithTranslation)`.
- `ProfileHeader.swift` & `ProfileShareContent.swift`:
  - Remove handle-row `TranslateStatusComponent`.
  - Add `showTranslate: Bool = true` parameter to `CommonProfileHeader` / `ProfileHeader` (default `true`); in `ProfileShareContent.swift` pass `showTranslate: false` into `CommonProfileHeader(...)`.
  - Render `TranslationBarView(state: bar)` directly above `user.visibleDescriptions(showOriginal: translateConfig.showOriginalWithTranslation)`.
- `ArticleScreen.swift`:
  - Remove toolbar `article-translation-toggle` button, standalone `ProgressView`, and `article-translation-retry` button.
  - Directly below `Divider()` and before `ForEach(blocks)`, render `TranslationBarView(state: bar)` invoking `translation.retry()` for `.failed` and `translation.toggleTranslation()` for `.idle`/`.translated`.
- `MangaDetailComponents.swift`:
  - Remove `ProgressView` and `manga_translation_retry` button from `MangaHeroCardView`.
  - Update `MangaSynopsisAndTagsCardView` (or add `translation: (any MangaTranslatePresenterState)?` parameter) so `TranslationBarView` renders at the top of the card directly above `MangaSynopsisContentView` (and when synopsis is absent but `translation?.translationBar != nil`, renders above tags or standalone).

- [ ] **Step 3: Write tests in `appleApp/macosTests/TranslationBarViewTests.swift` & regenerate Xcode project**

Test:
- `TranslationBarFormatting.label(for:)` across all 4 states including `Translated` with and without `sourceLanguageDisplayName`.
- `ProfileShareViewTests` confirms profile share rendering does not include interactive `TranslationBarView`.
- Run `xcodegen generate` inside `appleApp/` and build/test `MacTimelineTests` (after Task 12 updates macOS `GalleryDetailScreen` / `MangaDetailScreen` / `RssScreen`, or check `FlareAppleUI` compilation now after holding `GalleryTranslationButton.swift` deletion until Task 12!).
- **Important**: Hold deleting `GalleryTranslationButton.swift` until Task 12 removes its callers in `appleApp/ios/UI/Screen/GalleryDetailScreen.swift` and `appleApp/macos/UI/Screen/GalleryDetailScreen.swift`.

- [ ] **Step 4: Build Kotlin Apple framework & verify `FlareAppleUI` / macOS compiles**

Run: `./gradlew :apple-shared:linkDebugFrameworkMacosArm64` and `cd appleApp && xcodegen generate && xcodebuild test -project Flare.xcodeproj -scheme MacTimelineTests -destination 'platform=macOS'`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add appleApp/Shared/ appleApp/macosTests/
git commit -m "feat(apple-ui): add TranslationBarView and integrate across SwiftUI timeline, profile, article, and manga components"
```

---

### Task 11: iOS UIKit `TranslationBarUIView` & UIKit Timeline Integration (`appleApp/ios`)

**Files:**
- Create: `appleApp/ios/UI/Component/Status/TranslationBarUIView.swift`
- Modify: `appleApp/ios/UI/Component/Status/TimelineUIView.swift`
- Modify: `appleApp/ios/UI/Component/Status/StatusUIKitView.swift`
- Modify: `appleApp/ios/UI/Component/Status/StatusTranslateUIView.swift` (strip translation UI/presenters, keep detail-only TLDR)
- Modify: `appleApp/ios/UI/Component/Status/ReplyPreviewUIView.swift`
- Modify: `appleApp/ios/UI/Component/Status/FeedUIView.swift`
- Modify: `appleApp/ios/UI/Component/Status/StatusUIKitLeaves.swift` (remove `TranslateStatusStateView`)
- Test: `appleApp/iosTests/TranslationBarUIViewTests.swift`

**Interfaces:**
- Consumes: `TranslationBarState`, `TranslationBarFormatting` (Task 10), `TimelineHeightProviding`
- Produces:
  - `final class TranslationBarUIView: UIView, TimelineHeightProviding` with `configure(state: TranslationBarState, preferredContentSizeCategory: UIContentSizeCategory, onTap: @escaping () -> Void)`, deterministic `timelineHeight(for width: CGFloat) -> CGFloat?`, and `prepareForPoolRemoval()`.

- [ ] **Step 1: Write failing iOS unit tests in `appleApp/iosTests/TranslationBarUIViewTests.swift`**

Verify:
- `TranslationBarUIView.timelineHeight(for: 320)` returns positive deterministic height matching `layoutSubviews()` for all 4 states (`.idle`, `.translating`, `.translated`, `.failed`) and scales with `preferredContentSizeCategory`.
- Tapping in `.idle`, `.translated`, `.failed` invokes `onTap`; tapping in `.translating` does NOT invoke `onTap`.
- `StatusUIKitView` includes `TranslationBarUIView` in height calculation when `showTranslate == true` and `translationBar != nil`, excludes it when `showTranslate == false`, and does NOT trigger post tap navigation when the touch lands inside `TranslationBarUIView`.
- `FeedUIView` includes `TranslationBarUIView` above title and intercepts tap without opening the article URL.

- [ ] **Step 2: Implement `TranslationBarUIView.swift` and update UIKit timeline views**

- `TranslationBarUIView.swift`:
  - Subviews: leading `UIImageView` (FontAwesome `.language` or `.triangleExclamation`) OR `UIActivityIndicatorView(style: .medium)` scaled down for `.translating`, + single-line `UILabel` (`.caption1` scaled to `preferredContentSizeCategory`, `TranslationBarFormatting.label(for: state)`), + `UITapGestureRecognizer` (disabled in `.translating`).
  - Colors: `.tintColor` (`.idle`/`.translated`), `.flarePostSecondaryLabel` (`.translating`), `.systemRed` (`.failed`).
  - Implement `timelineHeight(for width:)` and `layoutSubviews()` using identical frame math (zero AutoLayout).
- `StatusUIKitView.swift`:
  - Remove header `TranslateStatusStateView` configuration and sizing.
  - Add pooled `private var translationBarViewStorage: TranslationBarUIView?`.
  - In `buildContentColumnList(data:)`: if `showTranslate`, `let bar = data.translationBar`, configure and append `translationBarView` right after `replyToContainer` and directly before CW / body text.
  - Ensure `shouldOpenPostOnTap` / gesture delegate ignores touches inside `TranslationBarUIView` (`touchedView.firstSuperview(of: TranslationBarUIView.self) != nil`).
  - Simplify `StatusTranslateUIView` call site: only attach when `isDetail && showTranslate && aiTldrEnabled && data.content.original.isLongText` (no `TranslatePresenter`, no translation button).
  - Pass `showTranslate` into `ReplyPreviewUIView.Configuration`.
- `StatusTranslateUIView.swift`:
  - Remove `translateButton`, `contentTranslation`, `contentWarningTranslation`, `translationPresenter`, `contentWarningPresenter`, leaving only `tldrButton` + `summaryResult` + `summaryPresenter`.
- `ReplyPreviewUIView.swift`:
  - Add `TranslationBarUIView` to `ReplyPreviewRowView` directly below header row and above `bodyViews`; ignore row tap gesture when touch lands in `TranslationBarUIView`.
- `TimelineUIView.swift` & `FeedUIView.swift`:
  - Remove header `translation: TranslateStatusStateView` from `FeedUIView`.
  - Pass `showTranslate` from `TimelineUIView` into `FeedUIView.configure(data:showTranslate:showOriginalWithTranslation:)`.
  - Add `translationBar: TranslationBarUIView` directly below header and above `titleLabel`; render `data.visibleTitle(showOriginal:)` and `data.visibleDescription(showOriginal:)`; ensure `FeedUIView`'s `UITapGestureRecognizer` delegate ignores touches inside `TranslationBarUIView`.
- `StatusUIKitLeaves.swift`: remove `TranslateStatusStateView` once unreferenced.
- Verify `GalleryTimelinePagingView.swift` (`GalleryPostTileUIView`) does not render `TranslationBarUIView`.

- [ ] **Step 3: Regenerate Xcode project & run iOS unit tests**

Run: `./gradlew :apple-shared:linkDebugFrameworkIosSimulatorArm64` and `cd appleApp && xcodegen generate && xcodebuild test -project Flare.xcodeproj -scheme iOS -only-testing:iOSTests/TranslationBarUIViewTests -destination 'platform=iOS Simulator,name=iPhone 16'`
Expected: PASS

- [ ] **Step 4: Commit**

```bash
git add appleApp/ios/ appleApp/iosTests/
git commit -m "feat(ios-uikit): add TranslationBarUIView and integrate into UIKit timeline views"
```

---

### Task 12: iOS & macOS Detail Screens (Gallery, Manga, RSS incl. macOS `WKWebView` Injection) & Final Cleanup

**Files:**
- Modify: `appleApp/ios/UI/Screen/GalleryDetailScreen.swift`
- Modify: `appleApp/macos/UI/Screen/GalleryDetailScreen.swift`
- Modify: `appleApp/ios/UI/Screen/MangaDetailScreen.swift`
- Modify: `appleApp/macos/UI/Screen/MangaDetailScreen.swift`
- Modify: `appleApp/ios/UI/Screen/RssDetailScreen.swift`
- Modify: `appleApp/macos/UI/Screen/RssScreen.swift`
- Delete: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/GalleryTranslationButton.swift`
- Modify/Delete: `shared/src/commonMain/kotlin/dev/dimension/flare/ui/presenter/status/TranslatePresenter.kt` (if zero production callers remain, delete it and migrate any plugin-only coverage from `TranslatePresenterTest.kt` to `TranslationProviderTest` / `PreTranslationServiceTest`)
- Test: `appleApp/macosTests/MacRssTranslationBarHtmlTests.swift` (unit test the pure HTML generator for macOS RSS `TranslationBar` injection across all 4 states + `nil`)

**Interfaces:**
- Consumes: `TranslationBarView`, `TranslationBarFormatting` (Task 10), `GalleryDetailPresenterState.translationBar` / `onTranslationBarClick()`, `RssDetailTranslatePresenterState.translationBar`, `MangaTranslatePresenterState.translationBar` (Task 6)
- Produces: Complete parity across all iOS and macOS detail screens, including inline HTML `TranslationBar` in macOS `MacRssHtmlWebView`.

- [ ] **Step 1: Write failing unit test for macOS RSS HTML `TranslationBar` builder in `MacRssTranslationBarHtmlTests.swift`**

Verify pure helper `MacRssTranslationBarHTML.render(state: TranslationBarState?) -> String`:
- Returns `""` when `state == nil`.
- For `.idle`, emits `<a href="flare-translate://toggle" ...>` containing `"Show translation"` / localized label.
- For `.translating`, emits non-clickable element with spinner markup and `"Translating…"`.
- For `.translated`, emits `<a href="flare-translate://toggle" ...>` containing `TranslationBarFormatting.label(for: state)`.
- For `.failed`, emits `<a href="flare-translate://retry" ...>` containing `"Translation failed, tap to retry"` with error styling.
- HTML-escapes any special characters in the formatted language display name.

- [ ] **Step 2: Update all 6 iOS & macOS detail screen files and delete `GalleryTranslationButton.swift`**

- **GalleryDetailScreen (iOS & macOS)**:
  - Remove `GalleryTranslationButton` from iOS navigation bar toolbar, iOS info-sheet toolbar, and macOS toolbar; delete `GalleryTranslationButton.swift`.
  - Pass `translationBar: presenter.state.translationBar` and `onTranslationBarClick: presenter.state.onTranslationBarClick` into the info card (`GalleryDetailInfoCard`), rendering `TranslationBarView` below `GalleryMetadataRow` and directly above `RichText(text: content)` (still renders when `detail.content == null` if `translationBar != null`).
- **MangaDetailScreen (iOS & macOS)**:
  - Remove toolbar `manga_translation_toggle` button on both iOS and macOS.
  - Update `hasSynopsisOrTags` condition to also include `translation?.translationBar != null`, and pass `translation` into `MangaSynopsisAndTagsCardView` so `TranslationBarView` appears above the synopsis (or above tags / standalone when title-only).
- **iOS `RssDetailScreen.swift`**:
  - Remove toolbar `rss-translation-toggle` button, standalone `ProgressView`, and `rss-translation-retry` button (keep Share & Summarize/TLDR toolbar buttons).
  - Directly below `Divider()` (and below expanded `TLDRTextView` + `Divider()` if `showTLDR`), and directly above `ProxyWebContent { HtmlWebView(...) }`, render `TranslationBarView(state: bar)` triggering `translation.retry()` on `.failed` and `translation.toggleTranslation()` on `.idle`/`.translated`.
- **macOS `RssScreen.swift`**:
  - Remove toolbar `rss-translation-toggle` button and `.overlay(alignment: .top)` progress/retry controls (keep Share & Summarize/TLDR popover).
  - Pass `translationBar: translation.translationBar`, `onToggleTranslation: translation.toggleTranslation`, and `onRetryTranslation: translation.retry` into `MacRssHtmlWebView`.
  - Prepend `MacRssTranslationBarHTML.render(state: translationBar)` at the top of the injected article body inside `htmlData(...)`, styled to match `TranslationBarView` in both light and dark mode (system accent color / secondary / systemRed, compact font size, CSS spinner for `.translating`, bottom margin before body).
  - In `MacRssHtmlWebView.Coordinator.webView(_:decidePolicyFor:decisionHandler:)`, intercept `targetURL.scheme == "flare-translate"`: host `"toggle"` calls `parent.onToggleTranslation?()`, host `"retry"` calls `parent.onRetryTranslation?()`, and call `decisionHandler(.cancel)`.
- **Dead-code check for `TranslatePresenter.kt`**:
  - Run `rg "TranslatePresenter" shared/ compose-ui/ app/ desktopApp/ appleApp/ feature/ --glob '!*Test*'`. If zero production callers remain, delete `TranslatePresenter.kt` and ensure plugin translation coverage lives in `PreTranslationService` / `TranslationProvider` tests.

- [ ] **Step 3: Run full cross-platform verification suite**

Run:
1. `./gradlew :shared:jvmTest :feature:subscription:jvmTest :compose-ui:jvmTest :desktopApp:test :app:testDebugUnitTest :shared:compileKotlinWasmJs`
2. `./gradlew :apple-shared:linkDebugFrameworkMacosArm64 :apple-shared:linkDebugFrameworkIosSimulatorArm64`
3. `cd appleApp && xcodegen generate && xcodebuild test -project Flare.xcodeproj -scheme MacTimelineTests -destination 'platform=macOS'`
4. `cd appleApp && xcodebuild test -project Flare.xcodeproj -scheme iOS -only-testing:iOSTests -only-testing:TimelineControllerTests -destination 'platform=iOS Simulator,name=iPhone 16'`
Expected: ALL PASS with zero regressions.

- [ ] **Step 4: Commit**

```bash
git add appleApp/ shared/
git commit -m "feat(apple): unify TranslationBar across iOS and macOS detail screens and clean up legacy controls"
```
