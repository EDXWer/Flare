package dev.dimension.flare.ui.screen.compose

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.adaptive.navigationsuite.ExperimentalMaterial3AdaptiveNavigationSuiteApi
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.material3.rememberWideNavigationRailState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import dev.dimension.flare.data.model.appearance.GlobalAppearance
import dev.dimension.flare.data.model.appearance.TimelineAppearance
import dev.dimension.flare.model.MicroBlogKey
import dev.dimension.flare.ui.component.AdaptiveFullScreenDialogScaffold
import dev.dimension.flare.ui.component.AdaptiveFullScreenDialogTags
import dev.dimension.flare.ui.component.FullScreenDialogSceneStrategy
import dev.dimension.flare.ui.component.LocalBottomBarShowing
import dev.dimension.flare.ui.component.LocalGlobalAppearance
import dev.dimension.flare.ui.component.LocalTimelineAppearance
import dev.dimension.flare.ui.component.NavigationSuiteScaffold2
import dev.dimension.flare.ui.component.platform.LocalWindowSizeClass
import dev.dimension.flare.ui.component.platform.WindowSizeClass
import dev.dimension.flare.ui.component.status.StatusVisibilityComponent
import dev.dimension.flare.ui.model.UiHandle
import dev.dimension.flare.ui.model.UiProfile
import dev.dimension.flare.ui.model.UiTimelineV2
import dev.dimension.flare.ui.model.createSampleUser
import dev.dimension.flare.ui.render.toUiPlainText
import dev.dimension.flare.ui.route.AndroidNavDisplay
import kotlinx.collections.immutable.toPersistentList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalMaterial3Api::class)
class AdaptiveComposeDialogTest {
    @get:Rule
    val compose = createComposeRule()

    private data object HomeKey : NavKey

    private data object ComposeKey : NavKey

    private fun sampleProfile(
        id: String,
        rawHandle: String,
        host: String,
        displayOverride: String? = null,
        displayName: String = rawHandle,
    ): UiProfile =
        createSampleUser().copy(
            key = MicroBlogKey(id, host),
            handle = UiHandle(raw = rawHandle, host = host, displayOverride = displayOverride),
            avatar = null,
            banner = null,
            nameInternal = displayName.toUiPlainText(),
        )

