# 插件市场目录多语言（i18n）支持设计

日期：2026-12-22
状态：已确认（Approved）

---

## 1. 背景与意图（Intent & Why）

目前 Flare 插件市场（Plugin Marketplace / Plugin Hub）页面自身的壳子文案已在 Android、Desktop 和 Apple（iOS / macOS）完成了多语言本地化，但市场目录 [index.json](../../../docs/plugins/index.json) 中的插件条目内容（`name`、`description`）仍然是写死的单一纯字符串（目前全为中文）。这导致非中文用户在浏览和搜索插件市场时只能看到中文名称与简介，社区插件作者也无法通过自己仓库里的 `locales/*.json` 让插件在市场中自动展示多语言信息。

本次设计的目标是让插件市场目录支持多语言展示与跨语言搜索，采用**混合维护模式**：既支持通过现有 CI 定时任务从各插件仓库的 `manifest.json` 与 `locales/*.json` 自动提取多语言信息，也允许 Flare 维护者在独立覆盖文件中手工补充或改写指定插件/语言的文案，同时严格保持对已发布旧版客户端的向后兼容。

---

## 2. 目标、非目标与反目标（Goals, Non-Goals, Anti-Goals）

### Goals
1. **向后兼容的目录协议**：`docs/plugins/index.json` 保持 `schemaVersion: 1` 与顶层 `name` / `description` 字符串，新增可选的 `defaultLocale` 与 `localizations` 字段，旧版客户端因启用 `ignoreUnknownKeys = true` 可无缝忽略新字段继续运行。
2. **混合多语言维护流水线**：
   - 新增独立手工覆盖文件 `.github/plugin-catalog-overrides.json`（位于 `docs/` 之外，不随 GitHub Pages 暴露）。
   - 扩展 `.github/scripts/update_plugin_catalog.py`，在同步插件最新稳定 tag 时从其 `manifest.json` + `locales/*.json` 自动提取 `name` / `description` 多语言，再叠加手工覆盖文件合并写入 `docs/plugins/index.json`（覆盖文件优先）。
   - 扩展 `.github/scripts/sync_plugin_catalog_pr.py`，在自动同步 PR 的差异检测、失败保留和 PR 变更摘要中完整覆盖 `defaultLocale` 与 `localizations`。
   - 同步更新 `.github/workflows/static.yml` 与 `.github/workflows/update-plugin-catalog.yml`。
3. **跨平台一致的本地化解析**：
   - 在 `feature/plugin` 共享层实现 BCP-47 locale 匹配与兜底，正确处理 Android/Desktop（如 `zh-CN`、`zh-TW`）与 Apple/插件规范（如 `zh-Hans-CN`、`zh-Hant-TW`、`zh-Hans`、`zh-Hant`）之间的中文书写系统互通。
   - `name` 与 `description` 各自独立解析，兜底顺序为：`当前用户 locale 候选链` → `en`（如有）→ `defaultLocale`（如有）→ 顶层 `name` / `description`。
4. **跨语言搜索**：`PluginMarketplaceStateV1.search(query)` 同时匹配顶层 `name`/`description`、所有已声明语言的 `localizations` 中的 `name`/`description`，以及 `id` 和 `searchableSource`（不匹配 locale 键名或图标 URL）。
5. **三端 UI 接入与初始数据**：
   - Android、Desktop、Apple（iOS & macOS）市场列表与无障碍标签统一展示解析后的本地化名称与简介，并跟随界面当前 locale 更新。
   - 在 `.github/plugin-catalog-overrides.json` 中为现有 3 个插件（`dev.maxlec.zhihu`、`dev.maxlec.tieba`、`dev.maxlec.reddit`）补充英文与简体中文初始翻译，并同步生成到 `docs/plugins/index.json`。

### Non-Goals
- **插件安装确认弹窗（`PluginInstallReviewV1`）的 i18n 改造**：安装预览弹窗基于下载后的插件包，不在本次市场目录改造范围内。
- **Web 端（`web/`）**：Web 端当前无插件市场页面，本次不新增。
- **按语言拆分成多个静态文件**：不拆分 `docs/plugins/locales/<lang>.json`。
- **支持通过覆盖文件显式删除/屏蔽插件仓库同步出来的某条语言**：v1 覆盖文件仅支持新增或覆盖非空 `name` / `description` / `defaultLocale`，暂不引入墓碑/删除语义。
- **插件市场分类、标签或截图等新元数据字段**：本次仅聚焦 `name` 与 `description` 的 i18n。

