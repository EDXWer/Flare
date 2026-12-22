package dev.dimension.flare.ui.screen.settings

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import compose.icons.FontAwesomeIcons
import compose.icons.fontawesomeicons.Solid
import compose.icons.fontawesomeicons.solid.Camera
import compose.icons.fontawesomeicons.solid.ChevronRight
import compose.icons.fontawesomeicons.solid.Image
import compose.icons.fontawesomeicons.solid.Link
import compose.icons.fontawesomeicons.solid.Plus
import compose.icons.fontawesomeicons.solid.RotateLeft
import compose.icons.fontawesomeicons.solid.Trash
import compose.icons.fontawesomeicons.solid.User
import compose.icons.fontawesomeicons.solid.Xmark
import dev.dimension.flare.R
import dev.dimension.flare.common.FileItem
import dev.dimension.flare.data.datasource.microblog.account.AccountEditField
import dev.dimension.flare.data.datasource.microblog.account.AccountEditValidationError
import dev.dimension.flare.data.datasource.microblog.account.AccountSettingDestination
import dev.dimension.flare.data.datasource.microblog.account.AccountSettingEntry
import dev.dimension.flare.data.datasource.microblog.account.ProfileImageChange
import dev.dimension.flare.model.MicroBlogKey
import dev.dimension.flare.ui.component.BackButton
import dev.dimension.flare.ui.component.FAIcon
import dev.dimension.flare.ui.component.FlareDropdownMenu
import dev.dimension.flare.ui.component.FlareScaffold
import dev.dimension.flare.ui.component.FlareTopAppBar
import dev.dimension.flare.ui.component.NetworkImage
import dev.dimension.flare.ui.component.resolveText
import dev.dimension.flare.ui.component.toImageVector
import dev.dimension.flare.ui.model.UiState
import dev.dimension.flare.ui.model.UiStrings
import dev.dimension.flare.ui.model.UiText
import dev.dimension.flare.ui.model.toUiImage
import dev.dimension.flare.ui.presenter.invoke
import dev.dimension.flare.ui.presenter.settings.AccountEditFormState
import dev.dimension.flare.ui.presenter.settings.AccountEditPresenter
import dev.dimension.flare.ui.presenter.settings.AccountEditState
import dev.dimension.flare.ui.presenter.settings.EditableFieldState
import dev.dimension.flare.ui.presenter.settings.EditableImageState
import dev.dimension.flare.ui.presenter.settings.EditableSectionState
import dev.dimension.flare.ui.presenter.settings.EditableTextState
import dev.dimension.flare.ui.theme.screenHorizontalPadding
import dev.dimension.flare.ui.theme.segmentedShapes2
import dev.dimension.flare.ui.theme.single
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.tlaster.precompose.molecule.producePresenter

private val AccountEditBannerHeight = 156.dp
private val AccountEditAvatarSize = 96.dp

