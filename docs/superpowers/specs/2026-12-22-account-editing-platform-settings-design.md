# 账号编辑与平台账号设置体系设计

日期：2026-12-22
状态：已确认（Approved）

---

## 1. 背景与意图（Intent & Why）

当前 Flare 在账号资料编辑和账号级设置两方面存在明显缺口和特例耦合：
- **没有账号资料编辑能力**：用户自己的 Profile 页（`isMe == true`）既没有「编辑资料」按钮，也没有账号设置入口；修改昵称、简介、头像、头图、自定义资料字段或隐私开关都必须跳出 Flare 去各平台官方客户端操作。
- **平台账号设置入口硬编码**：目前只有 Nostr 的 Relay 管理作为特例存在，通过静态枚举 `PlatformCapability.RelayManagement` 和 `UiAccount.supportsRelayManagement` 在 Android（`AccountsScreen.kt`）、Desktop（`SettingsScreen.kt`）、iOS（`AccountManagementScreen.swift`）三端菜单里写死分支判断，无法自然承载更多平台设置或插件账号设置。
- **平台差异与运行时账号状态无法表达**：不同社交平台支持编辑的资料字段、字数/图片约束、媒体上传方式各不相同；同一平台的不同账号在运行时能力也不同（例如 Nostr 只读 `npub` 账号只能管理本地 Relay，不能签发 kind 0 修改资料；插件账号由登录/重协商决定能力子集）。

本次设计的目标是建立一套**运行时能力驱动、平台自主声明的「账号编辑 + 账号设置」体系**：
1. 用户可以从 **「设置 → 账号管理」的账号菜单** 以及 **自己的 Profile 页面** 两个入口进入统一的账号编辑/设置页；
2. 每个内置平台和外部插件自行声明自己支持编辑哪些资料内容（标准头部资料槽位 + 声明式扩展字段）以及挂载哪些账号级设置/子页面入口；
3. 首期以统一架构覆盖 **Mastodon（含 Pleroma）、Misskey、Bluesky、Nostr、X（XQT）** 5 个内置平台以及 **插件系统（`feature/plugin`）**，同时把 Nostr 的 Relay 管理迁移进该体系并移除硬编码特例。

---

## 2. 目标、非目标与反目标（Goals, Non-Goals, Anti-Goals）

### Goals
1. **统一运行时能力契约**：在 `shared` 的 `DataSourceCapabilitySet` 中新增 `accountSettings: AccountSettingsCapability?`，区分「无需拉取远端即可同步获知的入口可用性 + 静态设置入口」与「进入页面后按需加载/提交的可编辑资料草稿」。
2. **混合分层模型（方案 A）**：
   - **顶部标准视觉资料区**：平台声明是否支持并配置约束的 4 个核心槽位 —— `Banner`、`Avatar`、`DisplayName`、`Bio`，4 个原生端以社交主页头部预览形态渲染。
   - **声明式扩展字段区（随「保存」统一提交）**：支持 `Text`（普通/URL/日期）、`Toggle`、`KeyValueList`、`SingleSelect` 4 类字段，按分组（`AccountEditSection`）展示。
   - **账号设置入口区（独立跳转/操作）**：支持 `AccountSettingEntry.Navigation`（首期包含 `NostrRelays`、`PluginSettingsPage`、`ExternalUrl`），并预留未来扩展即时开关/操作型设置项的能力。
3. **双入口覆盖与自适应文案**：
   - **个人 Profile 页（`isMe == true`）**：在 `ProfileHeader` 原「关注按钮」所在位置（`headerTrailing`）显示入口按钮；若支持资料编辑显示「编辑资料 / Edit profile」，若仅支持账号设置（如只读 Nostr）显示「账号设置 / Account settings」，两者都不支持则不显示。
   - **设置 → 账号管理**：在每个可用账号的操作菜单中提供统一入口（替换原 Android/Desktop/iOS 硬编码的 `Manage relays` 项），无能力账号不显示该项。
4. **5 个内置平台完整常用资料接入**：
   - **Mastodon（含 Pleroma）**：头像、头图、昵称、简介原文、自定义资料字段（键值对）、`locked` / `bot` / `discoverable`、默认发帖可见性与默认敏感标记。
   - **Misskey**：头像、头图、昵称、简介、位置、生日、自定义资料字段、`isLocked` / `isBot` / `isCat` / `isExplorable` / `hideOnlineStatus` / `alwaysMarkNsfw`。
   - **Bluesky**：头像、头图、昵称、简介（先 `getRecord` 再合并 `putRecord` + `swapRecord`，保留未知字段）。
   - **Nostr**：始终暴露 Relay 管理入口；可签名账号额外支持头像/头图（支持 Blossom 上传与 URL 输入）、显示名、短名 `name`、简介 `about`、网站、NIP-05、Lightning 地址 `lud16`、代词 `pronouns`、`bot` 标记（保留原有 kind 0 未知 JSON 字段）。
   - **X（XQT）**：头像（上传）、头图（上传/移除）、昵称（非空）、简介、位置、网站（编辑态回显 `expanded_url`）、保护推文开关（`protected`）。
5. **插件系统 ABI 支持（`feature/plugin`）**：新增版本化能力 `flare.datasource.account-edit/v1`（`load` / `update`）与现有 `PluginAsset` 图片上传通道对接，使第三方插件无需编写原生 UI 即可在 4 个原生端支持自定义资料编辑与外部设置链接，并自动将已声明 `manifest.settings` 的插件设置页接入账号设置区（在支持插件设置页的客户端上）。
6. **原生四端完整落地**：Android（`app` + `compose-ui`）、Desktop（`desktopApp` + `compose-ui`）、iOS（`appleApp/ios` + `FlareAppleUI`）、macOS（`appleApp/macos` + `FlareAppleUI`），同时保证 `shared` 的 `wasmJsMain` 编译通过。

### Non-Goals
- **Web 端（`web/`）UI**：本期不做 Svelte 页面与 `@WebPresenter` 导出，仅保持 `shared` 的 `wasmJsMain` 与既有 Web 测试编译通过。
- **其余内置只读/非开放社交平台**：Pixiv、Fanbox、VVO 本期不声明 `AccountSettingsCapability`，两处入口自动隐藏。
- **账号安全/身份迁移类敏感操作**：不涉及修改密码、邮箱、双因素认证、改 Handle/域名、删除账号或导出私钥。
- **Nostr NIP-65 Relay 列表同步重构与 Blossom 服务器管理页**：本期 Nostr 账号设置只迁移现有的 `NostrRelaysScreen`（管理 `NostrCredential.relays`），不顺带改造 Relay 协议或新增 Blossom 服务器编辑页（预留未来在 `settingEntries` 中追加）。
- **自定义图片裁剪器**：首期选择头像/头图复用各端原生图片选择器 + 现有 `ImageCompressor` 压缩缩放，不自建手势裁剪界面。

### Anti-Goals
- **禁止在 4 端 UI 中按 `platformId` 硬编码编辑表单或设置项**：UI 只消费 `AccountEditPresenter` 输出的通用状态与声明式字段/设置项；仅导航分发层对强类型 `AccountSettingDestination` 做路由映射。
- **禁止直接拿缓存的 `UiProfile` 作为编辑数据源提交覆盖**：所有支持资料编辑的平台必须通过 `profileEditor.load()` 拉取可编辑原始数据（避免把 Mastodon HTML 当原文、避免覆盖 Bluesky/Nostr 未知字段、避免把 X 的 `t.co` 写回网站字段）。
- **禁止为了判断「是否显示编辑入口」而启动插件 JS 引擎或发起网络请求**：入口可见性必须由宿主侧同步/内存状态（`availability` Flow）决定。
- **禁止改动 Room 数据库 schema 版本**：编辑保存后复用现有 `UserHandler.updateUser(...)` / `userById` 刷新 `CacheDatabase` 中的 `DbUser`，不新增或迁移表结构。