### Anti-Goals
- **不得破坏已发布的旧版 Flare 客户端**：不得升级 `schemaVersion` 为 2，不得将顶层 `name`/`description` 改为对象或置空。
- **不得把未声明语言的字面量误标成英文**：若插件 `manifest.json` 未显式声明 `defaultLocale` 且无 `locales/*.json`，CI 不得自动把字面量 `name`/`description` 写进 `localizations["en"]`。
- **不得因为单个无效的本地化字段导致整个市场目录加载失败**：客户端对可选的 `defaultLocale` / `localizations` 必须做宽容清洗（与现有 `version` / `updatedAt` 策略一致），而 CI 侧对覆盖文件和输出目录做严格校验。
- **不得在同步脚本中检出或执行第三方插件代码**：继续保持 `update_plugin_catalog.py` 的 bare partial clone（`--filter=blob:none`）与大小/数量上限安全模型。

---

## 3. 约束（Constraints）

1. **客户端硬性限制**（见 `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplace.kt`）：
   - `CATALOG_URL = "https://flareapp.moe/plugins/index.json"`，`MAX_CATALOG_BYTES = 1 MiB`（`1_048_576` 字节）。
   - `schemaVersion == 1`，`plugins.size <= 500`。
   - 顶层 `name`：`isNotBlank() && length <= 128 && none(Char::isISOControl)`；顶层 `description`：`isNotBlank() && length <= 4096`。
   - 本地缓存路径 `plugin-marketplace-v1/catalog.json` 存有旧版本已序列化的 `CachedCatalog`，新模型新增字段必须带默认值（`null` / `emptyMap()`），确保升级后旧缓存可无损反序列化。
2. **插件包多语言限制**（见 `FppArchiveReader.kt`、`PluginPackageValidator.kt`、`PluginTextV1.kt`）：
   - 合法 locale 标签格式：`[A-Za-z]{2,8}(?:-[A-Za-z0-9]{1,8})*`。
   - 单插件最多 `32` 个 locale 文件（`FppLimits.MAX_CATALOG_COUNT`），单文件最大 `256 KiB`（`FppLimits.MAX_CATALOG_BYTES`）。
   - `manifest.json` 中 `name`（必填）与 `description`（可选）均采用 `PluginTextV1`：可以是字符串字面量，也可以是 `{"key": "...", "fallback": "..."}` 对象。
3. **KMP → Swift 互操作**：
   - Kotlin `data class` 主构造函数的默认参数不会自动生成 Swift 默认实参；更新 `PluginMarketplaceEntryV1` 字段后，需要同步更新 Swift 侧所有构造点（当前仅在 `appleApp/macosTests/PluginMarketplaceViewTests.swift` 和 `appleApp/iosControllerTests/PluginMarketplaceLayoutTests.swift`）。
   - `Locale` 对象在 Apple 端标记为 `@HiddenFromObjC`，SwiftUI 视图应通过 `@Environment(\.locale)` 获取当前 locale 标识符并传入 Kotlin 解析方法。
4. **GitHub Pages 与 PR 同步约束**：
   - `static.yml` 将整个 `./docs` 目录上传为 Pages 产物，因此手工覆盖文件不能放在 `docs/` 下。
   - `sync_plugin_catalog_pr.py` 仅追踪和提交单个 `docs/plugins/index.json` 文件。

---

## 4. 方案对比与选型（Approaches）

在确定采用**混合维护模式**（插件仓库自动同步 + Flare 仓库手工覆盖）后，我们对比了三种实现方案：