private enum class ImagePickerTarget {
    Banner,
    Avatar,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AccountEditScreen(
    accountKey: MicroBlogKey,
    onBack: () -> Unit,
    onOpenNostrRelays: (MicroBlogKey) -> Unit,
    onOpenPluginSettings: (String) -> Unit,
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val state by producePresenter(key = "account_edit_$accountKey") {
        remember(accountKey) { AccountEditPresenter(accountKey) }.invoke()
    }
    val latestOnBack by rememberUpdatedState(onBack)
    val savedMessage = stringResource(id = R.string.media_save_success)

    var showDiscardDialog by remember(accountKey) { mutableStateOf(false) }
    var activeUrlDialogTarget by remember(accountKey) { mutableStateOf<ImagePickerTarget?>(null) }
    var bannerLocalUri by remember(accountKey) { mutableStateOf<Pair<FileItem, Uri>?>(null) }
    var avatarLocalUri by remember(accountKey) { mutableStateOf<Pair<FileItem, Uri>?>(null) }

    val shouldConfirmDiscard = state.hasUnsavedChanges && !state.saveSucceeded
    val requestBack: () -> Unit = {
        if (shouldConfirmDiscard) {
            showDiscardDialog = true
        } else {
            onBack()
        }
    }

    BackHandler(enabled = shouldConfirmDiscard) {
        showDiscardDialog = true
    }

    LaunchedEffect(state.saveSucceeded) {
        if (state.saveSucceeded) {
            Toast.makeText(context, savedMessage, Toast.LENGTH_SHORT).show()
            latestOnBack()
        }
    }

    val bannerPicker =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.PickVisualMedia(),
        ) { uri ->
            if (uri != null) {
                runCatching { FileItem(context, uri) }.getOrNull()?.let { file ->
                    bannerLocalUri = file to uri
                    state.setBannerFile(file)
                }
            }
        }
    val avatarPicker =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.PickVisualMedia(),
        ) { uri ->
            if (uri != null) {
                runCatching { FileItem(context, uri) }.getOrNull()?.let { file ->
                    avatarLocalUri = file to uri
                    state.setAvatarFile(file)
                }
            }
        }

    val titleText =
        UiText
            .Localized(
                if (state.availability.canEditProfile) {
                    UiStrings.AccountEditTitle
                } else {
                    UiStrings.AccountSettingsTitle
                },
            ).resolveText()

    FlareScaffold(
        topBar = {
            FlareTopAppBar(
                title = { Text(text = titleText) },
                navigationIcon = { BackButton(onBack = requestBack) },
                actions = {
                    if (state.availability.canEditProfile) {
                        if (state.isSaving) {
                            CircularProgressIndicator(
                                modifier =
                                    Modifier
                                        .padding(end = 16.dp)
                                        .size(20.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            TextButton(
                                onClick = state::save,
                                enabled = state.canSave,
                            ) {
                                Text(text = UiText.Localized(UiStrings.AccountEditSave).resolveText())
                            }
                        }
                    }
                },
            )
        },
    ) { contentPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(contentPadding)
                    .imePadding()
                    .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            state.saveError?.let { errorText ->
                SaveErrorBanner(
                    message = errorText.resolveText(),
                    onDismiss = state::clearSaveError,
                    modifier = Modifier.padding(horizontal = screenHorizontalPadding),
                )
            }

            if (state.availability.canEditProfile) {
                when (val draftState = state.profileDraftState) {
                    is UiState.Loading -> {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                    }

                    is UiState.Error -> {
                        ProfileDraftErrorCard(
                            error = draftState.throwable,
                            onRetry = state::retryLoad,
                            modifier = Modifier.padding(horizontal = screenHorizontalPadding),
                        )
                    }

                    is UiState.Success -> {
                        AccountEditFormContent(
                            form = draftState.data,
                            state = state,
                            bannerLocalUri = bannerLocalUri,
                            avatarLocalUri = avatarLocalUri,
                            onPickBanner = {
                                bannerPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                            onPickAvatar = {
                                avatarPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                            onEnterBannerUrl = { activeUrlDialogTarget = ImagePickerTarget.Banner },
                            onEnterAvatarUrl = { activeUrlDialogTarget = ImagePickerTarget.Avatar },
                            onResetBanner = {
                                bannerLocalUri = null
                                state.resetBanner()
                            },
                            onResetAvatar = {
                                avatarLocalUri = null
                                state.resetAvatar()
                            },
                        )
                    }

                    null -> Unit
                }
            }

            if (state.settingEntries.isNotEmpty()) {
                AccountSettingEntriesSection(
                    entries = state.settingEntries,
                    onEntryClick = { entry ->
                        when (entry) {
                            is AccountSettingEntry.Navigation -> {
                                when (val destination = entry.destination) {
                                    is AccountSettingDestination.NostrRelays ->
                                        onOpenNostrRelays(destination.accountKey)

                                    is AccountSettingDestination.PluginSettingsPage ->
                                        onOpenPluginSettings(destination.pluginId)

                                    is AccountSettingDestination.ExternalUrl ->
                                        runCatching { uriHandler.openUri(destination.url) }
                                }
                            }
                        }
                    },
                    modifier = Modifier.padding(horizontal = screenHorizontalPadding),
                )
            }
        }
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text(text = UiText.Localized(UiStrings.AccountEditDiscardTitle).resolveText()) },
            text = { Text(text = UiText.Localized(UiStrings.AccountEditDiscardMessage).resolveText()) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardDialog = false
                        onBack()
                    },
                ) {
                    Text(
                        text = UiText.Localized(UiStrings.AccountEditDiscardConfirm).resolveText(),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text(text = UiText.Localized(UiStrings.Cancel).resolveText())
                }
            },
        )
    }

    val currentForm = (state.profileDraftState as? UiState.Success)?.data
    activeUrlDialogTarget?.let { target ->
        val slot =
            when (target) {
                ImagePickerTarget.Banner -> currentForm?.banner
                ImagePickerTarget.Avatar -> currentForm?.avatar
            }
        if (slot != null) {
            val initialUrl =
                when (val change = slot.change) {
                    is ProfileImageChange.SetUrl -> change.url
                    else -> slot.currentUrl.orEmpty()
                }
            ImageUrlInputDialog(
                title =
                    UiText
                        .Localized(
                            if (target == ImagePickerTarget.Banner) {
                                UiStrings.AccountEditBanner
                            } else {
                                UiStrings.AccountEditAvatar
                            },
                        ).resolveText(),
                initialUrl = initialUrl,
                onDismiss = { activeUrlDialogTarget = null },
                onConfirm = { url ->
                    when (target) {
                        ImagePickerTarget.Banner -> state.setBannerUrl(url)
                        ImagePickerTarget.Avatar -> state.setAvatarUrl(url)
                    }
                    activeUrlDialogTarget = null
                },
            )
        } else {
            activeUrlDialogTarget = null
        }
    }
}