---

## 3. 约束（Constraints）

1. **多平台编译目标差异**：
   - `social:nostr` 仅编译到 `ANDROID`、`JVM`、`IOS`（见 `social/nostr/build.gradle.kts` 与 `apple-shared/build.gradle.kts`），**不支持 macOS**。因此 `AccountSettingDestination.NostrRelays` 路由只在 Android / Desktop / iOS 注册，macOS 端对该目标安全忽略即可。
   - 插件离线设置页 `PluginSettingsFacadeV1` 目前仅在 Android、iOS、macOS 有原生 WebView 容器，**Compose Desktop 无集成**。因此在 Desktop 上不向账号设置区暴露 `PluginSettingsPage` 入口，避免出现点不开的死入口。
2. **已有 OAuth Scope 与认证边界**：
   - Mastodon 已申请 `read write follow push`；Misskey MiAuth 已申请 `read:account`、`write:account`、`write:drive`；Bluesky OAuth 已申请 `atproto`、`transition:generic`、`transition:chat.bsky`；X（XQT）`XQTHeaderPlugin` 已对 `api.x.com` / `upload.x.com` 自动注入 Cookie、`ct0` CSRF 和 `x-client-transaction-id`。均无需用户重新登录即可调用对应编辑接口（若服务端返回权限不足/登录过期，沿用现有 `LoginExpiredException` / `RequireReLoginException`）。
3. **各平台 API 关键数据约束**：
   - **Mastodon / Pleroma**：`account.note` 和 `account.fields[].value` 是服务端渲染后的 HTML，编辑必须读 `GET api/v1/accounts/verify_credentials` 返回的 `source.note` 与 `source.fields`（纯文本原文）。提交使用 `PATCH api/v1/accounts/update_credentials`（`multipart/form-data`）；删除头像/头图优先调用 `DELETE api/v1/profile/avatar` / `DELETE api/v1/profile/header`（Mastodon 4.2+），若遇 404/405（旧版 Mastodon 或 Pleroma）则回退为在 `update_credentials` 中发送空值字段。
   - **Misskey**：生成的 `MeDetailed` 模型中 `pinnedPage`、`twoFactorBackupCodes` 等为非空字段，在普通账号上反序列化极易崩溃，且 `JSON` 全局配置为 `encodeDefaults = false`。因此 Misskey 必须使用专用轻量可空 DTO 读取 `POST i`，并使用手构 `JsonObject` 仅提交变更字段（当用户清空可空字段或移除头像/头图时显式写入 `JsonNull`）。
   - **Bluesky**：`app.bsky.actor.profile`（`rkey = "self"`）记录可能包含未知扩展字段（`pinnedPost`、`joinedViaStarterPack`、`labels`、`createdAt` 等），且新号可能尚无 `self` 记录。必须以 `JsonObject` 读写 `getRecord` / `putRecord`，合并修改字段并携带 `swapRecord = cid` 防止并发覆盖；同时结合 `getProfile` 获取当前头像/头图展示 URL。长度校验按 Unicode **Grapheme** 计数（`displayName` ≤ 64，`description` ≤ 256），图片 Blob 压缩至 ≤ 1 MiB。
   - **Nostr**：`NostrCredential.effectiveSigner == null` 代表只读 `npub` 账号，必须返回 `profileEditor = null` 且保留 `NostrRelays` 设置入口。可签名账号必须先从 Relay 拉取到原始 kind 0 事件（通过扩展 `NostrRelayClient` / `NostrService` 区分「拉到事件」「至少一个 Relay 返回 EOSE 确认无 kind 0 事件」「全部失败/超时」三态）：**仅在收到有效 kind 0 或 EOSE 确认无记录时才允许进入编辑**，超时/不可达必须 fail-closed 报错并允许重试（同时下方 `Manage relays` 入口立即可用），绝不回退到只读缓存 `UiProfile` 或 `{}` 以免保存时覆盖清空第三方字段。头像/头图支持直接填 HTTPS URL 或经由现有 `NostrService.uploadMedia(credential.mediaServerUrl, ...)`（Blossom）上传后写入 URL。
   - **X（XQT）**：文本信息（`POST 1.1/account/update_profile.json`）、头像（`POST 1.1/account/update_profile_image.json`）、头图（`POST 1.1/account/update_profile_banner.json` / `remove_profile_banner.json`）与锁推开关（`POST 1.1/account/settings.json`）是 4 个独立接口，**非原子提交**。只调用实际发生变更的接口；若中途某一步失败，需刷新已完成步骤对应的本地用户缓存，并向用户报告错误同时保留编辑页状态以便重试。编辑回显网站 URL 必须取 `UserLegacy.entities.url.urls.firstOrNull()?.expandedUrl ?: legacy.url` 而非 `t.co` 短链；X 头像不支持移除（`canRemove = false`），`name` 不可为空（`allowBlank = false`）。
4. **序列化与插件兼容性**：
   - `UiStrings` 枚举项必须**只追加在末尾**，不可重排或删除已有项。
   - 插件新能力 `flare.datasource.account-edit/v1` 要求 `apiVersion >= 2` 且要求同时具备 `flare.datasource.profile/v1`，遵循插件 ABI 加性兼容规则：旧版 Host 自动忽略未知能力；已有插件升级新增该能力时，不向既有已登录账号静默授予（需经 `accountCapabilities.negotiate` 或重登录显式授予）。
   - 插件返回的图片 `currentUrl` 受 `permissions.mediaNetwork` 沙箱约束（`mediaNetwork == false` 时拒绝远端图片 URL 并禁用 `supportsUrlInput`）；外部链接 `links[].url` 沿用 `WireValidationV1.requireHttpsUrl(required = true)`（允许 `#fragment` 锚点，禁止非 HTTPS 与凭据）；文本通过 `WireTextV1` / `PluginTextResolverV1` 解析。
5. **Swift / SKIE 互操作**：
   - 暴露给 `appleApp` 的 Presenter 状态与模型避免依赖 Kotlin 默认参数（`apple-shared` 关闭了 `DefaultArgumentInterop`），内部纯数据层接口标记 `@HiddenFromObjC`。

---

## 4. 方案对比与选型（Approaches）

| 方案 | 核心做法 | 主要取舍 |
|------|----------|----------|
| **方案 A（已选）** | **混合分层模型**：顶部 4 个标准视觉资料槽位（`Banner` / `Avatar` / `DisplayName` / `Bio`）强类型建模 + 下方平台扩展资料字段（`Text` / `Toggle` / `KeyValueList` / `SingleSelect`）与账号设置入口（`AccountSettingEntry`）声明式建模；统一挂在 `DataSourceCapabilitySet.accountSettings`，内置 5 平台与插件 `flare.datasource.account-edit/v1` 共用同一 Presenter 和 4 端原生 UI | `shared` 与 `feature/plugin` 的契约定义比纯枚举略丰富；但换来社交主页头部编辑的原生视觉质感、5 平台零 UI 特例、插件无需原生代码即可完整支持资料编辑和设置，且未来新平台加字段/设置项不碰 4 端 UI。 |
| **方案 B** | **全通用动态表单引擎**：连头像、头图、昵称、简介都摊平为通用 `FormItem` 列表，由 4 端纯表单渲染器顺序绘制 | Schema 最扁平；但头像与头图退化成普通表单行，丢失社交资料页「头图 + 叠层头像」的直观编辑体验，且难以避免插件拼出杂乱布局。 |
| **方案 C** | **全静态强类型枚举模型**（直接扩展 `ListMetaDataType` 思路）：把所有平台字段穷举成固定 Kotlin 枚举和大 Payload，设置入口另配固定列表 | 5 个内置平台起步代码最直白；但每次插件或新平台需要一个新字段（如专属属性/偏好），都必须改宿主枚举、Wire 协议和 4 端 UI 发版，无法真正支持插件与未来平台自定义编辑内容。 |