| 方案 | 核心做法 | 主要权衡 |
|------|----------|----------|
| **方案 1（已选）**：单文件内联 + 独立手工覆盖文件 | 对外只发布 `docs/plugins/index.json`（`schemaVersion: 1`，新增可选 `defaultLocale` 与 `localizations`）；在 `docs/` 外维护 `.github/plugin-catalog-overrides.json`，由 `update_plugin_catalog.py` 合并插件仓库翻译与手工覆盖后写回 `index.json`。 | 协议最干净（客户端只处理一份合并后的 `localizations`），单次请求/缓存，天然支持跨语言搜索，`sync_plugin_catalog_pr.py` 继续单文件同步；代价是仓库多一份覆盖文件，且单文件需受 1 MiB 上限约束（当前 3 个插件仅 ~1.5 KB，短期远无压力）。 |
| **方案 2**：全放进 `docs/plugins/index.json`（双字段区分手工与同步） | 在 `index.json` 内并存 `localizations`（手工）与 `syncedLocalizations`（CI 同步），客户端自行合并。 | 全仓库仍只有单一文件、不易改错位置；但把 CI 维护机制泄漏进公开协议和客户端模型，被覆盖语言在传输中重复存储两份。 |
| **方案 3**：按语言拆分成多文件（`index.json` + `docs/plugins/locales/<lang>.json`） | `index.json` 声明可用语言列表，客户端按当前语言额外请求并缓存对应语言文件。 | 极大规模（数百插件 × 数十语言）下带宽最省；但客户端网络/缓存/切语言重拉复杂度大增，默认失去跨语言搜索，且需重构 `sync_plugin_catalog_pr.py` 的单文件模型。 |

用户已确认采用 **方案 1**。

---

## 5. 详细设计

### 5.1 发布目录协议（`docs/plugins/index.json`）

保持 `schemaVersion: 1`，每个插件条目在现有字段基础上增加两个**可选**字段：

```json
{
  "schemaVersion": 1,
  "plugins": [
    {
      "id": "dev.maxlec.zhihu",
      "name": "知乎",
      "description": "知乎热榜、推荐、关注动态与回答/文章详情",
      "defaultLocale": "zh-Hans",
      "localizations": {
        "en": {
          "name": "Zhihu",
          "description": "Zhihu hot list, recommendations, following feed, and answer/article details"
        },
        "zh-Hans": {
          "name": "知乎",
          "description": "知乎热榜、推荐、关注动态与回答/文章详情"
        }
      },
      "repository": "https://github.com/anamaxlec/flare-zhihu-plugin",
      "icon": "https://raw.githubusercontent.com/anamaxlec/flare-zhihu-plugin/557b6195db413fecc65468195c6646c668b64d64/assets/icon.png",
      "version": "0.3.0",
      "updatedAt": "2026-12-12",
      "commitSha": "491d9f4da7f0015c2b910104ea507492c0b2c9eb"
    }
  ]
}
```

字段约定：
- `name`、`description`（顶层）：继续由人工在 `docs/plugins/index.json` 中维护，`update_plugin_catalog.py` **不修改**它们；既供旧版客户端展示，也作为新客户端的最终兜底。
- `defaultLocale`（可选字符串）：合法 BCP-47 locale 标签；若缺失或为空则省略该键。
- `localizations`（可选对象）：键为合法 BCP-47 locale 标签（按不区分大小写的字典序稳定排序输出，最多 32 个），值为 `{"name"?: string, "description"?: string}`；对象内省略缺失字段，若某语言下 `name` 与 `description` 均为空则不输出该语言；若整个 `localizations` 为空则省略该键。

### 5.2 手工覆盖文件（`.github/plugin-catalog-overrides.json`）

```json
{
  "schemaVersion": 1,
  "plugins": {
    "dev.maxlec.zhihu": {
      "defaultLocale": "zh-Hans",
      "localizations": {
        "en": {
          "name": "Zhihu",
          "description": "Zhihu hot list, recommendations, following feed, and answer/article details"
        },
        "zh-Hans": {
          "name": "知乎",
          "description": "知乎热榜、推荐、关注动态与回答/文章详情"
        }
      }
    }
  }
}
```

规则与严格校验（在 `update_plugin_catalog.py` 中强制执行，非法配置直接报错退出）：
- `schemaVersion` 必须为 `1`。
- `plugins` 必须为对象，键为 `pluginId`，且每个 `pluginId` **必须存在于 `docs/plugins/index.json` 中**（防止删除插件后遗留孤立覆盖项）。
- 每条记录只允许包含 `defaultLocale`（可选，合法 BCP-47 标签）与 `localizations`（可选对象）。
- `localizations` 中每个键必须为合法 BCP-47 标签且不得大小写重复，且单个插件在覆盖文件自身内最多声明 32 个 locale；值必须为对象，仅允许 `name` 和 `description` 键，至少包含其中之一：
  - `name`：非空字符串，长度 ≤ 128，不含 ISO 控制字符（与客户端一致：`ord(c) < 32` 或 `0x7F <= ord(c) <= 0x9F`）。
  - `description`：非空字符串，长度 ≤ 4096。