@Composable
private fun SaveErrorBanner(
    message: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onDismiss) {
                FAIcon(
                    imageVector = FontAwesomeIcons.Solid.Xmark,
                    contentDescription = stringResource(id = android.R.string.cancel),
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
    }
}

@Composable
private fun ProfileDraftErrorCard(
    error: Throwable,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = error.message?.takeIf { it.isNotBlank() } ?: stringResource(id = R.string.account_item_error_message),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = onRetry) {
                Text(text = stringResource(id = R.string.status_loadmore_error_retry))
            }
        }
    }
}

@Composable
private fun AccountEditFormContent(
    form: AccountEditFormState,
    state: AccountEditState,
    bannerLocalUri: Pair<FileItem, Uri>?,
    avatarLocalUri: Pair<FileItem, Uri>?,
    onPickBanner: () -> Unit,
    onPickAvatar: () -> Unit,
    onEnterBannerUrl: () -> Unit,
    onEnterAvatarUrl: () -> Unit,
    onResetBanner: () -> Unit,
    onResetAvatar: () -> Unit,
) {
    val enabled = !state.isSaving
    if (form.banner != null || form.avatar != null) {
        ProfileImagesEditor(
            banner = form.banner,
            avatar = form.avatar,
            bannerLocalUri = bannerLocalUri,
            avatarLocalUri = avatarLocalUri,
            enabled = enabled,
            onPickBanner = onPickBanner,
            onEnterBannerUrl = onEnterBannerUrl,
            onRemoveBanner = state::removeBanner,
            onResetBanner = onResetBanner,
            onPickAvatar = onPickAvatar,
            onEnterAvatarUrl = onEnterAvatarUrl,
            onRemoveAvatar = state::removeAvatar,
            onResetAvatar = onResetAvatar,
        )
    }

    if (form.displayName != null || form.bio != null) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = screenHorizontalPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            form.displayName?.let { displayName ->
                EditableCoreTextField(
                    label = UiText.Localized(UiStrings.AccountEditDisplayName).resolveText(),
                    state = displayName,
                    singleLine = true,
                    enabled = enabled,
                    onValueChange = state::updateDisplayName,
                )
            }
            form.bio?.let { bio ->
                EditableCoreTextField(
                    label = UiText.Localized(UiStrings.AccountEditBio).resolveText(),
                    state = bio,
                    singleLine = false,
                    enabled = enabled,
                    onValueChange = state::updateBio,
                )
            }
        }
    }

    form.sections.forEach { section ->
        EditableSectionBlock(
            section = section,
            state = state,
            enabled = enabled,
            modifier = Modifier.padding(horizontal = screenHorizontalPadding),
        )
    }
}