用户已明确选择 **方案 A**。

---

## 5. 详细设计

### 5.1 共享能力与数据模型（`shared`）

新增包：`shared/src/commonMain/kotlin/dev/dimension/flare/data/datasource/microblog/account/`

#### 5.1.1 `DataSourceCapabilitySet` 接入
- 在 `DataSourceCapabilitySet` 新增字段：
  ```kotlin
  public val accountSettings: AccountSettingsCapability? = null
  ```
- 新增供内置 `MicroblogDataSource` 实现的接口（与 `ListDataSource` / `UserDataSource` 一致）：
  ```kotlin
  @HiddenFromObjC
  public interface AccountSettingsDataSource {
      public val accountSettingsCapability: AccountSettingsCapability
  }
  ```
- 在 `legacyCapabilitySet()` 中映射：`accountSettings = (this as? AccountSettingsDataSource)?.accountSettingsCapability`。
- `PluginDataSourceV1` 直接在 `capabilitySet` 中按需装配 `PluginAccountSettingsCapability`。

#### 5.1.2 能力接口与可用性
```kotlin
@Immutable
public data class AccountSettingsAvailability(
    val canEditProfile: Boolean = false,
    val hasAccountSettings: Boolean = false,
) {
    val isAvailable: Boolean
        get() = canEditProfile || hasAccountSettings
}

@HiddenFromObjC
public interface AccountSettingsCapability {
    /** 同步/内存级可用性流，不得触发网络请求或启动插件 JS 引擎。 */
    public val availability: Flow<AccountSettingsAvailability>

    /** 不依赖远端资料加载的常驻账号设置入口（如 Nostr Relays、插件设置页）。 */
    public val settingEntries: Flow<ImmutableList<AccountSettingEntry>>
        get() = flowOf(persistentListOf())

    /** 资料编辑器；不可编辑资料时返回 null（例如只读 Nostr npub 或纯设置平台）。 */
    public val profileEditor: AccountProfileEditor?
        get() = null
}

@HiddenFromObjC
public interface AccountProfileEditor {
    /** 拉取当前账号的可编辑原始草稿（非渲染态缓存）。 */
    public suspend fun loadDraft(): AccountProfileDraft

    /** 提交编辑后的资料，成功后负责更新本地用户缓存（UserHandler）并返回最新草稿或触发刷新。 */
    public suspend fun saveProfile(
        draft: AccountProfileDraft,
        submission: AccountProfileSubmission,
    )
}
```
> **设计决策（我的默认方案）**：当 Nostr 凭证从只读切换或更新时，`availability` 与 `profileEditor` 保持一致——Presenter 在 `availability.canEditProfile` 为 `true` 时才调用 `profileEditor?.loadDraft()`，且 `NostrDataSource` 的 `profileEditor` 本身在 `loadDraft`/`saveProfile` 内部也会校验 `canSign` 兜底。

#### 5.1.3 标准视觉资料槽位与文本计数模式
```kotlin
@Immutable
public enum class TextLengthMode {
    CodePoints,
    Graphemes,
    Utf16Chars,
}

@Immutable
public data class ProfileImageSlot(
    val currentImage: UiMedia.Image? = null,
    val currentUrl: String? = currentImage?.url,
    val supportsUpload: Boolean = true,
    val supportsUrlInput: Boolean = false,
    val canRemove: Boolean = false,
    val supportedMimeTypes: Set<String>? = null,
    val maxSizeBytes: Long? = null,
    val compression: ComposeConfig.Media.Compression? = null,
)

@Immutable
public data class ProfileTextSlot(
    val value: String,
    val maxLength: Int? = null,
    val lengthMode: TextLengthMode = TextLengthMode.CodePoints,
    val allowBlank: Boolean = true,
    val placeholder: UiText? = null,
)

@Immutable
public sealed interface ProfileImageChange {
    public data object Unchanged : ProfileImageChange
    public data class Upload(val file: FileItem) : ProfileImageChange
    public data class SetUrl(val url: String) : ProfileImageChange
    public data object Remove : ProfileImageChange
}
```
文本计数复用 `shared` 已有能力：`CodePoints` 使用 `codePointSequence().count()`，`Graphemes` 使用 `TextUnicode` / `GraphemeProperties` 的字素簇计数，`Utf16Chars` 使用 `String.length`。

#### 5.1.4 声明式扩展字段与草稿/提交模型
```kotlin
@Immutable
public data class AccountEditSection(
    val id: String,
    val title: UiText? = null,
    val fields: ImmutableList<AccountEditField>,
)

@Immutable
public sealed interface AccountEditField {
    public val id: String
    public val label: UiText
    public val description: UiText?

    @Immutable
    public data class Text(
        override val id: String,
        override val label: UiText,
        override val description: UiText? = null,
        val value: String,
        val placeholder: UiText? = null,
        val maxLength: Int? = null,
        val lengthMode: TextLengthMode = TextLengthMode.CodePoints,
        val singleLine: Boolean = true,
        val inputKind: InputKind = InputKind.Plain,
    ) : AccountEditField {
        public enum class InputKind {
            Plain,
            Url,
            Date, // YYYY-MM-DD
        }
    }

    @Immutable
    public data class Toggle(
        override val id: String,
        override val label: UiText,
        override val description: UiText? = null,
        val value: Boolean,
    ) : AccountEditField

    @Immutable
    public data class KeyValueList(
        override val id: String,
        override val label: UiText,
        override val description: UiText? = null,
        val items: ImmutableList<Entry>,
        val maxItems: Int,
        val maxKeyLength: Int? = null,
        val maxValueLength: Int? = null,
        val keyPlaceholder: UiText? = null,
        val valuePlaceholder: UiText? = null,
    ) : AccountEditField {
        @Immutable
        public data class Entry(
            val key: String,
            val value: String,
        )
    }

    @Immutable
    public data class SingleSelect(
        override val id: String,
        override val label: UiText,
        override val description: UiText? = null,
        val selectedId: String?,
        val options: ImmutableList<Option>,
        val allowNone: Boolean = false,
    ) : AccountEditField {
        @Immutable
        public data class Option(
            val id: String,
            val label: UiText,
        )
    }
}

@Immutable
public data class AccountProfileDraft(
    val banner: ProfileImageSlot? = null,
    val avatar: ProfileImageSlot? = null,
    val displayName: ProfileTextSlot? = null,
    val bio: ProfileTextSlot? = null,
    val sections: ImmutableList<AccountEditSection> = persistentListOf(),
    val dynamicSettingEntries: ImmutableList<AccountSettingEntry> = persistentListOf(),
    val revision: String? = null,
    @HiddenFromObjC
    val opaqueState: Any? = null,
)

public sealed interface AccountEditFieldValue {
    public data class Text(val value: String) : AccountEditFieldValue
    public data class Toggle(val value: Boolean) : AccountEditFieldValue
    public data class KeyValueList(val items: List<AccountEditField.KeyValueList.Entry>) : AccountEditFieldValue
    public data class SingleSelect(val selectedId: String?) : AccountEditFieldValue
}

public data class AccountProfileSubmission(
    val banner: ProfileImageChange = ProfileImageChange.Unchanged,
    val avatar: ProfileImageChange = ProfileImageChange.Unchanged,
    val displayName: String? = null,
    val bio: String? = null,
    val fieldValues: Map<String, AccountEditFieldValue> = emptyMap(),
)
```