- **超限处理（我的决策）**：
  - 覆盖文件自身不合法（如未知 `pluginId`、非法 BCP-47 标签、单插件覆盖超过 32 个 locale、字段越界）时，`update_plugin_catalog.py` 直接报错退出（非零退出码）。
  - 当插件仓库同步的 locale 与覆盖文件合并后总数超过 32 个时，**优先保留覆盖文件的全部 locale**，剩余配额按归一化键字典序保留仓库同步的 locale，并对丢弃的多余同步 locale 向 `stderr` 打印告警——避免第三方仓库新增语言意外阻塞 `static.yml` 全站发布。
  - 序列化后的整个 `docs/plugins/index.json` 不得超过 `1_048_576` 字节（1 MiB），超限时报错退出以防止部署会被客户端拒绝的目录。

- **日常维护流程（我的决策）**：支持**仅修改 `.github/plugin-catalog-overrides.json` 提交到 `master`**（无需手工重新拉取所有插件仓库同步 `docs/plugins/index.json`），`static.yml` 会立即合并发布到 GitHub Pages，`update-plugin-catalog.yml` 随后自动开 PR 将结果写回 `docs/plugins/index.json`；同时也完全兼容本地跑完脚本后同时提交两个文件。因此 `test_update_plugin_catalog.py` 仅校验仓库内真实 `.github/plugin-catalog-overrides.json` 自身的格式与 `pluginId` 存在性，不断言其与已签入 `docs/plugins/index.json` 的值完全相等（防止仅改覆盖文件时阻塞 `static.yml`）。

> **初始数据（本次一并提交）**：在 `.github/plugin-catalog-overrides.json` 中为当前 3 个插件配置初始 `en` 与 `zh-Hans` 覆盖（并运行同步生成到 `docs/plugins/index.json`）：
> - `dev.maxlec.zhihu`：`defaultLocale: "zh-Hans"`，补充 `en`（`Zhihu` / `Zhihu hot list, recommendations, following feed, and answer/article details`）与 `zh-Hans`（同当前中文文案）。
> - `dev.maxlec.tieba`：`defaultLocale: "zh-Hans"`，补充 `en`（`Baidu Tieba` / `Read-only Baidu Tieba browsing with guest access, forum/post search, and nested comment replies (requires Flare 1.8.1+)`）与 `zh-Hans`（同当前中文文案）。
> - `dev.maxlec.reddit`：`defaultLocale: "en"`，补充 `en`（`Reddit` / `Read-only Reddit browsing: home, popular, subscribed communities, sorted and nested comments, search, profiles, and notifications`）与 `zh-Hans`（同当前中文文案）。

### 5.3 CI 同步与 PR 自动化（`.github/scripts/` 与 `.github/workflows/`）