@Composable
private fun ProfileImagesEditor(
    banner: EditableImageState?,
    avatar: EditableImageState?,
    bannerLocalUri: Pair<FileItem, Uri>?,
    avatarLocalUri: Pair<FileItem, Uri>?,
    enabled: Boolean,
    onPickBanner: () -> Unit,
    onEnterBannerUrl: () -> Unit,
    onRemoveBanner: () -> Unit,
    onResetBanner: () -> Unit,
    onPickAvatar: () -> Unit,
    onEnterAvatarUrl: () -> Unit,
    onRemoveAvatar: () -> Unit,
    onResetAvatar: () -> Unit,
) {
    var showBannerMenu by remember { mutableStateOf(false) }
    var showAvatarMenu by remember { mutableStateOf(false) }
    val bannerLabel = UiText.Localized(UiStrings.AccountEditBanner).resolveText()
    val avatarLabel = UiText.Localized(UiStrings.AccountEditAvatar).resolveText()

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.fillMaxWidth()) {
            if (banner != null) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(AccountEditBannerHeight)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            .clickable(enabled = enabled) { showBannerMenu = true },
                ) {
                    EditableImagePreview(
                        imageState = banner,
                        localUri = bannerLocalUri,
                        contentDescription = bannerLabel,
                        isAvatar = false,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f),
                        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                        shape = CircleShape,
                        modifier =
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(12.dp),
                    ) {
                        FAIcon(
                            imageVector = FontAwesomeIcons.Solid.Camera,
                            contentDescription = bannerLabel,
                            modifier = Modifier.padding(10.dp).size(16.dp),
                            tint = MaterialTheme.colorScheme.inverseOnSurface,
                        )
                    }
                    ImageActionMenu(
                        expanded = showBannerMenu,
                        imageState = banner,
                        onDismiss = { showBannerMenu = false },
                        onChooseImage = onPickBanner,
                        onEnterUrl = onEnterBannerUrl,
                        onRemove = onRemoveBanner,
                        onReset = onResetBanner,
                    )
                }
            }

            if (avatar != null) {
                val avatarTopPadding =
                    if (banner != null) {
                        AccountEditBannerHeight - AccountEditAvatarSize / 2
                    } else {
                        8.dp
                    }
                Box(
                    modifier =
                        Modifier
                            .padding(start = screenHorizontalPadding, top = avatarTopPadding),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(AccountEditAvatarSize)
                                .clickable(enabled = enabled) { showAvatarMenu = true },
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .border(3.dp, MaterialTheme.colorScheme.background, CircleShape),
                        ) {
                            EditableImagePreview(
                                imageState = avatar,
                                localUri = avatarLocalUri,
                                contentDescription = avatarLabel,
                                isAvatar = true,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.65f),
                            shape = CircleShape,
                            modifier =
                                Modifier
                                    .align(Alignment.BottomEnd)
                                    .border(2.dp, MaterialTheme.colorScheme.background, CircleShape),
                        ) {
                            FAIcon(
                                imageVector = FontAwesomeIcons.Solid.Camera,
                                contentDescription = avatarLabel,
                                modifier = Modifier.padding(6.dp).size(12.dp),
                                tint = MaterialTheme.colorScheme.inverseOnSurface,
                            )
                        }
                    }
                    ImageActionMenu(
                        expanded = showAvatarMenu,
                        imageState = avatar,
                        onDismiss = { showAvatarMenu = false },
                        onChooseImage = onPickAvatar,
                        onEnterUrl = onEnterAvatarUrl,
                        onRemove = onRemoveAvatar,
                        onReset = onResetAvatar,
                    )
                }
            }
        }

        banner?.error?.let { error ->
            Text(
                text = "$bannerLabel: ${error.toDisplayText()}",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = screenHorizontalPadding),
            )
        }
        avatar?.error?.let { error ->
            Text(
                text = "$avatarLabel: ${error.toDisplayText()}",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = screenHorizontalPadding),
            )
        }
    }
}