#### 5.1.5 账号设置入口模型
```kotlin
@Immutable
public sealed interface AccountSettingEntry {
    public val id: String
    public val title: UiText
    public val subtitle: UiText?
    public val icon: UiIcon

    @Immutable
    public data class Navigation(
        override val id: String,
        override val title: UiText,
        override val subtitle: UiText? = null,
        override val icon: UiIcon,
        val destination: AccountSettingDestination,
    ) : AccountSettingEntry
}

@Immutable
@Serializable
public sealed interface AccountSettingDestination {
    @Serializable
    public data class NostrRelays(
        val accountKey: MicroBlogKey,
    ) : AccountSettingDestination

    @Serializable
    public data class PluginSettingsPage(
        val pluginId: String,
        val title: UiText,
    ) : AccountSettingDestination

    @Serializable
    public data class ExternalUrl(
        val url: String,
    ) : AccountSettingDestination
}
```
> **设计决策（我的默认方案）**：首期仅提供 `AccountSettingEntry.Navigation`（涵盖原生子页面、插件设置页、外部 HTTPS 链接）。未来若某平台需要即时生效的账号级开关/选择器（不属于「编辑资料 → 保存」表单），直接在此 sealed interface 下新增 `InstantToggle` / `Action` 子类型即可，无需破坏现有契约。

---

### 5.2 Presenter 与状态流转（`shared`）