#### 5.3.1 `update_plugin_catalog.py`
1. **CLI 参数**：新增可选参数 `--overrides <path>`（不传时不叠加覆盖；在 `static.yml` 和 `update-plugin-catalog.yml` 中显式传入 `--overrides .github/plugin-catalog-overrides.json`）。
2. **从插件仓库提取多语言（`package_metadata`）**：
   - 在已读取的 `manifest.json` 基础上，检查：
     - `raw_default_locale`：`manifest.get("defaultLocale")`（若存在且为合法 BCP-47 标签则记录，否则记为 `None`）。
     - 解析 `manifest.get("name")` 与 `manifest.get("description")`：区分字面量字符串（Literal）与本地化引用 `{"key": str, "fallback": str}`（Localized）。
   - **仅当 `name` 或 `description` 至少有一个是 Localized 对象时**，使用 `git ls-tree -l {commit} -- {prefix}locales/` 列出 `{prefix}locales/` 下的文件：
     - 仅处理直接子级 regular blob（跳过目录、symlink 及嵌套子路径）、文件名满足 `<locale>.json` 且 `<locale>` 为合法 BCP-47 标签的文件。
     - 安全上限：若合法 locale 文件数量 > 32，或存在大小 > 256 KiB 的文件，跳过/忽略越界项并向 `stderr` 打印告警（不因第三方仓库多放了无用 locale 导致版本同步失败，但也不读取超大 blob）。（注：这是我的默认决策：单条非法 locale 文件或非法字段跳过并告警，保证版本同步韧性。）
     - 读取合法 locale JSON（要求顶层为 dict），从中分别提取 `name_key`（满足 name 合法性）和 `description_key`（满足 description 合法性）。
   - **默认语言兜底合成规则（避免误标语言）**：
     - 若 `manifest.json` **显式声明了合法 `defaultLocale`**，且该语言在已提取的 `locales/*.json` 中缺失 `name` 或 `description`，则用对应的 Literal 值或 Localized `fallback` 补齐该 `defaultLocale` 下的缺失字段。
     - 若 `manifest.json` **未显式声明 `defaultLocale`**：
       - 若存在 `locales/*.json` 提取结果，仅当其中包含 `en`（不区分大小写）时将 `defaultLocale` 设为 `"en"`（与 `PluginManifestV1` 默认值一致），否则 `defaultLocale` 为 `None`；
       - 若没有任何 `locales/*.json`（纯字面量 manifest），**不**合成 `"en"` 条目，同步出的 `localizations` 为空、`defaultLocale` 为 `None`。
3. **合并规则（synced + overrides）**：
   - 合并键为大小写归一化后的 locale 标签（`tag.replace("_", "-").lower()`）。
   - 对每个 locale：先放 synced 的 `{name?, description?}`，再按字段叠加 override 的非空 `name` / `description`（两者独立覆盖，例如 override 只改 `description` 时保留 synced 的 `name`）；locale 键名优先采用 override 写法，否则保留仓库原写法。
   - `defaultLocale`：若 override 指定了 `defaultLocale` 则优先使用，否则使用 synced 的 `defaultLocale`。
   - 若合并结果中 `localizations` 为空则删除该键；`defaultLocale` 为 `None` 则删除该键。
4. **刷新失败时的回退行为**：
   - 将受刷新控制的字段扩展为 `REFRESHED_FIELDS = ("version", "updatedAt", "commitSha", "defaultLocale", "localizations")`。
   - 当某插件仓库拉取失败时：
     - 若 `use_published_fallback=True`（`static.yml`）：从上次发布的 `https://flareapp.moe/plugins/index.json` 读取该插件的 `REFRESHED_FIELDS`（兼容旧版线上 `index.json` 尚无 `defaultLocale`/`localizations` 的情况，缺失时视为未提供），再将本地 `--overrides` 叠加到 `defaultLocale` / `localizations` 上。
     - 若 `use_published_fallback=False`（`update-plugin-catalog.yml`）：保留仓库内已签入的 `REFRESHED_FIELDS`，再将本地 `--overrides` 叠加到 `defaultLocale` / `localizations` 上（确保修改覆盖文件后即使某插件仓库暂时不可达也不会丢失本地覆盖）。
   - 写出前检查最终序列化的 `index.json` 大小 ≤ `1_048_576` 字节，超限时报错退出。

#### 5.3.2 `sync_plugin_catalog_pr.py`
- 新增可选 CLI 参数 `--overrides <path>`（在 `update-plugin-catalog.yml` 中显式传入 `--overrides .github/plugin-catalog-overrides.json`），复用 `update_plugin_catalog.py` 的覆盖叠加逻辑。
- 将受刷新控制的字段拆分为两组独立判断：`RELEASE_FIELDS = ("version", "updatedAt", "commitSha")` 与 `LOCALIZATION_FIELDS = ("defaultLocale", "localizations")`，确保 `_preserve_pending_failed_entries` 在后续 cron 刷新某插件失败时：
  - 若 `merge_base` 与 `HEAD` 在 `RELEASE_FIELDS` 上一致，则保留未合并 PR 中的 `version`/`updatedAt`/`commitSha`（即使维护者刚在 `master` 上修改了翻译或覆盖文件也不会丢弃待合入的新版本）；
  - 若 `merge_base` 与 `HEAD` 在 `LOCALIZATION_FIELDS` 上一致，则保留未合并 PR 中的 `defaultLocale`/`localizations`；
  - 恢复完毕后，若传入了 `--overrides`，**重新将当前 `master` 的覆盖文件叠加到该条目的 `defaultLocale`/`localizations` 上**，保证仅改覆盖文件合入 `master` 后不会被旧 PR 分支中的旧文案回滚。