    @Test
    fun compactFullScreenPlacesPostButtonInTopHeaderAboveBodyAndHidesDraftButton() {
        val backStack = mutableStateListOf<NavKey>(HomeKey, ComposeKey)

        compose.setContent {
            MaterialExpressiveTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides WindowSizeClass.Compact) {
                    val strategy = remember { FullScreenDialogSceneStrategy<NavKey>(isCompact = true) }
                    val provider =
                        remember {
                            { key: NavKey ->
                                when (key) {
                                    HomeKey -> {
                                        NavEntry(key) {
                                            Box(Modifier.fillMaxSize().testTag("home_backdrop"))
                                        }
                                    }

                                    ComposeKey -> {
                                        NavEntry(
                                            key,
                                            metadata = FullScreenDialogSceneStrategy.fullScreenDialog(),
                                        ) {
                                            AdaptiveFullScreenDialogScaffold(
                                                isDialog = false,
                                                title = { Text("Compose") },
                                                onDismiss = { backStack.removeLastOrNull() },
                                                primaryAction = {
                                                    Button(
                                                        onClick = {},
                                                        shape = CircleShape,
                                                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                                                        modifier = Modifier.heightIn(min = 40.dp).testTag("post_btn"),
                                                    ) {
                                                        Text("Post")
                                                    }
                                                },
                                                bottomBarTrailing = {
                                                    ComposeCharacterCounter(remaining = 450, maxLength = 500)
                                                },
                                            ) {
                                                Text("Pure editor body", modifier = Modifier.testTag("editor_body"))
                                            }
                                        }
                                    }

                                    else -> {
                                        error("Unexpected key: $key")
                                    }
                                }
                            }
                        }

                    AndroidNavDisplay(
                        entries =
                            rememberDecoratedNavEntries(
                                backStack = backStack,
                                entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()),
                                entryProvider = provider,
                            ),
                        sceneStrategies = remember(strategy) { listOf(strategy) },
                        cornerShape = null,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        popTransitionSpec = { fadeIn() togetherWith fadeOut() },
                        onBack = { backStack.removeLastOrNull() },
                    )
                }
            }
        }

        compose.onNodeWithText("Post").assertIsDisplayed()
        compose.onNodeWithText("Drafts").assertDoesNotExist()
        val postBounds = compose.onNodeWithTag("post_btn").getUnclippedBoundsInRoot()
        val bodyBounds = compose.onNodeWithTag(AdaptiveFullScreenDialogTags.BODY).getUnclippedBoundsInRoot()
        val bottomBarBounds = compose.onNodeWithTag(AdaptiveFullScreenDialogTags.BOTTOM_BAR).getUnclippedBoundsInRoot()
        assertTrue(
            "Expected Post button (${postBounds.bottom}) to sit above body (${bodyBounds.top}) on Compact",
            postBounds.bottom <= bodyBounds.top + 4.dp,
        )
        assertTrue(
            "Expected DockedToolbar (${bottomBarBounds.top}) to sit below body (${bodyBounds.top})",
            bottomBarBounds.top >= bodyBounds.top,
        )
    }

    @Test
    fun mediumModalDialogCapsWidthAt560dpMovesPostToFooterAndPreservesStateAcrossFoldUnfold() {
        var windowSize by mutableStateOf(WindowSizeClass.Expanded)
        val backStack = mutableStateListOf<NavKey>(HomeKey, ComposeKey)

        compose.setContent {
            MaterialExpressiveTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSize) {
                    val isCompact = windowSize == WindowSizeClass.Compact
                    val strategy = remember(isCompact) { FullScreenDialogSceneStrategy<NavKey>(isCompact = isCompact) }
                    val provider =
                        remember {
                            { key: NavKey ->
                                when (key) {
                                    HomeKey -> {
                                        NavEntry(key) {
                                            Box(Modifier.fillMaxSize().testTag("home_backdrop"))
                                        }
                                    }

                                    ComposeKey -> {
                                        NavEntry(
                                            key,
                                            metadata = FullScreenDialogSceneStrategy.fullScreenDialog(),
                                        ) {
                                            val textFieldState = rememberTextFieldState(initialText = "Draft survives fold")
                                            AdaptiveFullScreenDialogScaffold(
                                                title = { Text("Compose") },
                                                onDismiss = { backStack.removeLastOrNull() },
                                                primaryAction = {
                                                    Button(
                                                        onClick = {},
                                                        shape = CircleShape,
                                                        modifier = Modifier.testTag("post_btn"),
                                                    ) {
                                                        Text("Post")
                                                    }
                                                },
                                                bottomBarTrailing = {
                                                    ComposeCharacterCounter(remaining = 480, maxLength = 500)
                                                },
                                            ) {
                                                TextField(
                                                    state = textFieldState,
                                                    lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 4),
                                                    contentPadding = PaddingValues(0.dp),
                                                    modifier = Modifier.fillMaxWidth().testTag("editor_field"),
                                                    colors =
                                                        TextFieldDefaults.colors(
                                                            focusedContainerColor = Color.Transparent,
                                                            unfocusedContainerColor = Color.Transparent,
                                                            focusedIndicatorColor = Color.Transparent,
                                                            unfocusedIndicatorColor = Color.Transparent,
                                                        ),
                                                )
                                            }
                                        }
                                    }

                                    else -> {
                                        error("Unexpected key: $key")
                                    }
                                }
                            }
                        }

                    AndroidNavDisplay(
                        entries =
                            rememberDecoratedNavEntries(
                                backStack = backStack,
                                entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()),
                                entryProvider = provider,
                            ),
                        sceneStrategies = remember(strategy) { listOf(strategy) },
                        cornerShape = null,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        popTransitionSpec = { fadeIn() togetherWith fadeOut() },
                        onBack = { backStack.removeLastOrNull() },
                    )
                }
            }
        }

        // Expanded/Medium modal dialog assertions
        val containerBounds = compose.onNodeWithTag(AdaptiveFullScreenDialogTags.CONTAINER).getUnclippedBoundsInRoot()
        val containerWidth = containerBounds.right - containerBounds.left
        assertTrue("Expected dialog width ($containerWidth) <= 562.dp", containerWidth <= 562.dp)

        val postBoundsExpanded = compose.onNodeWithTag("post_btn").getUnclippedBoundsInRoot()
        val bodyBoundsExpanded = compose.onNodeWithTag(AdaptiveFullScreenDialogTags.BODY).getUnclippedBoundsInRoot()
        assertTrue(
            "Expected Post button (${postBoundsExpanded.top}) in bottom footer below body (${bodyBoundsExpanded.bottom})",
            postBoundsExpanded.top >= bodyBoundsExpanded.bottom - 4.dp,
        )
        compose.onNodeWithText("Draft survives fold").assertIsDisplayed()

        // Fold to Compact -> text persists and Post moves back to top header
        compose.runOnIdle { windowSize = WindowSizeClass.Compact }
        compose.onNodeWithText("Draft survives fold").assertIsDisplayed()
        val postBoundsCompact = compose.onNodeWithTag("post_btn").getUnclippedBoundsInRoot()
        val bodyBoundsCompact = compose.onNodeWithTag(AdaptiveFullScreenDialogTags.BODY).getUnclippedBoundsInRoot()
        assertTrue(
            "Expected Post button (${postBoundsCompact.bottom}) in top header on Compact (${bodyBoundsCompact.top})",
            postBoundsCompact.bottom <= bodyBoundsCompact.top + 4.dp,
        )

        // Unfold back to Expanded -> text still persists
        compose.runOnIdle { windowSize = WindowSizeClass.Expanded }
        compose.onNodeWithText("Draft survives fold").assertIsDisplayed()
    }

    @Test
    fun accountPickerHandlesSixDistinctUsernamesWithoutJumpingAndEnforcesLastAccount() {
        val accounts =
            listOf(
                sampleProfile("1", "tlaster", "misskey.io", displayName = "Tlaster"),
                sampleProfile("2", "shinobu_dev", "mastodon.social", displayName = "Shinobu K."),
                sampleProfile(
                    "3",
                    "flareapp.bsky.social",
                    "bsky.social",
                    displayOverride = "@flareapp.bsky.social",
                    displayName = "Flare App",
                ),
                sampleProfile("4", "neko_lens", "mstdn.jp", displayName = "Neko Lens"),
                sampleProfile("5", "kuro_notes", "misskey.design", displayName = "Kuro Notes"),
                sampleProfile("6", "pixel_daily", "pixelfed.social", displayName = "Pixel Daily"),
            )

        compose.setContent {
            MaterialExpressiveTheme {
                CompositionLocalProvider(LocalTimelineAppearance provides TimelineAppearance()) {
                    var selectedKeys by remember { mutableStateOf(accounts.map { it.key }.toSet()) }
                    var showPicker by remember { mutableStateOf(false) }
                    val selectedProfiles = accounts.filter { it.key in selectedKeys }
                    val summary =
                        formatComposeAccountSummary(
                            selectedProfiles = selectedProfiles,
                            selectAccountsFallback = "Select posting accounts",
                            multiSummaryFormat = { first, total -> "$first ($total accounts)" },
                        )
                    val toggleAccount: (MicroBlogKey) -> Unit = { key ->
                        if (key in selectedKeys) {
                            if (selectedKeys.size > 1) selectedKeys = selectedKeys - key
                        } else {
                            selectedKeys = selectedKeys + key
                        }
                    }

                    AdaptiveFullScreenDialogScaffold(
                        isDialog = false,
                        title = { Text("Compose") },
                        subtitle = {
                            ComposeAccountSubtitle(
                                summary = summary,
                                showChevron = true,
                                ringColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            )
                        },
                        onSubtitleClick = { showPicker = true },
                        onDismiss = {},
                        primaryAction = { Button(onClick = {}) { Text("Post") } },
                    ) {
                        Text("Editor")
                    }

                    if (showPicker) {
                        ComposeAccountPickerOverlay(
                            accounts = accounts,
                            selectedKeys = selectedKeys,
                            isExpandedLayout = false,
                            onSelectSingle = { target -> selectedKeys = setOf(target) },
                            onToggleAccount = toggleAccount,
                            onSelectAll = { selectedKeys = accounts.map { it.key }.toSet() },
                            onKeepFirstOnly = {
                                selectedProfiles.firstOrNull()?.let { first -> selectedKeys = setOf(first.key) }
                            },
                            onDismiss = { showPicker = false },
                        )
                    }
                }
            }
        }

        // Verify capped 3 + (+3) badge (decorative semantics cleared) and formatted label
        compose.onNodeWithTag(ComposeAccountPickerTags.OVERFLOW_BADGE, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("@tlaster (6 accounts)", useUnmergedTree = true).assertIsDisplayed()

        // Open picker
        compose.onNodeWithTag(AdaptiveFullScreenDialogTags.SUBTITLE).performClick()
        compose.onNodeWithTag(ComposeAccountPickerTags.PICKER_LIST).assertIsDisplayed()

        // Toggling first checkbox must NOT re-sort/jump its row position while open
        val firstKey = accounts[0].key
        val secondKey = accounts[1].key
        val row0TopBefore = compose.onNodeWithTag(ComposeAccountPickerTags.rowTag(firstKey)).getUnclippedBoundsInRoot().top
        compose.onNodeWithTag(ComposeAccountPickerTags.checkboxTag(firstKey)).performClick()
        val row0TopAfter = compose.onNodeWithTag(ComposeAccountPickerTags.rowTag(firstKey)).getUnclippedBoundsInRoot().top
        assertEquals(row0TopBefore, row0TopAfter)

        // Tap "Single account" -> reduces to 1 selected account and disables sole remaining checkbox
        compose.onNodeWithText("Single account").performClick()
        compose.onNodeWithTag(ComposeAccountPickerTags.checkboxTag(secondKey)).assertIsNotEnabled()

        // Tap another account row -> switches exclusively to that account and closes picker
        compose.onNodeWithTag(ComposeAccountPickerTags.rowTag(accounts[2].key)).performClick()
        compose.onNodeWithTag(ComposeAccountPickerTags.PICKER_LIST).assertDoesNotExist()
        compose.onNodeWithText("@flareapp.bsky.social").assertIsDisplayed()
    }

    @Test
    fun visibilityIconButtonUpdatesStateDescriptionAndCloseShowsDiscardDialog() {
        var dismissed = false

        compose.setContent {
            MaterialExpressiveTheme {
                var visibility by remember { mutableStateOf(UiTimelineV2.Post.Visibility.Public) }
                var showConfirm by rememberSaveable { mutableStateOf(false) }

                BackHandler(enabled = true) { showConfirm = true }

                AdaptiveFullScreenDialogScaffold(
                    isDialog = false,
                    title = { Text("Compose") },
                    onDismiss = { showConfirm = true },
                    primaryAction = { Button(onClick = {}) { Text("Post") } },
                    bottomBarLeading = {
                        val visibilityLabel =
                            if (visibility == UiTimelineV2.Post.Visibility.Public) "Public" else "Followers"
                        IconButton(
                            onClick = {
                                visibility =
                                    if (visibility == UiTimelineV2.Post.Visibility.Public) {
                                        UiTimelineV2.Post.Visibility.Followers
                                    } else {
                                        UiTimelineV2.Post.Visibility.Public
                                    }
                            },
                            modifier =
                                Modifier.semantics {
                                    contentDescription = "Change visibility"
                                    stateDescription = visibilityLabel
                                },
                        ) {
                            Box(modifier = Modifier.clearAndSetSemantics {}) {
                                StatusVisibilityComponent(visibility = visibility, iconHeight = 18.dp)
                            }
                        }
                    },
                    bottomBarTrailing = {
                        ComposeCharacterCounter(remaining = 18, maxLength = 500)
                    },
                ) {
                    Text("Unsaved text")
                }

                if (showConfirm) {
                    AlertDialog(
                        onDismissRequest = { showConfirm = false },
                        title = { Text("Save draft?") },
                        text = { Text("You have unsaved changes.") },
                        confirmButton = {
                            Button(onClick = { showConfirm = false }) { Text("Save") }
                        },
                        dismissButton = {
                            TextButton(
                                onClick = {
                                    showConfirm = false
                                    dismissed = true
                                },
                            ) {
                                Text("Discard")
                            }
                        },
                    )
                }
            }
        }

        // Visibility starts Public and updates to Followers when tapped
        compose
            .onNodeWithContentDescription("Change visibility")
            .assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "Public"))
        compose.onNodeWithContentDescription("Change visibility").performClick()
        compose
            .onNodeWithContentDescription("Change visibility")
            .assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "Followers"))

        // Tapping Close shows "Save draft?" with "Save" & "Discard"
        compose.onNodeWithContentDescription("Go back").performClick()
        compose.onNodeWithText("Save draft?").assertIsDisplayed()
        compose.onNodeWithText("Save").assertIsDisplayed()
        compose.onNodeWithText("Discard").assertIsDisplayed()
        compose.onNodeWithText("Discard").performClick()
        compose.runOnIdle { assertTrue(dismissed) }
    }

    @Test
    fun mediumModalDialogBackPressInterceptsUnsavedAndDismissesWhenEmpty() {
        val backStack = mutableStateListOf<NavKey>(HomeKey, ComposeKey)
        var hasUnsaved by mutableStateOf(true)
        var dialogBackDispatcher: androidx.activity.OnBackPressedDispatcher? = null

        compose.setContent {
            MaterialExpressiveTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides WindowSizeClass.Expanded) {
                    val strategy = remember { FullScreenDialogSceneStrategy<NavKey>(isCompact = false) }
                    val provider =
                        remember {
                            { key: NavKey ->
                                when (key) {
                                    HomeKey -> {
                                        NavEntry(key) {
                                            Box(Modifier.fillMaxSize().testTag("home_backdrop"))
                                        }
                                    }

                                    ComposeKey -> {
                                        NavEntry(
                                            key,
                                            metadata = FullScreenDialogSceneStrategy.fullScreenDialog(),
                                        ) {
                                            dialogBackDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                                            var showConfirm by rememberSaveable { mutableStateOf(false) }
                                            BackHandler(enabled = hasUnsaved) { showConfirm = true }
                                            AdaptiveFullScreenDialogScaffold(
                                                isDialog = true,
                                                title = { Text("Compose") },
                                                onDismiss = {
                                                    if (hasUnsaved) showConfirm = true else backStack.removeLastOrNull()
                                                },
                                                primaryAction = { Button(onClick = {}) { Text("Post") } },
                                            ) {
                                                Text("Dialog editor")
                                            }
                                            if (showConfirm) {
                                                AlertDialog(
                                                    onDismissRequest = { showConfirm = false },
                                                    title = { Text("Save draft?") },
                                                    confirmButton = {
                                                        Button(onClick = { showConfirm = false }) { Text("Save") }
                                                    },
                                                    dismissButton = {
                                                        TextButton(
                                                            onClick = {
                                                                showConfirm = false
                                                                backStack.removeLastOrNull()
                                                            },
                                                        ) {
                                                            Text("Discard")
                                                        }
                                                    },
                                                )
                                            }
                                        }
                                    }

                                    else -> {
                                        error("Unexpected key: $key")
                                    }
                                }
                            }
                        }

                    AndroidNavDisplay(
                        entries =
                            rememberDecoratedNavEntries(
                                backStack = backStack,
                                entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()),
                                entryProvider = provider,
                            ),
                        sceneStrategies = remember(strategy) { listOf(strategy) },
                        cornerShape = null,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        popTransitionSpec = { fadeIn() togetherWith fadeOut() },
                        onBack = { backStack.removeLastOrNull() },
                    )
                }
            }
        }

        // Unsaved Back press inside Dialog must trigger child BackHandler -> "Save draft?"
        compose.runOnIdle { dialogBackDispatcher?.onBackPressed() }
        compose.onNodeWithText("Save draft?").assertIsDisplayed()
        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithText("Save draft?").assertDoesNotExist()
        compose.onNodeWithText("Dialog editor").assertIsDisplayed()

        // Empty Back press inside Dialog must fall through to FullScreenDialogScene's outer BackHandler -> dismiss
        compose.runOnIdle {
            hasUnsaved = false
        }
        compose.runOnIdle { dialogBackDispatcher?.onBackPressed() }
        compose.onNodeWithText("Dialog editor").assertDoesNotExist()
        compose.onNodeWithTag("home_backdrop").assertIsDisplayed()
    }

    @Test
    fun expandedAccountPickerDialogSwitchesSingleAccountAndDismisses() {
        val accounts =
            listOf(
                sampleProfile("1", "tlaster", "misskey.io", displayName = "Tlaster"),
                sampleProfile("2", "shinobu_dev", "mastodon.social", displayName = "Shinobu K."),
                sampleProfile(
                    "3",
                    "flareapp.bsky.social",
                    "bsky.social",
                    displayOverride = "@flareapp.bsky.social",
                    displayName = "Flare App",
                ),
            )

        compose.setContent {
            MaterialExpressiveTheme {
                CompositionLocalProvider(LocalTimelineAppearance provides TimelineAppearance()) {
                    var selectedKeys by remember { mutableStateOf(setOf(accounts[0].key, accounts[1].key)) }
                    var showPicker by remember { mutableStateOf(true) }
                    val toggleAccount: (MicroBlogKey) -> Unit = { key ->
                        if (key in selectedKeys) {
                            if (selectedKeys.size > 1) selectedKeys = selectedKeys - key
                        } else {
                            selectedKeys = selectedKeys + key
                        }
                    }

                    Text(
                        text = selectedKeys.joinToString { it.toString() },
                        modifier = Modifier.testTag("selected_keys_readout"),
                    )

                    if (showPicker) {
                        ComposeAccountPickerOverlay(
                            accounts = accounts,
                            selectedKeys = selectedKeys,
                            isExpandedLayout = true,
                            onSelectSingle = { target -> selectedKeys = setOf(target) },
                            onToggleAccount = toggleAccount,
                            onSelectAll = { selectedKeys = accounts.map { it.key }.toSet() },
                            onKeepFirstOnly = {
                                accounts.firstOrNull { it.key in selectedKeys }?.let { first ->
                                    selectedKeys = setOf(first.key)
                                }
                            },
                            onDismiss = { showPicker = false },
                        )
                    }
                }
            }
        }

        compose.onNodeWithTag(ComposeAccountPickerTags.PICKER_LIST).assertIsDisplayed()
        compose.onNodeWithTag(ComposeAccountPickerTags.rowTag(accounts[2].key)).performClick()
        compose.onNodeWithTag(ComposeAccountPickerTags.PICKER_LIST).assertDoesNotExist()
        compose.onNodeWithText(accounts[2].key.toString()).assertIsDisplayed()
    }

    @OptIn(ExperimentalMaterial3AdaptiveNavigationSuiteApi::class)
    @Test
    fun navigationSuiteScaffoldHidesBottomChromeWhenShowNavigationChromeIsFalse() {
        var showChrome by mutableStateOf(true)

        compose.setContent {
            MaterialExpressiveTheme {
                CompositionLocalProvider(
                    LocalGlobalAppearance provides GlobalAppearance(),
                    LocalTimelineAppearance provides TimelineAppearance(),
                ) {
                    val railState = rememberWideNavigationRailState()
                    NavigationSuiteScaffold2(
                        wideNavigationRailState = railState,
                        layoutType = NavigationSuiteType.NavigationBar,
                        showFab = false,
                        showNavigationChrome = showChrome,
                        navigationSuiteItems = {
                            item(
                                selected = true,
                                onClick = {},
                                icon = { Text("HomeTabIcon") },
                                label = { Text("HomeTab") },
                            )
                        },
                        secondaryItems = {},
                    ) {
                        Text(
                            text = "BottomBarShowing=${LocalBottomBarShowing.current}",
                            modifier = Modifier.testTag("bottom_bar_showing"),
                        )
                    }
                }
            }
        }

        compose.onNodeWithText("BottomBarShowing=true").assertIsDisplayed()
        compose.onNodeWithText("HomeTabIcon").assertIsDisplayed()

        compose.runOnIdle { showChrome = false }
        compose.onNodeWithText("BottomBarShowing=false").assertIsDisplayed()
        compose.onNodeWithText("HomeTabIcon").assertDoesNotExist()
    }

    @Test
    fun pollCardOmitsLimitsHintAndHidesRemoveButtonForFirstTwoOptions() {
        compose.setContent {
            MaterialExpressiveTheme {
                val options =
                    remember {
                        listOf(
                            TextFieldState("First option"),
                            TextFieldState("Second option"),
                            TextFieldState("Third option"),
                        ).toPersistentList()
                    }
                ComposePollCard(
                    visible = true,
                    allowsMultiple = true,
                    pollSingleChoice = true,
                    isSupported = true,
                    canAddPollOption = true,
                    options = options,
                    expiredAt = PollExpiration.Days1,
                    showExpirationMenu = false,
                    keyboardOptions = KeyboardOptions.Default,
                    onSelectSingleChoice = {},
                    onAddOption = {},
                    onRemoveOption = {},
                    onShowExpirationMenu = {},
                    onSelectExpiration = {},
                )
            }
        }

        compose.onNodeWithText("Enter 2 to", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("Remove poll option 1").assertDoesNotExist()
        compose.onNodeWithContentDescription("Remove poll option 2").assertDoesNotExist()
        compose.onNodeWithContentDescription("Remove poll option 3").assertIsDisplayed()
        compose.onNodeWithText("Add poll option").assertIsDisplayed()
        compose.onNodeWithText("1 day").assertIsDisplayed()
    }

    @Test
    fun headerShowsSecondaryDraftsActionOnCompactAndExpandedLayouts() {
        var isDialog by mutableStateOf(false)
        var draftClicks = 0

        compose.setContent {
            MaterialExpressiveTheme {
                AdaptiveFullScreenDialogScaffold(
                    isDialog = isDialog,
                    title = { Text("Compose") },
                    onDismiss = {},
                    secondaryAction = {
                        TextButton(
                            onClick = { draftClicks++ },
                            modifier = Modifier.testTag("drafts_btn"),
                        ) {
                            Text("Drafts")
                        }
                    },
                    primaryAction = {
                        Button(
                            onClick = {},
                            modifier = Modifier.testTag("post_btn"),
                        ) {
                            Text("Post")
                        }
                    },
                ) {
                    Text("Body")
                }
            }
        }

        // Compact: Drafts appears in top header to the left of Post, above body
        val draftsCompact = compose.onNodeWithTag("drafts_btn").getUnclippedBoundsInRoot()
        val postCompact = compose.onNodeWithTag("post_btn").getUnclippedBoundsInRoot()
        val bodyCompact = compose.onNodeWithTag(AdaptiveFullScreenDialogTags.BODY).getUnclippedBoundsInRoot()
        assertTrue("Expected Drafts to the left of Post on Compact", draftsCompact.right <= postCompact.left + 4.dp)
        assertTrue("Expected Drafts above body on Compact", draftsCompact.bottom <= bodyCompact.top + 4.dp)
        compose.onNodeWithTag("drafts_btn").performClick()
        compose.runOnIdle { assertEquals(1, draftClicks) }

        // Expanded dialog: Drafts stays in top header above body while Post is in footer
        compose.runOnIdle { isDialog = true }
        val draftsDialog = compose.onNodeWithTag("drafts_btn").getUnclippedBoundsInRoot()
        val bodyDialog = compose.onNodeWithTag(AdaptiveFullScreenDialogTags.BODY).getUnclippedBoundsInRoot()
        assertTrue("Expected Drafts in top header above body on Dialog", draftsDialog.bottom <= bodyDialog.top + 4.dp)
        compose.onNodeWithTag("drafts_btn").performClick()
        compose.runOnIdle { assertEquals(2, draftClicks) }
    }
}