#### 5.2.1 入口 Presenter 改造
1. **`AccountsPresenter`（[AccountsPresenter.kt](file:///Users/tlaster/.gemini/antigravity/worktrees/Flare/account_editing_platform_settings/shared/src/commonMain/kotlin/dev/dimension/flare/ui/presenter/settings/AccountsPresenter.kt)）**：
   - 在 `AccountsState.AccountItem` 中增加：
     ```kotlin
     val accountSettingsAvailability: AccountSettingsAvailability = AccountSettingsAvailability(),
     ```
   - 通过 `service.capabilities.accountSettings?.availability ?: flowOf(AccountSettingsAvailability())` 与 `profileFlow` `combine` 产出。由于 `availability` 不触发网络或 JS 启动，对账号列表加载零开销。
   - **重要边界**：当某账号 `profile` 处于 `UiState.Error` 但 `platformAvailable == true` 且 `accountSettingsAvailability.hasAccountSettings == true`（例如 Nostr 账号因当前 Relay 全部不可达导致拉取资料失败）时，**账号管理页的菜单里仍然要显示「账号设置 / Account settings」入口**，让用户能进去修 Relay！
2. **`ProfilePresenter`（[ProfilePresenter.kt](file:///Users/tlaster/.gemini/antigravity/worktrees/Flare/account_editing_platform_settings/shared/src/commonMain/kotlin/dev/dimension/flare/ui/presenter/profile/ProfilePresenter.kt)）**：
   - 在 `ProfileState` 新增：
     ```kotlin
     public val accountSettingsAvailability: AccountSettingsAvailability = AccountSettingsAvailability()
     ```
   - 仅当 `isMe == true` 且 `currentService != null && currentService !== UnavailableMicroblogDataSource` 时收集 `currentService.capabilities.accountSettings?.availability`；看别人主页时固定为默认不可用状态。
3. **清理旧 Nostr 特例**：
   - 移除 `UiAccount.supportsRelayManagement`（[UiAccount.kt](file:///Users/tlaster/.gemini/antigravity/worktrees/Flare/account_editing_platform_settings/shared/src/commonMain/kotlin/dev/dimension/flare/ui/model/UiAccount.kt)）、`AccountRepository.kt` 中对其的赋值，以及 `PlatformCapability.RelayManagement`（[PlatformMetadata.kt](file:///Users/tlaster/.gemini/antigravity/worktrees/Flare/account_editing_platform_settings/shared/src/commonMain/kotlin/dev/dimension/flare/model/PlatformMetadata.kt)）和 `NostrPlatformSpec.kt` 中的声明，并同步更新 `PlatformRegistryTest.kt`。

#### 5.2.2 统一编辑页 `AccountEditPresenter`
位置：`shared/src/commonMain/kotlin/dev/dimension/flare/ui/presenter/settings/AccountEditPresenter.kt`

入参：`accountKey: MicroBlogKey`（不依赖「当前激活账号」，确保从「设置 → 账号管理」可以编辑任意非激活账号，从 Profile 页传入 `myAccountKey` 即可）。

核心状态设计（全部为 `@Immutable`，Swift/Compose 友好）：
```kotlin
@Immutable
public interface AccountEditState {
    public val account: UiState<UiAccount>
    public val availability: AccountSettingsAvailability
    /** 静态 + 动态合并后的账号设置入口；即使 profileDraft 正在加载或加载失败，静态入口立即可见可用。 */
    public val settingEntries: ImmutableList<AccountSettingEntry>
    /** 当 availability.canEditProfile == false 时为 null（不显示资料编辑区与保存按钮）。 */
    public val profileDraftState: UiState<AccountEditFormState>?
    public val hasUnsavedChanges: Boolean
    public val canSave: Boolean
    public val isSaving: Boolean
    public val saveError: UiText?
    public val saveSucceeded: Boolean

    public fun retryLoad()
    public fun updateDisplayName(value: String)
    public fun updateBio(value: String)
    public fun setAvatarFile(file: FileItem)
    public fun setAvatarUrl(url: String)
    public fun removeAvatar()
    public fun resetAvatar()
    public fun setBannerFile(file: FileItem)
    public fun setBannerUrl(url: String)
    public fun removeBanner()
    public fun resetBanner()
    public fun updateTextField(fieldId: String, value: String)
    public fun updateToggleField(fieldId: String, value: Boolean)
    public fun updateKeyValueItem(fieldId: String, index: Int, key: String, value: String)
    public fun addKeyValueItem(fieldId: String)
    public fun removeKeyValueItem(fieldId: String, index: Int)
    public fun updateSingleSelectField(fieldId: String, selectedId: String?)
    public fun clearSaveError()
    public fun save()
}
```
关键行为规则：
- **独立加载**：`settingEntries`（静态流）在进入页面瞬间即可显示；仅当 `availability.canEditProfile == true` 时触发 `profileEditor.loadDraft()`。加载失败时提供 `retryLoad()`，且不影响下方静态账号设置入口（如 Nostr Relays）的点击。
- **草稿不可变快照与 `hasUnsavedChanges`**：保留初始加载的 `AccountProfileDraft` 作为基线，任何编辑更新内存中的 `AccountEditFormState`（包含每个文本项的当前字数与超限校验错误、日期 `YYYY-MM-DD` 校验、URL `https://` / `http://` 校验、图片预览状态 `LocalFilePreview` / `RemoteUrl` / `Removed`）。
- **`canSave` 规则**：`hasUnsavedChanges && !isSaving && validationErrors.isEmpty()`。
- **保存流程**：
  1. 置 `isSaving = true`、`saveError = null`；
  2. 组装 `AccountProfileSubmission` 调用 `profileEditor.saveProfile(initialDraft, submission)`；
  3. 成功：置 `saveSucceeded = true`（UI 监听 `saveSucceeded` 后自动返回上一页并给出轻提示；若用户继续留在桌面/macOS 窗口内则同步刷新基线状态）；
  4. 失败：置 `isSaving = false`，写入可读错误信息 `saveError`，**完整保留当前已编辑内容**供用户修正或重试。
- **离开确认**：若 `hasUnsavedChanges && !saveSucceeded`，用户点击返回/关闭时弹出「放弃未保存的更改？」确认框。
- **平台图片预处理**：头像/头图选择本地文件后，内置平台适配器按自身规格调用 `ImageCompressor`（若已配置 `compression`）压缩，避免 OOM 或超出平台体积限制；插件平台则遵循现有 `compose` 约束，按 `supportedMimeTypes` 与 `maxBytes` 严格校验后透传原始 `FileItem.toPluginAsset()`，不静默重编码。本地预览直接展示所选 `FileItem`（或回退占位）。

---

### 5.3 页面骨架与交互流程（Text Sketch）

#### 入口 1：个人 Profile 页（`isMe == true`）
```text
+----------------------------------------------------+
| [                   Banner                       ] |
|  ( Avatar )                [ Edit profile ]  (...) |  <- 仅设置时显示 [ Account settings ]
|  Display Name                                      |
|  @handle                                           |
|  Bio...                                            |
+----------------------------------------------------+
```

#### 入口 2：设置 → 账号管理
```text
+----------------------------------------------------+
|  (Avatar) Alice · @alice@mastodon.social   (o) (=) ⋮
|                                            +--------------------+
|                                            | Edit account       |  <- 有编辑能力显示 Edit account；
|                                            |                    |     仅设置能力显示 Account settings
|                                            | Remove account     |
|                                            +--------------------+
+----------------------------------------------------+
```

#### 统一页面：编辑账号 / 账号设置页
```text
+----------------------------------------------------+
| < Back          Edit account              [ Save ] |  <- 只读/纯设置模式标题为 Account settings，无 Save
+----------------------------------------------------+
| [  Banner Preview          (Change) (URL) (Remove) ]|  <- 按 ProfileImageSlot 能力显隐操作
|    ( Avatar Preview + Camera badge )                |  <- 点击弹出：选择图片 / 输入链接(若支持) / 移除(若支持)
|                                                     |
|  Display name                              12 / 30  |  <- 若 displayName != null
|  [ Alice                                         ]  |
|                                                     |
|  Bio                                      48 / 500  |  <- 若 bio != null
|  [ Hello world...                                ]  |
|                                                     |
|  --- Section: Profile fields (平台声明) ----------   |
|  [ Label          ] [ Value                      ] x|  <- KeyValueList，底部 [+ Add field]（未达 maxItems）
|                                                     |
|  --- Section: Account options (平台声明) ---------   |
|  Require follow requests                     [ ON ] |  <- Toggle
|  Automated account (Bot)                     [OFF ] |
|                                                     |
|  --- Section: Posting defaults (平台声明) --------   |
|  Default post visibility         [ Public      v ]  |  <- SingleSelect
|                                                     |
|  --- Section: Account settings (平台设置入口) ----   |
|  [≡] Manage relays                             >    |  <- Nostr 示例；点击进入 NostrRelaysScreen
|  [⚙] Plugin settings                           >    |  <- 插件带 settings 页示例（Android/iOS/macOS）
+----------------------------------------------------+
```

---

### 5.4 五大内置平台实现规格

#### 1. Mastodon & Pleroma（`social/mastodon`）
- **新增网络接口（`AccountResources.kt` & `MastodonService.kt`）**：
  - `GET api/v1/accounts/verify_credentials` → 返回 `Account`（含 `source.note`、`source.fields`、`source.privacy`、`source.sensitive`）。
  - `PATCH api/v1/accounts/update_credentials`（`MultiPartFormDataContent`）→ 提交 `display_name`、`note`、`locked`、`bot`、`discoverable`、`source[privacy]`、`source[sensitive]`、`fields_attributes[i][name]` / `fields_attributes[i][value]`，以及按需附带的 `avatar` / `header` 图片字节流。
  - `DELETE api/v1/profile/avatar`、`DELETE api/v1/profile/header`（Mastodon 4.2+）；若服务端返回 404 或 405，自动回退为在 `update_credentials` 中附带空 `avatar=""` / `header=""`。
- **支持字段**：
  - Core：`avatar`（Upload + Remove，压缩 ≤ 2 MiB / 1024×1024）、`banner`（Upload + Remove，压缩 ≤ 2 MiB / 2048×1024）、`displayName`（max 30 CodePoints）、`bio`（`source.note`，max 500 CodePoints，若 `instance()` 返回 `configuration.accounts` 或可读取上限则兼容）。
  - Section「资料字段」：`KeyValueList("fields", maxItems = 4, maxKeyLength = 255, maxValueLength = 255)`，从 `source.fields` 读纯文本原文（若部分兼容服务端未返回 `source.fields`，回退对 `account.fields` 去 HTML 标签）。
  - Section「账号选项」：`Toggle("locked")`、`Toggle("bot")`、`Toggle("discoverable")`。
  - Section「发帖默认设置」：`SingleSelect("default_privacy", options = [public, unlisted, private])`、`Toggle("default_sensitive")`。
- **保存与缓存**：`PATCH` 返回更新后的 `Account`，调用 `userHandler.updateUser(updated.render(accountKey))` 立即刷新缓存。
- **Pleroma 说明**：`PleromaDataSource` 继承 `MastodonDataSource`，自动获得同套编辑能力，DELETE 404 回退机制同时兼容 Pleroma。

#### 2. Misskey（`social/misskey`）
- **新增轻量 DTO 与接口（`MisskeyAccountEditApi` / `MisskeyService.kt`）**：
  - 使用独立轻量可空 DTO `MisskeyMeProfile` 调 `POST i`（避免生成的 `MeDetailed` 因非空 `pinnedPage` 等字段反序列化崩溃），字段：`id`, `name`, `description`, `location`, `birthday`, `avatarUrl`, `bannerUrl`, `avatarId`, `bannerId`, `fields`, `isLocked`, `isBot`, `isCat`, `isExplorable`, `hideOnlineStatus`, `alwaysMarkNsfw`。
  - 使用手构 `JsonObject` 调 `POST i/update`：**仅写入发生变更的键**；清空可空字符串或移除头像/头图时显式写入 `JsonNull`（`avatarId: null` / `bannerId: null` / `name: null` / `description: null` / `location: null` / `birthday: null`）。
- **支持字段**：
  - Core：`avatar`（Upload 走 `MisskeyService.upload` 得 `avatarId` + Remove 传 `null`）、`banner`（Upload 走 `MisskeyService.upload` 得 `bannerId` + Remove 传 `null`）、`displayName`（max 50 CodePoints）、`bio`（max 500 CodePoints）。
  - Section「个人资料」：`Text("location", maxLength = 50)`、`Text("birthday", inputKind = Date, placeholder = "YYYY-MM-DD")`、`KeyValueList("fields", maxItems = 4)`。
  - Section「账号选项」：`Toggle("is_locked")`、`Toggle("is_bot")`、`Toggle("is_cat")`、`Toggle("is_explorable")`、`Toggle("hide_online_status")`、`Toggle("always_mark_nsfw")`。
- **保存与缓存**：`i/update` 成功后调用 `userHandler.userById(accountKey.id)` 强制拉取最新 `UiProfile` 并写入缓存（或直接从 `users/show` 刷新，复用已有 `UserDetailedNotMe.render` 映射避免维护两套 Profile 渲染）。

#### 3. Bluesky（`social/bluesky`）
- **加载（`loadDraft`）**：
  - 并发调用 `com.atproto.repo.getRecord(repo = Did(accountKey.id), collection = Nsid("app.bsky.actor.profile"), rkey = RKey("self"))` 与 `app.bsky.actor.getProfile(actor = Did(accountKey.id))`。
  - 若 `getRecord` 返回不存在（新账号尚未建立 profile record），以空 `JsonObject(mapOf("\$type" to JsonPrimitive("app.bsky.actor.profile")))` 与 `existingCid = null` 作为初始快照。
  - 当前头像/头图预览 URL 取自 `getProfile`（因为 raw record 里只有 blob CID 引用）；原始 `JsonObject` 与 `existingCid` 保存在 `draft.opaqueState`。
- **支持字段**：
  - Core：`avatar`（Upload 走 `uploadBlob`，压缩 ≤ 950 KiB JPEG/PNG + Remove 从 record 中移除 `"avatar"` 键）、`banner`（Upload 走 `uploadBlob`，压缩 ≤ 950 KiB + Remove 移除 `"banner"` 键）、`displayName`（max 64 **Graphemes**）、`bio`（`description`，max 256 **Graphemes**）。
- **保存与缓存**：
  - 基于 `opaqueState` 里的原始 `JsonObject` 浅拷贝，**仅更新** `displayName`、`description`、`avatar`、`banner`（若清空文本或移除图片则移除对应键或置空按 ATProto 规则处理；完整保留 `pinnedPost`、`joinedViaStarterPack`、`labels`、`createdAt` 等所有未知键），并确保 `"\$type": "app.bsky.actor.profile"`。
  - 调用 `com.atproto.repo.putRecord(..., swapRecord = existingCid)`。
  - 成功后刷新 `userHandler.userById(accountKey.id)`（通过 `getProfile` 拉取最新 CDN URL 写回 `CacheDatabase`）。

#### 4. Nostr（`social/nostr`）
- **可用性与设置入口**：
  - `availability` 订阅 `credentialFlow`：
    - `canEditProfile = credential.effectiveSigner != null`
    - `hasAccountSettings = true`（始终为 `true`）
  - `settingEntries` 始终包含：`AccountSettingEntry.Navigation(id = "nostr.relays", title = UiStrings.NostrManageRelays.asText(), icon = UiIcon.List, destination = AccountSettingDestination.NostrRelays(accountKey))`。
- **加载（`loadDraft`，仅 `canEditProfile == true`）**：
  - 扩展 `NostrRelayClient` / `NostrService` 新增 `fetchLatestMetadataEventResult(pubKeyHex)`（区别于 `queryAllRelays` 把超时与无记录统一返回 `emptyList()` 的行为），显式区分三态：
    1. `Found(event: MetadataEvent)`：解析最新 kind 0 的 `content` 为原始 `JsonObject` 存入 `opaqueState`，保留其他 Nostr 客户端写入的未知扩展字段（如 `lud06`、自定义字段等）；
    2. `ConfirmedEmpty`（至少一个 Relay 成功连接并返回 EOSE 且无 kind 0 事件）：安全初始化空 `JsonObject`（适用于全新 Nostr 账号）；
    3. `Failed(cause)`（所有 Relay 不可达或超时、未收到任何 EOSE）：`loadDraft()` 抛错触发可重试错误态（fail-closed），绝不回退到 `NostrCache`（其仅为 `CacheDatabase` 的 `UiProfile` 只读门面，不含原始 kind 0）或 `{}`，防止保存时永久抹除用户原有字段；与此同时页面下方的 `Manage relays` 入口立即可点击，方便用户先修复 Relay。
- **支持字段**：
  - Core：`avatar`（`picture`：`supportsUpload = true` 经 Blossom `credential.mediaServerUrl`、`supportsUrlInput = true`、`canRemove = true`）、`banner`（`banner`：`supportsUpload = true`、`supportsUrlInput = true`、`canRemove = true`）、`displayName`（`display_name`，无硬字数上限）、`bio`（`about`，无硬字数上限）。
  - Section「身份与链接」：`Text("name")`（短用户名）、`Text("website", inputKind = Url)`、`Text("nip05")`、`Text("lud16")`、`Text("pronouns")`。
  - Section「账号选项」：`Toggle("bot")`。
- **保存与缓存**：
  - 若 `avatar` / `banner` 为 `Upload`，先调用 `NostrService.uploadMedia(credential.mediaServerUrl, ...)` 得到公开 URL；若为 `SetUrl`，校验为合法 `https://` 或 `http://` URL 后写入；若为 `Remove`，移除对应键。
  - 在原始 kind 0 `JsonObject` 上合并修改后的字段，构造新的 kind 0 事件并经现有 `NostrService` 签名器（LocalKey / NIP-46 Bunker / Amber）签名广播到当前 Relays。
  - 成功后立即用新 `UserMetadata` 映射 `UiProfile` 并调用 `userHandler.updateUser(...)` 写入 `CacheDatabase`（`NostrCache` 为 `CacheDatabase` 的只读门面，自动感知更新）。

#### 5. X / XQT（`social/xqt`）
- **新增接口（`V11PostApi.kt` & `XQTService.kt`）**：
  - `POST 1.1/account/update_profile.json`（`@FormUrlEncoded`：`name`、`description`、`location`、`url`、`skip_status=true`）
  - `POST 1.1/account/update_profile_image.json`（`multipart/form-data` 或 base64 `image` 表单；遵循 X Web 实际表单上传方式并经 `ImageCompressor` 压缩至 ≤ 2 MiB）
  - `POST 1.1/account/update_profile_banner.json`（`banner` 图片上传，压缩至 ≤ 5 MiB）
  - `POST 1.1/account/remove_profile_banner.json`
  - 复用 `POST 1.1/account/settings.json`，补充 `@Field("protected") isProtected: Boolean? = null`
- **加载（`loadDraft`）**：
  - 调用 `service.userById(accountKey.id)` 获取最新 `User` + `UserLegacy`（及 `UserResultCore` / `UserResultPrivacy`，兼容 X 新旧字段位置）。
  - 网站字段取 `legacy.entities?.url?.urls?.firstOrNull()?.expandedUrl ?: legacy.url.orEmpty()`，避免把 `t.co` 短链填进编辑框。
  - 初始快照存入 `opaqueState`，用于保存时按项 diff。
- **支持字段**：
  - Core：`avatar`（`supportsUpload = true`、`canRemove = false`）、`banner`（`supportsUpload = true`、`canRemove = true`）、`displayName`（`name`，max 50 CodePoints，`allowBlank = false`）、`bio`（`description`，max 160 CodePoints）。
  - Section「个人资料」：`Text("location", maxLength = 30)`、`Text("url", inputKind = Url, maxLength = 100)`。
  - Section「隐私」：`Toggle("protected")`（锁推）。
- **保存与缓存**：
  - 仅针对实际修改的部分顺序调用对应接口：① 若文本资料（`name`/`description`/`location`/`url`）有变化调 `update_profile.json`；② 若 `avatar` 为 `Upload` 调 `update_profile_image.json`；③ 若 `banner` 为 `Upload` / `Remove` 调 `update_profile_banner.json` / `remove_profile_banner.json`；④ 若 `protected` 有变化调 `1.1/account/settings.json`。
  - 每次至少有一步成功时，无论后续步骤是否失败，均刷新 `userHandler.userById(accountKey.id)` 保持本地缓存与服务端一致；若某步失败，向 Presenter 抛错并保留界面未保存内容。

---

### 5.5 插件 ABI 支持（`feature/plugin`）

#### 5.5.1 能力标识、版本门控与 Manifest 声明
- 在 `PluginAbiV1.Capabilities` 新增：
  ```kotlin
  public const val ACCOUNT_EDIT: String = "flare.datasource.account-edit/v1"
  ```
- 操作集：`setOf("load", "update")`，均为必填（`requiredCapabilityOperations` 包含两者）。
- **版本与依赖约束（设计拍板）**：
  - 仅允许 `apiVersion >= 2` 声明与暴露（与 `TIMELINE_PAGE`、`MANGA`、`SESSION_CHALLENGE`、`ACCOUNT_HTTP` 一致）；
  - 要求同时声明/协商 `flare.datasource.profile/v1`（在 `PluginManifestValidatorV1` 与 `PluginDataSourceV1` 强制校验），确保个人主页入口存在且 `userHandler.updateUser(...)` / `userById` 能实时更新 `AccountsScreen` 与 `ProfileScreen`；
  - 在 `PluginAccountV1.effectiveOperations` 中将该能力列入**不静默继承**清单（与 `ACCOUNT_HTTP`、`COMPOSE_V3`、`SESSION_CHALLENGE` 一致），已有插件升级新增 `account-edit/v1` 时，旧账号需通过 `accountCapabilities.negotiate` 或重登录显式授予，防止缺少写权限的旧账号露出失效的编辑入口。
- JS 注册路径：`defineFlareSocialPlugin({ capabilities: { accountEdit: { async load(request, context) {}, async update(request, context) {} } } })`。
- `PluginAbiV1.capabilityMethod` 映射：`ACCOUNT_EDIT` → `"accountEdit"`。

#### 5.5.2 零 JS 启动的可用性与插件设置页挂载
- 在 `PluginDataSourceV1.capabilitySet` 中装配 `accountSettings`：
  - `canEditProfile` = `accountKey != null && plugin.installed.manifest.apiVersion >= 2 && capabilities.canExpose(PluginAbiV1.Capabilities.PROFILE) && capabilities.canExpose(PluginAbiV1.Capabilities.ACCOUNT_EDIT)`（直接读宿主凭证信封，不启动 JS）；
  - `hasPluginSettingsPage` = `plugin.installed.manifest.settings != null && Platform.supportsPluginSettingsPage`（Android / iOS / macOS 为 `true`，Desktop / Web 为 `false`）；
  - 只要 `canEditProfile || hasPluginSettingsPage` 为 `true`，就暴露 `AccountSettingsCapability`；
  - 若 `hasPluginSettingsPage` 为 `true`，`settingEntries` 自动包含 `AccountSettingEntry.Navigation(id = "plugin.settings", title = UiStrings.Settings.asText(), subtitle = pluginDisplayNameText, icon = UiIcon.Settings, destination = AccountSettingDestination.PluginSettingsPage(pluginId, pluginDisplayNameText))`。

#### 5.5.3 Wire v1 数据契约（`feature/plugin/.../wire/WireAccountEditV1.kt`）
- **图标枚举复用（设计拍板）**：`links[].icon` 复用 `WireCoreV1.kt` 的 PascalCase `HostIconV1`，并在 `HostIconV1` 末尾新增 `Settings`（同时更新 `PluginWireMapperV1`、`flare-plugin.d.ts`、`manifest.schema.json`）。`links[].icon` 可省略，默认 `HostIconV1.Settings`；传入未知非空字符串按 Wire 校验规则拒绝。
- **`accountEdit.load(request, context)`**：
  - Request：`{}`（空对象，账号上下文已在 `context.account` 中提供）
  - Response `AccountEditDraftV1`：
    ```json
    {
      "revision": "opaque-token-optional",
      "avatar": { "currentUrl": "https://...", "supportsUpload": true, "supportsUrlInput": false, "canRemove": true, "maxBytes": 2097152, "supportedMimeTypes": ["image/png", "image/jpeg"] },
      "banner": { "currentUrl": "https://...", "supportsUpload": true, "canRemove": true },
      "displayName": { "value": "Alice", "maxLength": 50, "lengthMode": "codePoints", "allowBlank": true },
      "bio": { "value": "...", "maxLength": 500, "lengthMode": "graphemes" },
      "sections": [
        {
          "id": "profile",
          "title": { "key": "edit.section.profile", "fallback": "Profile" },
          "fields": [
            { "type": "text", "id": "website", "label": { "value": "Website" }, "value": "https://...", "inputKind": "url", "maxLength": 100 },
            { "type": "toggle", "id": "locked", "label": { "value": "Private account" }, "value": false },
            { "type": "keyValueList", "id": "fields", "label": { "value": "Links" }, "items": [{"key": "Blog", "value": "https://..."}], "maxItems": 4 },
            { "type": "singleSelect", "id": "privacy", "label": { "value": "Default privacy" }, "selectedId": "public", "options": [{"id": "public", "label": {"value": "Public"}}] }
          ]
        }
      ],
      "links": [
        { "id": "web_security", "title": { "value": "Security settings" }, "subtitle": { "value": "Manage on web" }, "icon": "Settings", "url": "https://example.org/settings#security" }
      ]
    }
    ```
- **`accountEdit.update(request, context)`（设计拍板：全量快照 + 显式标签值 + 校验透传上传）**：
  - Request `AccountEditUpdateRequestV1`：
    - `revision: String?`
    - `displayName: String?`、`bio: String?`：**全量提交快照** —— 只要 `load()` 声明了该槽位就必传当前字符串（清空则传 `""`）；仅在该槽位未声明时为 `null`/省略。
    - `avatar: ProfileImageUpdateV1`、`banner: ProfileImageUpdateV1`：显式四态联合类型（`{ "type": "unchanged" }` / `{ "type": "upload", "asset": ComposeAssetV1 }` / `{ "type": "setUrl", "url": "https://..." }` / `{ "type": "remove" }`），避免误重传或误清空。
    - `values: Map<String, AccountEditFieldValueV1>`：包含 `load()` 声明的所有字段 ID 的**全量提交快照**，值采用带 `type` 标签的对象（与 `AccountEditFieldV1` 对称，避免类型歧义）：
      - `{ "type": "text", "value": "..." }`
      - `{ "type": "toggle", "value": true }`
      - `{ "type": "keyValueList", "items": [{ "key": "...", "value": "..." }] }`
      - `{ "type": "singleSelect", "selectedId": "public" }`（`selectedId` 可为 `null`）
    - 图片上传严格校验 `supportedMimeTypes` 与 `maxBytes`（不静默重编码），通过现有 `FileItem.toPluginAsset()` 把二进制句柄放入 `assets` map（键名 `"avatar"` / `"banner"`），插件经 `flare.http.request` 的 `asset` body 上传，与 `compose` 完全一致。
  - Response `AccountEditUpdateResultV1`：
    - `{ "profile": ProfileV1? }` — 若返回 `profile`，经 `ProfileV1::requireValid`（含 `mediaNetwork` 校验）后直接调用 `userHandler.updateUser(mapper.profile(profile))`；若为 `null`，则调用 `userHandler.userById(accountKey.id)` 刷新缓存。

#### 5.5.4 安全与校验护栏（Host 强制执行）
- **媒体网络沙箱**：`avatar.currentUrl` / `banner.currentUrl` 走与 `ProfileV1` 相同的 `PluginWireMapperV1.requireMediaUrl` 规则 —— 当插件未获 `permissions.mediaNetwork` 授权时，拒绝非空远端 `currentUrl`，且强制忽略/拒绝 `supportsUrlInput = true`（防止绕过 `mediaNetwork` 加载远端图片预览）。
- **外部链接校验**：`links[].url` 使用 `WireValidationV1.requireHttpsUrl(required = true)`（允许 `#fragment` 路由锚点，禁止非 HTTPS 协议、本地地址与 URL 凭据，与 `NavigationTargetV1.Link` 一致）。
- **结构上限**：最多 16 个 section、总共最多 64 个字段、`keyValueList.maxItems` ∈ `1..20`、`singleSelect.options` ∈ `1..50`、最多 16 个 `links`、字段/section/link ID 唯一且为合法标识符（1..64 ASCII）。
- 同步更新 `feature/plugin/sdk/skill/flare-plugin/` 下的 `ABI.md`、`flare-plugin.d.ts`、`manifest.schema.json`、`references/capabilities.md` 与 `feature/plugin/agent/` 文档引用，以及校验器与集成测试。

---

### 5.6 四端原生 UI 与路由

为了减少 4 端重复代码同时尊重各端原生设计语言：

1. **Android（`app` + `compose-ui`）**：
   - `ProfileHeader.kt`（`compose-ui`）：在 `isMe == true` 且 `state.accountSettingsAvailability.isAvailable` 时，在 `headerTrailing` 显示 `PlatformOutlinedButton`（文案随 `canEditProfile` 自适应），触发 `onEditAccountClick` 回调。
   - `AccountsScreen.kt`（`app`）：移除 `if (account.supportsRelayManagement)` 特例，改为按 `item.accountSettingsAvailability.isAvailable` 显示统一菜单项（图标 `Edit` 或 `Gear`），导航到 `Route.Settings.AccountEdit(account.accountKey)`。
   - 新增路由 `Route.Settings.AccountEdit(val accountKey: MicroBlogKey)`（并在 `ProfileEntryBuilder` 与 `SettingsSelectEntryBuilder` 均可导航，复用同一页面）。
   - 新增 `AccountEditScreen.kt`（Material 3 + `PickVisualMedia` 选图 + 离开确认对话框 + `AccountSettingDestination` 分发至 `Route.Settings.NostrRelays` / `Route.Settings.PluginSettings` / `LocalUriHandler.openUri`）。

2. **Desktop（`desktopApp` + `compose-ui`）**：
   - `ProfileHeader.kt`（共享自 `compose-ui`）自动在个人主页显示按钮，由 `desktopApp/.../ProfileScreen.kt` 接入 `onEditAccountClick` 路由到 `Route.AccountEdit(accountKey)`。
   - `desktopApp/.../SettingsScreen.kt`：移除 `if (account.account.supportsRelayManagement)` 特例，替换为按 `account.accountSettingsAvailability.isAvailable` 显示的 `MenuFlyoutItem`，进入 `Route.AccountEdit(account.account.accountKey)`（含失败态账号若 `hasAccountSettings == true` 也可进入）。
   - 新增 `Route.AccountEdit(val accountKey: MicroBlogKey)` 及 Fluent 风格 `AccountEditScreen.kt`（复用现有 `pickImage(window)` 选图，分发 `NostrRelays` 到 `Route.NostrRelays`、`ExternalUrl` 到系统浏览器）。

3. **iOS（`appleApp/ios` + `FlareAppleUI`）**：
   - `ProfileHeader.swift`（`FlareAppleUI`，iOS 与 macOS 共用）：新增 `accountSettingsAvailability: AccountSettingsAvailability` 与 `onEditAccountClick: (() -> Void)?` 参数，在 `isMe == true` 且可用时渲染编辑/设置按钮。
   - `AccountManagementScreen.swift`（`appleApp/ios`）：移除 `if account.supportsRelayManagement` 特例，替换为按 `account.accountSettingsAvailability.isAvailable` 渲染的 `NavigationLink(value: Route.accountEdit(account.account.accountKey))`。
   - 新增共享 SwiftUI 视图 `AccountEditView.swift` 放在 `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/`，由 iOS（`Route.accountEdit` push 页面，`PhotosPicker` 选图 + 分发 `.nostrRelays` / `PluginSettingsView` / `openURL`）与 macOS 共同复用！

4. **macOS（`appleApp/macos` + `FlareAppleUI`）**：
   - `appleApp/macos/UI/Screen/ProfileScreen.swift`：传入 `accountSettingsAvailability` 并以 sheet / NavigationDestination 打开共享的 `AccountEditView`（使用 macOS `fileImporter` 选图转换为 `FileItem`）。
   - `appleApp/macos/UI/Screen/MacSettingsScreen.swift`（`MacAccountManagementSettingsPane`）：在账号行 `contextMenu` 及操作区新增「编辑账号 / 账号设置」入口（仅在 `item.accountSettingsAvailability.isAvailable` 时显示），以 sheet 打开 `AccountEditView`（并支持打开 `PluginSettingsView` sheet 与 `ExternalUrl`）。

---

### 5.7 本地化与 `UiStrings`

- 在 [UiStrings.kt](file:///Users/tlaster/.gemini/antigravity/worktrees/Flare/account_editing_platform_settings/shared/src/commonMain/kotlin/dev/dimension/flare/ui/model/UiStrings.kt) **末尾追加** 通用编辑/设置字符串键（覆盖入口标题、保存/放弃、各平台常用字段标签、通用校验错误、Nostr Relay 入口标题等），并在 Android `strings.xml`、`compose-ui` `strings.xml`、Apple `Localizable.xcstrings`、Web `uiStrings.ts`（确保 `exhaustive` 编译通过）中补齐至少英文与简体中文文案。

---

### 5.8 测试策略

1. **共享层单元测试（`shared/src/commonTest`）**：
   - `AccountEditPresenterTest`：验证初始加载、只读/纯设置模式（不触发 `loadDraft`、静态设置入口立即可用）、字数/Grapheme/URL/日期/非空校验、`hasUnsavedChanges` 与 `canSave` 状态流转、保存成功/失败保留编辑态、图片 `Unchanged`/`Upload`/`SetUrl`/`Remove`/`Reset` 状态机。
   - `ProfilePresenterTest` / `AccountsPresenterTest`：验证 `accountSettingsAvailability` 在 `isMe == true/false`、账号资料加载失败但有静态设置项、无能力平台下的表现。
2. **各平台适配器单元测试（`social/*/src/commonTest`）**：
   - **Mastodon / Pleroma**：Mock `verify_credentials`（含 `source.note` HTML vs 原文区别、`source.fields`）与 `PATCH update_credentials` multipart 内容、`DELETE profile/avatar` 404 回退。
   - **Misskey**：Mock `POST i`（缺少 `pinnedPage` 等可选字段）与 `POST i/update` 验证只发送 diff 字段且清空字段时发送显式 `null`。
   - **Bluesky**：Mock `getRecord` + `getProfile` + `uploadBlob` + `putRecord`，验证保留未知字段（如 `pinnedPost`）、携带 `swapRecord`、以及新号 `RecordNotFound` 创建场景。
   - **Nostr**：验证只读 `npub`（`canEditProfile = false, hasAccountSettings = true`）vs 本地密钥/远程签名器（两者皆 `true`）、`fetchLatestMetadataEventResult` 三态区分（`Found` / `ConfirmedEmpty` / `Failed` 拒绝回退缓存防止覆盖未知字段）、保留 kind 0 未知 JSON 字段、Blossom 上传与 URL 输入。
   - **X（XQT）**：验证 `expanded_url` 回显、仅对变更项调用对应 v1.1 接口、多接口部分失败时的缓存刷新与错误上报。
3. **插件集成测试（`feature/plugin/src/jvmTest` & `commonTest`）**：
   - Manifest/Registration 与升级兼容性校验（`apiVersion >= 2`、必须同时具备 `profile/v1`、必须成对实现 `load` + `update`、升级后既有账号不静默继承需显式协商、`mediaNetwork == false` 时拒绝远端图片与 `supportsUrlInput`、`links[].url` 允许 `#fragment` 且拒绝非 HTTPS/凭据、`HostIconV1.Settings` 校验、越界 section/field 拒绝）。
   - 端到端 JS 运行时测试：`load` → 修改文本/开关/键值表/单选 + `PluginAsset` 校验透传传图 → `update`（全量快照 + tagged `values`）→ 返回 `ProfileV1` 更新缓存；验证未打开编辑页前不启动 JS 引擎。
4. **端侧测试与编译验证**：
   - Android / Desktop / `shared` JVM 测试、`wasmJsMain` 编译检查、Apple `FlareAppleCore` / iOS / macOS 编译与相关单元测试。

---

### 5.9 留给实现者自行决策的细节（What's Left to the Builder）

以下实现细节不影响产品边界，由实现者在编码阶段按各端既有风格自行落地：
- 各端 `AccountEditScreen` / `AccountEditView` 的具体视觉间距、卡片圆角、表单控件排版、图片选择菜单形态（ActionSheet / DropdownMenu / ContextMenu）与保存成功 Toast/Snackbar 样式。
- `ImageCompressor` 各平台具体分辨率与质量参数微调（在满足各平台文件大小上限约束的前提下）。
- `AccountEditPresenter` 内部辅助类与文件拆分组织方式。
- 具体错误文案的微调与非中英文语言的翻译补齐策略。