- `summarize_changes` 除了比较 `RELEASE_FIELDS` 外，也检测 `LOCALIZATION_FIELDS` 变化：
  - 若版本/提交已变化且翻译也变了，在现有变更行补充翻译变更提示；
  - 若仅翻译/默认语言发生变化，仍生成清晰条目（例如 `- **知乎** (\`dev.maxlec.zhihu\`): updated localizations (\`en\`, \`zh-Hans\`)`）。

### 5.4 KMP 共享模型、校验、解析与搜索（`feature/plugin`）

主要改动位于 `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/marketplace/PluginMarketplace.kt`（可将纯 locale 解析逻辑抽成同包 internal 文件保持清晰，由实现者决定）：

#### 5.4.1 数据模型
```kotlin
@Serializable
public data class PluginMarketplaceLocalizationV1(
    val name: String? = null,
    val description: String? = null,
)

@Serializable
public data class PluginMarketplaceEntryV1(
    val id: String,
    val name: String,
    val description: String,
    val repository: String,
    val icon: String,
    val version: String? = null,
    val updatedAt: String? = null,
    val commitSha: String? = null,
    val defaultLocale: String? = null,
    val localizations: Map<String, PluginMarketplaceLocalizationV1> = emptyMap(),
)
```
提供对外解析 API：
- `public fun localizedName(locale: String = Locale.language): String`
- `public fun localizedDescription(locale: String = Locale.language): String`

#### 5.4.2 校验与清洗（`validatedCatalog`）
- 顶层必填字段校验逻辑完全不变。
- 对可选的 `defaultLocale` 与 `localizations` 采用与 `version` / `updatedAt` 一致的**宽容清洗策略**：
  - `defaultLocale`：`takeIf { isValidLocaleTag(it) }`。
  - `localizations`：
    - 仅保留满足 `isValidLocaleTag(key)` 的条目，按 `key.lowercase()` 去重（保留首个），总数上限 `32`（`FppLimits.MAX_CATALOG_COUNT`）。
    - 条目内的 `name` 仅保留 `isNotBlank() && length <= 128 && none(Char::isISOControl)`，否则置为 `null`。
    - 条目内的 `description` 仅保留 `isNotBlank() && length <= 4096`，否则置为 `null`。
    - 若清洗后 `name == null && description == null`，丢弃该 locale 条目。
- 磁盘缓存（`readCache`）自动经过同一个 `validatedCatalog`，旧版已落盘的 `catalog.json` 因新增字段有默认值可直接兼容读取。

#### 5.4.3 BCP-47 Locale 匹配与兜底规则
1. **输入 locale 归一化**（复用/对齐 `normalizePluginInvocationLocale` 与 `normalizeAppleLocaleTag` 的清理逻辑）：
   - 去除首尾空白、去掉 `@...`（macOS ICU modifier）与 `.codeset`（如 `.UTF-8`）、将 `_` 转为 `-`、移除尾部 `POSIX`；若结果为空或 `C`/`POSIX` 或不满足 BCP-47 格式，则视为空（跳过用户候选链，直接进入后续兜底）。
   - 全部转小写用于匹配（目录中 `localizations` 的键同样以小写归一化形式索引）。