@Composable
private fun EditableImagePreview(
    imageState: EditableImageState,
    localUri: Pair<FileItem, Uri>?,
    contentDescription: String,
    isAvatar: Boolean,
    modifier: Modifier = Modifier,
) {
    when (val change = imageState.change) {
        is ProfileImageChange.Upload -> {
            val matchingUri = localUri?.takeIf { it.first === change.file }?.second
            if (matchingUri != null) {
                AsyncImage(
                    model = matchingUri,
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    modifier = modifier,
                )
            } else {
                val bytes by produceState<ByteArray?>(initialValue = null, key1 = change.file) {
                    value =
                        try {
                            withContext(Dispatchers.IO) { change.file.readBytes() }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Throwable) {
                            null
                        }
                }
                if (bytes != null) {
                    AsyncImage(
                        model = bytes,
                        contentDescription = contentDescription,
                        contentScale = ContentScale.Crop,
                        modifier = modifier,
                    )
                } else {
                    ImagePlaceholder(isAvatar = isAvatar, modifier = modifier)
                }
            }
        }

        is ProfileImageChange.SetUrl -> {
            val trimmed = change.url.trim()
            if (trimmed.isNotEmpty() && imageState.error == null) {
                NetworkImage(
                    model = trimmed.toUiImage(proxy = imageState.proxy),
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    modifier = modifier,
                )
            } else {
                ImagePlaceholder(isAvatar = isAvatar, modifier = modifier)
            }
        }

        ProfileImageChange.Remove -> {
            ImagePlaceholder(isAvatar = isAvatar, modifier = modifier)
        }

        ProfileImageChange.Unchanged -> {
            val media =
                imageState.currentImage
                    ?: imageState.currentUrl?.takeIf { it.isNotBlank() }?.toUiImage(proxy = imageState.proxy)
            if (media != null) {
                NetworkImage(
                    model = media,
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    modifier = modifier,
                )
            } else {
                ImagePlaceholder(isAvatar = isAvatar, modifier = modifier)
            }
        }
    }
}

@Composable
private fun ImagePlaceholder(
    isAvatar: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        FAIcon(
            imageVector = if (isAvatar) FontAwesomeIcons.Solid.User else FontAwesomeIcons.Solid.Image,
            contentDescription = null,
            modifier = Modifier.size(if (isAvatar) 36.dp else 32.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
        )
    }
}