2. **单个标签针对目录键的匹配顺序 `resolveForTag(tag, normalizedLocalizations, field)`（我的决策：双向同文字系统互通）**：
   - 将 `tag` 按 `-` 拆分为 `parts`，提取 `language = parts[0]`、可选 `script`（4 位纯字母子标签，如 `hans`/`hant`）、可选 `region`（2 位纯字母或 3 位纯数字子标签，如 `cn`/`tw`/`hk`/`mo`/`sg`/`us`/`419`）。
   - **当 `language == "zh"` 时**：
     - 对**用户标签**与**目录中的所有 `zh-*` 键**都按同一规则推断文字系统：`inferredScript(t) = explicitScript ?: when (region) { "cn", "sg" -> "hans"; "tw", "hk", "mo" -> "hant"; else -> null }`。
     - 若用户标签推断出文字系统 `S`（`hans` 或 `hant`），依次查找首个含非空目标字段的目录键：
       1. 精确完整标签（如 `zh-hans-cn`、`zh-cn`、`zh-tw`、`zh-hk`）
       2. 显式文字系统标签 `zh-<S>`（如 `zh-hans` 或 `zh-hant`）
       3. 若用户标签同时带有 `script` 与 `region`：`zh-<region>`（如 `zh-hans-cn` → `zh-cn`、`zh-hant-tw` → `zh-tw`）
       4. 目录中其余**推断文字系统同样为 `S`** 的 `zh-*` 键（实现双向互通，例如 `zh-CN` / `zh-SG` / `zh-Hans-US` 可命中 `zh-Hans-CN` 或 `zh-CN`，`zh-TW` / `zh-HK` / `zh-Hant-US` 可命中 `zh-Hant-TW` 或 `zh-TW`；优先偏好典型区域键 `zh-cn`（`hans`）/ `zh-tw`（`hant`），其余按归一化键字典序确定性选取）
       5. 裸标签 `"zh"`（若目录中有）
     - 若用户标签为裸 `"zh"`（无 `script` 与 `region`），依次查找：`"zh"` → `"zh-hans"` → 其余 `inferredScript == "hans"` 的 `zh-*` 键（优先 `zh-cn`，其余字典序）。
     - **关键边界**：`hans` 与 `hant` 在用户候选链中**绝不跨文字系统互相匹配**（例如 `zh-TW` / `zh-Hant` 不会命中 `zh-Hans` / `zh-CN`，反之亦然），除非目录里显式写了通用 `"zh"`，或最终回落到 `defaultLocale` / 顶层兜底。
   - **当 `language != "zh"` 时**：
     - 依次查找首个含非空目标字段的目录键：
       1. 完整标签（如 `pt-br`、`sr-latn-rs`）
       2. 若有 `script`：`<language>-<script>`（如 `sr-latn`）
       3. 基础语种 `<language>`（如 `pt`、`en`、`ja`）
       4. 若目录中不存在上述任一精确/前缀键，但存在同基础语种的区域变体键（例如目录只写了 `en-US` 而用户是 `en` 或 `en-GB`），允许按同 `script` 优先、再按归一化键字典序命中首个 `<language>-*` 键。
3. **最终解析顺序（`name` 与 `description` 各自独立执行）**：
   1. 按用户 `locale` 展开的候选链依次查找非空字段；
   2. 若未命中，按 `"en"` 展开候选链查找（即优先命中 `en`，若无则 `en-*`）；
   3. 若未命中且 `defaultLocale != null`，按 `defaultLocale` 展开候选链查找；
   4. 若仍未命中，返回顶层 `entry.name` / `entry.description`。

#### 5.4.4 跨语言搜索（`PluginMarketplaceStateV1.search`）
将 `search(query)` 扩展为匹配以下任意字段（忽略大小写子串匹配，保持原排序）：
- `entry.name`、`entry.description`
- `entry.localizations.values` 中所有非空 `name` 与 `description`
- `entry.id`、`entry.searchableSource`

明确**不**匹配：`localizations` 的 locale 键名（例如搜索 `"en"` 不应误命中仅因包含英文翻译的插件）、`defaultLocale`、`icon` URL。

### 5.5 三端 UI 展示

三端均只替换条目显示文本及「更多」按钮的无障碍标签，不改页面结构与交互：

| 平台 | 文件 | Locale 来源 | 替换点 |
|------|------|-------------|--------|
| **Android** | `app/src/main/java/dev/dimension/flare/ui/screen/settings/AndroidPluginManagementScreen.kt` | `LocalConfiguration.current.locales[0].toLanguageTag()`（若列表为空则回退 `Locale.language`） | `PluginListRow` 的 `name` / `description`、`EllipsisVertical` 的 `contentDescription` |
| **Desktop** | `desktopApp/src/main/kotlin/dev/dimension/flare/ui/screen/settings/DesktopPluginManagementScreen.kt` | `java.util.Locale.getDefault().toLanguageTag()`（与同文件 `PluginReleaseInfo` 一致） | `PluginListCard` 的 `name`、`description` 文本、`EllipsisVertical` 的 `contentDescription` |
| **Apple (iOS & macOS)** | `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/PluginManagementView.swift` | `@Environment(\.locale)` 的 `locale.identifier`（在 SwiftUI 中通过 `PluginMarketplaceRow` 读取；若归一化后为空/POSIX 则由辅助方法回退系统语言） | `PluginMarketplaceRow` 中的 `pluginListRow(name: ...)`、`description` 文本及 `repositoryMenu` 的 `.accessibilityLabel` |

---

## 6. 测试策略与验证范围

1. **Python CI 脚本测试**（`.github/scripts/test_update_plugin_catalog.py`、`.github/scripts/test_sync_plugin_catalog_pr.py`）：
   - `manifest.json` + `locales/*.json` 提取：Localized 对象、Literal + Localized 混合、纯 Literal 且无 `defaultLocale`（确认不生成假 `en`）、显式 `defaultLocale` 兜底、超过 32 个文件或单文件 > 256 KiB 的安全边界。
   - 覆盖文件合并：单字段覆盖（只改 `description` 保留 synced `name`）、大小写不敏感 locale 合并、覆盖新增仓库没有的语言、`defaultLocale` 覆盖、非法覆盖（未知 pluginId、非法 locale、超长/控制字符 name）报错拦截。
   - 刷新失败回退：有无 `--no-published-fallback` 时都保留已有同步字段且继续生效本地覆盖。
   - 同步 PR 脚本：`defaultLocale` / `localizations` 变更触发 PR 摘要输出、刷新失败时独立保留 PR 分支中的版本更新与翻译更新，并在保留后重新叠加 `master` 最新的 `--overrides`（确保仅改覆盖文件合入 `master` 后不会被旧 PR 回滚）。
   - 对仓库真实 `.github/plugin-catalog-overrides.json` 的结构与 `pluginId` 存在性校验（不断言其与签入 `docs/plugins/index.json` 值完全一致，确保仅改覆盖文件不会阻塞 `static.yml`）。
2. **Kotlin 单元测试**（`feature/plugin/src/jvmTest/.../PluginMarketplaceTest.kt`）：
   - `checkedInCatalogUsesTheSameValidationAsDownloadedCatalogs` 验证签入的 `docs/plugins/index.json` 含 `localizations` 且能解析出英文与中文。
   - Locale 匹配矩阵：`zh-CN` / `zh-SG` / `zh-Hans-US` ↔ `zh-Hans` / `zh-Hans-CN`、`zh-TW` / `zh-HK` / `zh-MO` / `zh-Hant-US` ↔ `zh-Hant` / `zh-Hant-TW`、繁简不互相误命中、非中文区域回退（`pt-BR`→`pt`、`en-GB`→`en-US`）、未命中母语时优先 `en` → 再 `defaultLocale` → 再顶层兜底、`name`/`description` 独立回退。
   - 宽容清洗：非法 `defaultLocale`、非法 locale key、空白/超长/含控制字符的本地化字段、超过 32 个 locale 均不导致整个目录失效。
   - 旧版磁盘缓存（无 `defaultLocale`/`localizations` 字段）兼容读取。
   - 跨语言搜索：英文与中文关键词双向命中、不命中 locale key（如搜 `"en"` 或 `"zh-Hans"` 不误命中）。
3. **三端 UI 测试**：
   - Android (`PluginMarketplaceScreenTest.kt`)、Desktop (`DesktopPluginManagementScreenTest.kt`)、Apple (`PluginMarketplaceViewTests.swift`、`PluginMarketplaceLayoutTests.swift`)：更新构造调用，并补充按不同 locale 展示对应本地化名称/简介（含无障碍标签）的断言。

---

## 7. 留给实现者决定的细节（Left to the Builder）

- Kotlin 侧是否将 BCP-47 匹配与清洗逻辑拆到同包 `PluginMarketplaceLocalization.kt` 文件，或直接放在 `PluginMarketplace.kt` 内。
- Apple 侧获取有效 locale identifier 的具体辅助函数组织方式（确保当 `@Environment(\.locale).identifier` 为空或 `POSIX` 时可安全退回系统 `Locale.preferredLanguages` / 默认行为）。
- `update_plugin_catalog.py` 输出 JSON 的字段顺序（保持与现有 `docs/plugins/index.json` 风格一致，且每次运行输出完全确定无无意义 diff）。
- 现有测试中涉及 `PluginMarketplaceEntryV1` 构造的签名同步方式。