@Composable
private fun ImageActionMenu(
    expanded: Boolean,
    imageState: EditableImageState,
    onDismiss: () -> Unit,
    onChooseImage: () -> Unit,
    onEnterUrl: () -> Unit,
    onRemove: () -> Unit,
    onReset: () -> Unit,
) {
    val hasImage =
        imageState.change !is ProfileImageChange.Remove &&
            (
                imageState.change !is ProfileImageChange.Unchanged ||
                    imageState.currentImage != null ||
                    !imageState.currentUrl.isNullOrBlank()
            )
    FlareDropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
    ) {
        if (imageState.supportsUpload) {
            val chooseLabel = UiText.Localized(UiStrings.AccountEditChooseImage).resolveText()
            DropdownMenuItem(
                text = { Text(text = chooseLabel) },
                leadingIcon = {
                    FAIcon(
                        imageVector = FontAwesomeIcons.Solid.Image,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                onClick = {
                    onDismiss()
                    onChooseImage()
                },
            )
        }
        if (imageState.supportsUrlInput) {
            val urlLabel = UiText.Localized(UiStrings.AccountEditEnterImageUrl).resolveText()
            DropdownMenuItem(
                text = { Text(text = urlLabel) },
                leadingIcon = {
                    FAIcon(
                        imageVector = FontAwesomeIcons.Solid.Link,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                onClick = {
                    onDismiss()
                    onEnterUrl()
                },
            )
        }
        if (imageState.canRemove && hasImage) {
            val removeLabel = UiText.Localized(UiStrings.AccountEditRemoveImage).resolveText()
            DropdownMenuItem(
                text = {
                    Text(
                        text = removeLabel,
                        color = MaterialTheme.colorScheme.error,
                    )
                },
                leadingIcon = {
                    FAIcon(
                        imageVector = FontAwesomeIcons.Solid.Trash,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.error,
                    )
                },
                onClick = {
                    onDismiss()
                    onRemove()
                },
            )
        }
        if (imageState.change != ProfileImageChange.Unchanged) {
            DropdownMenuItem(
                text = { Text(text = UiText.Localized(UiStrings.AccountEditReset).resolveText()) },
                leadingIcon = {
                    FAIcon(
                        imageVector = FontAwesomeIcons.Solid.RotateLeft,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                onClick = {
                    onDismiss()
                    onReset()
                },
            )
        }
    }
}

@Composable
private fun ImageUrlInputDialog(
    title: String,
    initialUrl: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember(initialUrl) { mutableStateOf(initialUrl) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(text = UiText.Localized(UiStrings.AccountEditEnterImageUrl).resolveText()) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(value) }) {
                Text(text = stringResource(id = android.R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = UiText.Localized(UiStrings.Cancel).resolveText())
            }
        },
    )
}

@Composable
private fun EditableCoreTextField(
    label: String,
    state: EditableTextState,
    singleLine: Boolean,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
) {
    val errorText = state.error?.toDisplayText()
    OutlinedTextField(
        value = state.value,
        onValueChange = onValueChange,
        label = { Text(text = label) },
        placeholder = state.placeholder?.let { { Text(text = it.resolveText()) } },
        enabled = enabled,
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 3,
        maxLines = if (singleLine) 1 else 8,
        isError = errorText != null,
        supportingText = {
            FieldSupportingRow(
                message = errorText,
                currentLength = state.currentLength,
                maxLength = state.maxLength,
            )
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EditableSectionBlock(
    section: EditableSectionState,
    state: AccountEditState,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        section.title?.let { title ->
            Text(
                text = title.resolveText(),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        section.fields.forEach { field ->
            when (field) {
                is EditableFieldState.Text -> {
                    EditableSectionTextField(
                        field = field,
                        enabled = enabled,
                        onValueChange = { state.updateTextField(field.id, it) },
                    )
                }

                is EditableFieldState.Toggle -> {
                    SegmentedListItem(
                        onClick = {
                            if (enabled) {
                                state.updateToggleField(field.id, !field.value)
                            }
                        },
                        enabled = enabled,
                        shapes = ListItemDefaults.single(),
                        content = { Text(text = field.label.resolveText()) },
                        supportingContent = field.description?.let { desc -> { Text(text = desc.resolveText()) } },
                        trailingContent = {
                            Switch(
                                checked = field.value,
                                onCheckedChange = { state.updateToggleField(field.id, it) },
                                enabled = enabled,
                            )
                        },
                    )
                }

                is EditableFieldState.KeyValueList -> {
                    EditableKeyValueListField(
                        field = field,
                        enabled = enabled,
                        onUpdateKey = { rowId, key ->
                            state.updateKeyValueKey(field.id, rowId, key)
                        },
                        onUpdateValue = { rowId, value ->
                            state.updateKeyValueValue(field.id, rowId, value)
                        },
                        onAddItem = { state.addKeyValueItem(field.id) },
                        onRemoveItem = { rowId -> state.removeKeyValueItem(field.id, rowId) },
                    )
                }

                is EditableFieldState.SingleSelect -> {
                    EditableSingleSelectField(
                        field = field,
                        enabled = enabled,
                        onSelect = { selectedId ->
                            state.updateSingleSelectField(field.id, selectedId)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun EditableSectionTextField(
    field: EditableFieldState.Text,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
) {
    val errorText = field.error?.toDisplayText()
    val descriptionText = field.description?.resolveText()
    val keyboardType =
        when (field.inputKind) {
            AccountEditField.Text.InputKind.Plain -> KeyboardType.Text
            AccountEditField.Text.InputKind.Url -> KeyboardType.Uri
            AccountEditField.Text.InputKind.Date -> KeyboardType.Ascii
        }
    OutlinedTextField(
        value = field.value,
        onValueChange = onValueChange,
        label = { Text(text = field.label.resolveText()) },
        placeholder = field.placeholder?.let { { Text(text = it.resolveText()) } },
        enabled = enabled,
        singleLine = field.singleLine,
        minLines = if (field.singleLine) 1 else 2,
        maxLines = if (field.singleLine) 1 else 6,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        isError = errorText != null,
        supportingText = {
            FieldSupportingRow(
                message = errorText ?: descriptionText,
                currentLength = field.currentLength,
                maxLength = field.maxLength,
            )
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun EditableKeyValueListField(
    field: EditableFieldState.KeyValueList,
    enabled: Boolean,
    onUpdateKey: (rowId: Long, key: String) -> Unit,
    onUpdateValue: (rowId: Long, value: String) -> Unit,
    onAddItem: () -> Unit,
    onRemoveItem: (rowId: Long) -> Unit,
) {
    val keyPlaceholder =
        field.keyPlaceholder?.resolveText()
            ?: UiText.Localized(UiStrings.AccountEditFieldKeyPlaceholder).resolveText()
    val valuePlaceholder =
        field.valuePlaceholder?.resolveText()
            ?: UiText.Localized(UiStrings.AccountEditFieldValuePlaceholder).resolveText()
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = field.label.resolveText(),
            style = MaterialTheme.typography.titleSmall,
        )
        field.description?.let { desc ->
            Text(
                text = desc.resolveText(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        field.items.forEach { entry ->
            key(entry.id) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = entry.key,
                        onValueChange = { newKey -> onUpdateKey(entry.id, newKey) },
                        label = { Text(text = keyPlaceholder) },
                        enabled = enabled,
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = entry.value,
                        onValueChange = { newValue -> onUpdateValue(entry.id, newValue) },
                        label = { Text(text = valuePlaceholder) },
                        enabled = enabled,
                        singleLine = true,
                        modifier = Modifier.weight(1.3f),
                    )
                    IconButton(
                        onClick = { onRemoveItem(entry.id) },
                        enabled = enabled,
                    ) {
                        FAIcon(
                            imageVector = FontAwesomeIcons.Solid.Trash,
                            contentDescription = stringResource(id = R.string.delete),
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
        field.error?.let { error ->
            Text(
                text = error.toDisplayText(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (field.items.size < field.maxItems) {
            TextButton(
                onClick = onAddItem,
                enabled = enabled,
            ) {
                FAIcon(
                    imageVector = FontAwesomeIcons.Solid.Plus,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = UiText.Localized(UiStrings.AccountEditAddField).resolveText())
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EditableSingleSelectField(
    field: EditableFieldState.SingleSelect,
    enabled: Boolean,
    onSelect: (String?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val noneLabel = UiText.Localized(UiStrings.AccountEditNone).resolveText()
    val selectedOptionLabel =
        field.selectedId
            ?.let { id -> field.options.firstOrNull { it.id == id }?.label?.resolveText() }
            ?: noneLabel
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SegmentedListItem(
            onClick = {
                if (enabled) {
                    expanded = true
                }
            },
            enabled = enabled,
            shapes = ListItemDefaults.single(),
            content = { Text(text = field.label.resolveText()) },
            supportingContent = field.description?.let { desc -> { Text(text = desc.resolveText()) } },
            trailingContent = {
                Box {
                    TextButton(
                        onClick = { expanded = true },
                        enabled = enabled,
                    ) {
                        Text(text = selectedOptionLabel)
                    }
                    FlareDropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false },
                    ) {
                        if (field.allowNone) {
                            DropdownMenuItem(
                                text = { Text(text = noneLabel) },
                                onClick = {
                                    expanded = false
                                    onSelect(null)
                                },
                            )
                        }
                        field.options.forEach { option ->
                            DropdownMenuItem(
                                text = { Text(text = option.label.resolveText()) },
                                onClick = {
                                    expanded = false
                                    onSelect(option.id)
                                },
                            )
                        }
                    }
                }
            },
        )
        field.error?.let { error ->
            Text(
                text = error.toDisplayText(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AccountSettingEntriesSection(
    entries: List<AccountSettingEntry>,
    onEntryClick: (AccountSettingEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        Text(
            text = UiText.Localized(UiStrings.AccountEditSectionAccountSettings).resolveText(),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        entries.forEachIndexed { index, entry ->
            SegmentedListItem(
                onClick = { onEntryClick(entry) },
                shapes = ListItemDefaults.segmentedShapes2(index, entries.size),
                leadingContent = {
                    FAIcon(
                        imageVector = entry.icon.toImageVector(),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                },
                content = { Text(text = entry.title.resolveText()) },
                supportingContent = entry.subtitle?.let { subtitle -> { Text(text = subtitle.resolveText()) } },
                trailingContent = {
                    FAIcon(
                        imageVector = FontAwesomeIcons.Solid.ChevronRight,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            )
        }
    }
}

@Composable
private fun FieldSupportingRow(
    message: String?,
    currentLength: Int,
    maxLength: Int?,
) {
    if (message == null && maxLength == null) return
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = message.orEmpty(),
            modifier = Modifier.weight(1f),
        )
        if (maxLength != null) {
            Text(text = "$currentLength / $maxLength")
        }
    }
}

@Composable
private fun AccountEditValidationError.toDisplayText(): String =
    when (this) {
        AccountEditValidationError.Required -> UiText.Localized(UiStrings.AccountEditErrorBlank).resolveText()
        is AccountEditValidationError.TooLong ->
            "${UiText.Localized(UiStrings.AccountEditErrorTooLong).resolveText()} ($maxLength)"
        AccountEditValidationError.InvalidUrl -> UiText.Localized(UiStrings.AccountEditErrorInvalidUrl).resolveText()
        AccountEditValidationError.InvalidDate -> UiText.Localized(UiStrings.AccountEditErrorInvalidDate).resolveText()
    }
