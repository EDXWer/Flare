package dev.dimension.flare.ui.presenter.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.dimension.flare.common.FileItem
import dev.dimension.flare.data.datasource.microblog.UnavailableMicroblogDataSource
import dev.dimension.flare.data.datasource.microblog.account.AccountEditField
import dev.dimension.flare.data.datasource.microblog.account.AccountEditFieldValue
import dev.dimension.flare.data.datasource.microblog.account.AccountEditValidation
import dev.dimension.flare.data.datasource.microblog.account.AccountEditValidationError
import dev.dimension.flare.data.datasource.microblog.account.AccountProfileDraft
import dev.dimension.flare.data.datasource.microblog.account.AccountProfileSubmission
import dev.dimension.flare.data.datasource.microblog.account.AccountSettingEntry
import dev.dimension.flare.data.datasource.microblog.account.AccountSettingsAvailability
import dev.dimension.flare.data.datasource.microblog.account.ProfileImageChange
import dev.dimension.flare.data.datasource.microblog.account.ProfileImageSlot
import dev.dimension.flare.data.datasource.microblog.account.ProfileTextSlot
import dev.dimension.flare.data.datasource.microblog.account.TextLengthMode
import dev.dimension.flare.data.datasource.microblog.account.countTextLength
import dev.dimension.flare.data.datasource.microblog.capabilities
import dev.dimension.flare.data.model.ProxyRef
import dev.dimension.flare.data.repository.AccountRepository
import dev.dimension.flare.data.repository.accountProvider
import dev.dimension.flare.data.repository.accountServiceProvider
import dev.dimension.flare.di.koinInject
import dev.dimension.flare.model.AccountType
import dev.dimension.flare.model.MicroBlogKey
import dev.dimension.flare.ui.model.UiAccount
import dev.dimension.flare.ui.model.UiMedia
import dev.dimension.flare.ui.model.UiState
import dev.dimension.flare.ui.model.UiStrings
import dev.dimension.flare.ui.model.UiText
import dev.dimension.flare.ui.model.takeSuccess
import dev.dimension.flare.ui.model.toUiImage
import dev.dimension.flare.ui.presenter.PresenterBase
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

public class AccountEditPresenter(
    private val accountKey: MicroBlogKey,
) : PresenterBase<AccountEditState>() {
    private val accountRepository: AccountRepository by koinInject()

    @Composable
    override fun body(): AccountEditState {
        val accountType = remember(accountKey) { AccountType.Specific(accountKey) }
        val account by accountProvider(accountType = accountType, repository = accountRepository)
        val serviceState = accountServiceProvider(accountType = accountType, repository = accountRepository)
        val currentService = serviceState.takeSuccess()?.takeIf { it !== UnavailableMicroblogDataSource }
        val capability = currentService?.capabilities?.accountSettings
        val (availability, staticSettingEntries) =
            if (capability != null) {
                key(capability) {
                    val initialAvailability =
                        remember {
                            (capability.availability as? StateFlow<AccountSettingsAvailability>)?.value
                                ?: AccountSettingsAvailability()
                        }
                    val currentAvailability =
                        produceState(initialValue = initialAvailability) {
                            capability.availability
                                .catch { emit(AccountSettingsAvailability()) }
                                .distinctUntilChanged()
                                .collect { value = it }
                        }.value
                    val initialEntries =
                        remember {
                            (capability.settingEntries as? StateFlow<ImmutableList<AccountSettingEntry>>)?.value
                                ?: persistentListOf()
                        }
                    val currentEntries =
                        produceState(initialValue = initialEntries) {
                            capability.settingEntries
                                .catch { emit(persistentListOf()) }
                                .distinctUntilChanged()
                                .collect { value = it }
                        }.value
                    currentAvailability to currentEntries
                }
            } else {
                AccountSettingsAvailability() to persistentListOf()
            }
        val profileEditor = capability?.profileEditor
        val scope = rememberCoroutineScope()

        var reloadTrigger by remember(accountKey, capability, profileEditor) { mutableIntStateOf(0) }
        var formSession by remember(accountKey, capability, profileEditor) { mutableStateOf<AccountEditFormSession?>(null) }
        var draftError by remember(accountKey, capability, profileEditor) { mutableStateOf<Throwable?>(null) }
        var isLoadingDraft by remember(accountKey, capability, profileEditor) { mutableStateOf(false) }
        var isSaving by remember(accountKey, capability, profileEditor) { mutableStateOf(false) }
        var saveError by remember(accountKey, capability, profileEditor) { mutableStateOf<UiText?>(null) }
        var saveSucceeded by remember(accountKey, capability, profileEditor) { mutableStateOf(false) }

        LaunchedEffect(accountKey, capability, profileEditor, availability.canEditProfile, reloadTrigger) {
            if (!availability.canEditProfile || profileEditor == null) {
                formSession = null
                draftError = null
                isLoadingDraft = false
                isSaving = false
                saveError = null
                saveSucceeded = false
                return@LaunchedEffect
            }
            formSession = null
            draftError = null
            isLoadingDraft = true
            isSaving = false
            saveError = null
            saveSucceeded = false
            try {
                val draft = profileEditor.loadDraft()
                formSession = AccountEditFormSession(draft)
                isLoadingDraft = false
            } catch (cancelled: CancellationException) {
                isLoadingDraft = false
                throw cancelled
            } catch (error: Throwable) {
                draftError = error
                isLoadingDraft = false
            }
        }

        val currentFormState =
            remember(formSession, accountKey) {
                formSession?.toFormState(accountKey)
            }
        val profileDraftState: UiState<AccountEditFormState>? =
            when {
                !availability.canEditProfile || profileEditor == null -> null
                currentFormState != null -> UiState.Success(currentFormState)
                draftError != null -> UiState.Error(requireNotNull(draftError))
                else -> UiState.Loading()
            }
        val hasUnsavedChanges =
            availability.canEditProfile && formSession?.hasUnsavedChanges == true
        val canSave =
            availability.canEditProfile &&
                currentFormState != null &&
                hasUnsavedChanges &&
                !isSaving &&
                !currentFormState.hasValidationErrors()
        val settingEntries =
            remember(staticSettingEntries, formSession) {
                mergeSettingEntries(
                    staticEntries = staticSettingEntries,
                    dynamicEntries = formSession?.initialDraft?.dynamicSettingEntries ?: persistentListOf(),
                )
            }

        fun updateSession(transform: (AccountEditFormSession) -> AccountEditFormSession) {
            if (isSaving || !availability.canEditProfile) return
            val session = formSession ?: return
            val updated = transform(session)
            if (updated !== session) {
                formSession = updated
                saveSucceeded = false
            }
        }

        return object : AccountEditState {
            override val account: UiState<UiAccount> = account
            override val availability: AccountSettingsAvailability = availability
            override val settingEntries: ImmutableList<AccountSettingEntry> = settingEntries
            override val profileDraftState: UiState<AccountEditFormState>? = profileDraftState
            override val hasUnsavedChanges: Boolean = hasUnsavedChanges
            override val canSave: Boolean = canSave
            override val isSaving: Boolean = isSaving
            override val saveError: UiText? = saveError
            override val saveSucceeded: Boolean = saveSucceeded

            override fun retryLoad() {
                if (isLoadingDraft || isSaving || !availability.canEditProfile || profileEditor == null) return
                reloadTrigger += 1
            }

            override fun updateDisplayName(value: String) {
                updateSession { it.updateDisplayName(value) }
            }

            override fun updateBio(value: String) {
                updateSession { it.updateBio(value) }
            }

            override fun setAvatarFile(file: FileItem) {
                updateSession { it.setAvatarFile(file) }
            }

            override fun setAvatarUrl(url: String) {
                updateSession { it.setAvatarUrl(url) }
            }

            override fun removeAvatar() {
                updateSession { it.removeAvatar() }
            }

            override fun resetAvatar() {
                updateSession { it.resetAvatar() }
            }

            override fun setBannerFile(file: FileItem) {
                updateSession { it.setBannerFile(file) }
            }

            override fun setBannerUrl(url: String) {
                updateSession { it.setBannerUrl(url) }
            }

            override fun removeBanner() {
                updateSession { it.removeBanner() }
            }

            override fun resetBanner() {
                updateSession { it.resetBanner() }
            }

            override fun updateTextField(
                fieldId: String,
                value: String,
            ) {
                updateSession { it.updateTextField(fieldId, value) }
            }

            override fun updateToggleField(
                fieldId: String,
                value: Boolean,
            ) {
                updateSession { it.updateToggleField(fieldId, value) }
            }

            override fun updateKeyValueKey(
                fieldId: String,
                rowId: Long,
                key: String,
            ) {
                updateSession { it.updateKeyValueKey(fieldId, rowId, key) }
            }

            override fun updateKeyValueValue(
                fieldId: String,
                rowId: Long,
                value: String,
            ) {
                updateSession { it.updateKeyValueValue(fieldId, rowId, value) }
            }

            override fun addKeyValueItem(fieldId: String) {
                updateSession { it.addKeyValueItem(fieldId) }
            }

            override fun removeKeyValueItem(
                fieldId: String,
                rowId: Long,
            ) {
                updateSession { it.removeKeyValueItem(fieldId, rowId) }
            }

            override fun updateSingleSelectField(
                fieldId: String,
                selectedId: String?,
            ) {
                updateSession { it.updateSingleSelectField(fieldId, selectedId) }
            }

            override fun clearSaveError() {
                saveError = null
            }

            override fun save() {
                if (isSaving || !availability.canEditProfile) return
                val editor = profileEditor ?: return
                val currentSession = formSession ?: return
                val formState = currentSession.toFormState(accountKey)
                if (!currentSession.hasUnsavedChanges || formState.hasValidationErrors()) return

                val submission = currentSession.toSubmission()
                isSaving = true
                saveError = null
                saveSucceeded = false
                scope.launch {
                    try {
                        editor.saveProfile(currentSession.initialDraft, submission)
                        if (formSession === currentSession) {
                            formSession = currentSession.afterSave(submission)
                            isSaving = false
                            saveError = null
                            saveSucceeded = true
                        }
                    } catch (cancelled: CancellationException) {
                        if (formSession === currentSession) {
                            isSaving = false
                        }
                        throw cancelled
                    } catch (error: Throwable) {
                        if (formSession === currentSession) {
                            isSaving = false
                            saveError = error.toUiErrorText()
                            saveSucceeded = false
                        }
                    }
                }
            }
        }
    }
}

@Immutable
public interface AccountEditState {
    public val account: UiState<UiAccount>
    public val availability: AccountSettingsAvailability
    public val settingEntries: ImmutableList<AccountSettingEntry>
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

    public fun updateTextField(
        fieldId: String,
        value: String,
    )

    public fun updateToggleField(
        fieldId: String,
        value: Boolean,
    )

    public fun updateKeyValueKey(
        fieldId: String,
        rowId: Long,
        key: String,
    )

    public fun updateKeyValueValue(
        fieldId: String,
        rowId: Long,
        value: String,
    )

    public fun addKeyValueItem(fieldId: String)

    public fun removeKeyValueItem(
        fieldId: String,
        rowId: Long,
    )

    public fun updateSingleSelectField(
        fieldId: String,
        selectedId: String?,
    )

    public fun clearSaveError()

    public fun save()
}

@Immutable
public data class AccountEditFormState(
    public val banner: EditableImageState?,
    public val avatar: EditableImageState?,
    public val displayName: EditableTextState?,
    public val bio: EditableTextState?,
    public val sections: ImmutableList<EditableSectionState>,
)

@Immutable
public data class EditableImageState(
    public val currentImage: UiMedia.Image?,
    public val currentUrl: String?,
    public val proxy: ProxyRef,
    public val supportsUpload: Boolean,
    public val supportsUrlInput: Boolean,
    public val canRemove: Boolean,
    public val supportedMimeTypes: ImmutableList<String>?,
    public val maxSizeBytes: Long?,
    public val change: ProfileImageChange,
    public val error: AccountEditValidationError?,
)

@Immutable
public data class EditableKeyValueRow(
    public val id: Long,
    public val key: String,
    public val value: String,
)

@Immutable
public data class EditableTextState(
    public val value: String,
    public val currentLength: Int,
    public val maxLength: Int?,
    public val lengthMode: TextLengthMode,
    public val allowBlank: Boolean,
    public val placeholder: UiText?,
    public val error: AccountEditValidationError?,
)

@Immutable
public data class EditableSectionState(
    public val id: String,
    public val title: UiText?,
    public val fields: ImmutableList<EditableFieldState>,
)

@Immutable
public sealed interface EditableFieldState {
    public val id: String
    public val label: UiText
    public val description: UiText?
    public val error: AccountEditValidationError?

    @Immutable
    public data class Text(
        override val id: String,
        override val label: UiText,
        override val description: UiText?,
        public val value: String,
        public val placeholder: UiText?,
        public val currentLength: Int,
        public val maxLength: Int?,
        public val lengthMode: TextLengthMode,
        public val singleLine: Boolean,
        public val inputKind: AccountEditField.Text.InputKind,
        override val error: AccountEditValidationError?,
    ) : EditableFieldState

    @Immutable
    public data class Toggle(
        override val id: String,
        override val label: UiText,
        override val description: UiText?,
        public val value: Boolean,
        override val error: AccountEditValidationError?,
    ) : EditableFieldState

    @Immutable
    public data class KeyValueList(
        override val id: String,
        override val label: UiText,
        override val description: UiText?,
        public val items: ImmutableList<EditableKeyValueRow>,
        public val maxItems: Int,
        public val maxKeyLength: Int?,
        public val maxValueLength: Int?,
        public val keyPlaceholder: UiText?,
        public val valuePlaceholder: UiText?,
        override val error: AccountEditValidationError?,
    ) : EditableFieldState

    @Immutable
    public data class SingleSelect(
        override val id: String,
        override val label: UiText,
        override val description: UiText?,
        public val selectedId: String?,
        public val options: ImmutableList<AccountEditField.SingleSelect.Option>,
        public val allowNone: Boolean,
        override val error: AccountEditValidationError?,
    ) : EditableFieldState
}

internal data class AccountEditFormSession(
    val initialDraft: AccountProfileDraft,
    val banner: ProfileImageChange = ProfileImageChange.Unchanged,
    val avatar: ProfileImageChange = ProfileImageChange.Unchanged,
    val displayName: String? = initialDraft.displayName?.value,
    val bio: String? = initialDraft.bio?.value,
    val fieldValues: Map<String, AccountEditFieldValue> = initialDraft.initialFieldValues(),
    val keyValueRows: Map<String, List<EditableKeyValueRow>> = initialDraft.initialKeyValueRows(),
    val nextKeyValueRowId: Long = keyValueRows.nextRowId(),
) {
    private val baselineFieldValues: Map<String, AccountEditFieldValue> = initialDraft.initialFieldValues()

    val hasUnsavedChanges: Boolean
        get() =
            banner != ProfileImageChange.Unchanged ||
                avatar != ProfileImageChange.Unchanged ||
                displayName != initialDraft.displayName?.value ||
                bio != initialDraft.bio?.value ||
                fieldValues != baselineFieldValues

    fun updateDisplayName(value: String): AccountEditFormSession =
        if (initialDraft.displayName == null || value == displayName) this else copy(displayName = value)

    fun updateBio(value: String): AccountEditFormSession =
        if (initialDraft.bio == null || value == bio) this else copy(bio = value)

    fun setAvatarFile(file: FileItem): AccountEditFormSession {
        val slot = initialDraft.avatar ?: return this
        if (!slot.supportsUpload) return this
        return copy(avatar = ProfileImageChange.Upload(file))
    }

    fun setAvatarUrl(url: String): AccountEditFormSession {
        val slot = initialDraft.avatar ?: return this
        if (!slot.supportsUrlInput) return this
        val next = ProfileImageChange.SetUrl(url)
        return if (next == avatar) this else copy(avatar = next)
    }

    fun removeAvatar(): AccountEditFormSession {
        val slot = initialDraft.avatar ?: return this
        if (!slot.canRemove || avatar == ProfileImageChange.Remove) return this
        return copy(avatar = ProfileImageChange.Remove)
    }

    fun resetAvatar(): AccountEditFormSession =
        if (initialDraft.avatar == null || avatar == ProfileImageChange.Unchanged) {
            this
        } else {
            copy(avatar = ProfileImageChange.Unchanged)
        }

    fun setBannerFile(file: FileItem): AccountEditFormSession {
        val slot = initialDraft.banner ?: return this
        if (!slot.supportsUpload) return this
        return copy(banner = ProfileImageChange.Upload(file))
    }

    fun setBannerUrl(url: String): AccountEditFormSession {
        val slot = initialDraft.banner ?: return this
        if (!slot.supportsUrlInput) return this
        val next = ProfileImageChange.SetUrl(url)
        return if (next == banner) this else copy(banner = next)
    }

    fun removeBanner(): AccountEditFormSession {
        val slot = initialDraft.banner ?: return this
        if (!slot.canRemove || banner == ProfileImageChange.Remove) return this
        return copy(banner = ProfileImageChange.Remove)
    }

    fun resetBanner(): AccountEditFormSession =
        if (initialDraft.banner == null || banner == ProfileImageChange.Unchanged) {
            this
        } else {
            copy(banner = ProfileImageChange.Unchanged)
        }

    fun updateTextField(
        fieldId: String,
        value: String,
    ): AccountEditFormSession {
        if (findField(fieldId) !is AccountEditField.Text) return this
        val next = AccountEditFieldValue.Text(value)
        if (fieldValues[fieldId] == next) return this
        return copy(fieldValues = fieldValues + (fieldId to next))
    }

    fun updateToggleField(
        fieldId: String,
        value: Boolean,
    ): AccountEditFormSession {
        if (findField(fieldId) !is AccountEditField.Toggle) return this
        val next = AccountEditFieldValue.Toggle(value)
        if (fieldValues[fieldId] == next) return this
        return copy(fieldValues = fieldValues + (fieldId to next))
    }

    fun updateKeyValueKey(
        fieldId: String,
        rowId: Long,
        key: String,
    ): AccountEditFormSession {
        if (findField(fieldId) !is AccountEditField.KeyValueList) return this
        val currentRows = keyValueRows[fieldId] ?: return this
        val index = currentRows.indexOfFirst { it.id == rowId }
        if (index < 0 || currentRows[index].key == key) return this
        val updatedRows = currentRows.toMutableList()
        updatedRows[index] = updatedRows[index].copy(key = key)
        val nextValue = updatedRows.toFieldValue()
        return copy(
            fieldValues = fieldValues + (fieldId to nextValue),
            keyValueRows = keyValueRows + (fieldId to updatedRows),
        )
    }

    fun updateKeyValueValue(
        fieldId: String,
        rowId: Long,
        value: String,
    ): AccountEditFormSession {
        if (findField(fieldId) !is AccountEditField.KeyValueList) return this
        val currentRows = keyValueRows[fieldId] ?: return this
        val index = currentRows.indexOfFirst { it.id == rowId }
        if (index < 0 || currentRows[index].value == value) return this
        val updatedRows = currentRows.toMutableList()
        updatedRows[index] = updatedRows[index].copy(value = value)
        val nextValue = updatedRows.toFieldValue()
        return copy(
            fieldValues = fieldValues + (fieldId to nextValue),
            keyValueRows = keyValueRows + (fieldId to updatedRows),
        )
    }

    fun addKeyValueItem(fieldId: String): AccountEditFormSession {
        val field = findField(fieldId) as? AccountEditField.KeyValueList ?: return this
        val currentRows = keyValueRows[fieldId].orEmpty()
        if (currentRows.size >= field.maxItems) return this
        val rowId = nextKeyValueRowId
        val updatedRows = currentRows + EditableKeyValueRow(id = rowId, key = "", value = "")
        return copy(
            fieldValues = fieldValues + (fieldId to updatedRows.toFieldValue()),
            keyValueRows = keyValueRows + (fieldId to updatedRows),
            nextKeyValueRowId = rowId + 1L,
        )
    }

    fun removeKeyValueItem(
        fieldId: String,
        rowId: Long,
    ): AccountEditFormSession {
        if (findField(fieldId) !is AccountEditField.KeyValueList) return this
        val currentRows = keyValueRows[fieldId] ?: return this
        val updatedRows = currentRows.filterNot { it.id == rowId }
        if (updatedRows.size == currentRows.size) return this
        return copy(
            fieldValues = fieldValues + (fieldId to updatedRows.toFieldValue()),
            keyValueRows = keyValueRows + (fieldId to updatedRows),
        )
    }

    fun updateSingleSelectField(
        fieldId: String,
        selectedId: String?,
    ): AccountEditFormSession {
        val field = findField(fieldId) as? AccountEditField.SingleSelect ?: return this
        if (selectedId != null && field.options.none { it.id == selectedId }) return this
        val next = AccountEditFieldValue.SingleSelect(selectedId)
        if (fieldValues[fieldId] == next) return this
        return copy(fieldValues = fieldValues + (fieldId to next))
    }

    fun toFormState(accountKey: MicroBlogKey): AccountEditFormState =
        AccountEditFormState(
            banner = initialDraft.banner?.toEditableImageState(banner, accountKey),
            avatar = initialDraft.avatar?.toEditableImageState(avatar, accountKey),
            displayName = initialDraft.displayName?.toEditableTextState(displayName),
            bio = initialDraft.bio?.toEditableTextState(bio),
            sections =
                initialDraft.sections
                    .map { section ->
                        EditableSectionState(
                            id = section.id,
                            title = section.title,
                            fields = section.fields.map { it.toEditableFieldState(fieldValues, keyValueRows) }.toImmutableList(),
                        )
                    }.toImmutableList(),
        )

    fun toSubmission(): AccountProfileSubmission =
        AccountProfileSubmission(
            banner = banner.normalizedForSubmission(),
            avatar = avatar.normalizedForSubmission(),
            displayName = initialDraft.displayName?.let { displayName ?: it.value },
            bio = initialDraft.bio?.let { bio ?: it.value },
            fieldValues = fieldValues,
        )

    fun afterSave(submission: AccountProfileSubmission): AccountEditFormSession {
        val updatedSections =
            initialDraft.sections
                .map { section ->
                    section.copy(
                        fields =
                            section.fields
                                .map { field ->
                                    when (field) {
                                        is AccountEditField.Text -> {
                                            val submitted = submission.fieldValues[field.id] as? AccountEditFieldValue.Text
                                            if (submitted != null) field.copy(value = submitted.value) else field
                                        }

                                        is AccountEditField.Toggle -> {
                                            val submitted = submission.fieldValues[field.id] as? AccountEditFieldValue.Toggle
                                            if (submitted != null) field.copy(value = submitted.value) else field
                                        }

                                        is AccountEditField.KeyValueList -> {
                                            val submitted = submission.fieldValues[field.id] as? AccountEditFieldValue.KeyValueList
                                            if (submitted != null) field.copy(items = submitted.items.toImmutableList()) else field
                                        }

                                        is AccountEditField.SingleSelect -> {
                                            val submitted = submission.fieldValues[field.id] as? AccountEditFieldValue.SingleSelect
                                            if (submitted != null) field.copy(selectedId = submitted.selectedId) else field
                                        }
                                    }
                                }.toImmutableList(),
                    )
                }.toImmutableList()
        val updatedDraft =
            initialDraft.copy(
                banner = initialDraft.banner?.afterSave(submission.banner),
                avatar = initialDraft.avatar?.afterSave(submission.avatar),
                displayName = initialDraft.displayName?.let { slot -> slot.copy(value = submission.displayName ?: slot.value) },
                bio = initialDraft.bio?.let { slot -> slot.copy(value = submission.bio ?: slot.value) },
                sections = updatedSections,
            )
        return AccountEditFormSession(
            initialDraft = updatedDraft,
            keyValueRows = keyValueRows,
            nextKeyValueRowId = nextKeyValueRowId,
        )
    }

    private fun findField(fieldId: String): AccountEditField? {
        for (section in initialDraft.sections) {
            for (field in section.fields) {
                if (field.id == fieldId) return field
            }
        }
        return null
    }
}

private fun AccountProfileDraft.initialFieldValues(): Map<String, AccountEditFieldValue> =
    buildMap {
        for (section in sections) {
            for (field in section.fields) {
                put(
                    field.id,
                    when (field) {
                        is AccountEditField.Text -> AccountEditFieldValue.Text(field.value)
                        is AccountEditField.Toggle -> AccountEditFieldValue.Toggle(field.value)
                        is AccountEditField.KeyValueList -> AccountEditFieldValue.KeyValueList(field.items.toList())
                        is AccountEditField.SingleSelect -> AccountEditFieldValue.SingleSelect(field.selectedId)
                    },
                )
            }
        }
    }

private fun AccountProfileDraft.initialKeyValueRows(): Map<String, List<EditableKeyValueRow>> {
    var nextId = 1L
    return buildMap {
        for (section in sections) {
            for (field in section.fields) {
                if (field is AccountEditField.KeyValueList) {
                    put(
                        field.id,
                        field.items.map { entry ->
                            EditableKeyValueRow(
                                id = nextId++,
                                key = entry.key,
                                value = entry.value,
                            )
                        },
                    )
                }
            }
        }
    }
}

private fun Map<String, List<EditableKeyValueRow>>.nextRowId(): Long =
    (values.asSequence().flatten().maxOfOrNull { it.id } ?: 0L) + 1L

private fun List<EditableKeyValueRow>.toFieldValue(): AccountEditFieldValue.KeyValueList =
    AccountEditFieldValue.KeyValueList(
        map { AccountEditField.KeyValueList.Entry(key = it.key, value = it.value) },
    )

private fun ProfileImageSlot.toEditableImageState(
    change: ProfileImageChange,
    accountKey: MicroBlogKey,
): EditableImageState =
    EditableImageState(
        currentImage = currentImage,
        currentUrl = currentUrl,
        proxy = currentImage?.proxy ?: ProxyRef.forAccount(accountKey),
        supportsUpload = supportsUpload,
        supportsUrlInput = supportsUrlInput,
        canRemove = canRemove,
        supportedMimeTypes = supportedMimeTypes?.toImmutableList(),
        maxSizeBytes = maxSizeBytes,
        change = change,
        error = validateImageChange(change, requireHttpsUrl = requireHttpsUrl),
    )

private fun ProfileTextSlot.toEditableTextState(currentValue: String?): EditableTextState {
    val resolvedValue = currentValue ?: value
    return EditableTextState(
        value = resolvedValue,
        currentLength = resolvedValue.countTextLength(lengthMode),
        maxLength = maxLength,
        lengthMode = lengthMode,
        allowBlank = allowBlank,
        placeholder = placeholder,
        error = AccountEditValidation.validateTextSlot(this, resolvedValue),
    )
}

private fun AccountEditField.toEditableFieldState(
    fieldValues: Map<String, AccountEditFieldValue>,
    keyValueRows: Map<String, List<EditableKeyValueRow>>,
): EditableFieldState =
    when (this) {
        is AccountEditField.Text -> {
            val fieldValue = (fieldValues[id] as? AccountEditFieldValue.Text) ?: AccountEditFieldValue.Text(value)
            EditableFieldState.Text(
                id = id,
                label = label,
                description = description,
                value = fieldValue.value,
                placeholder = placeholder,
                currentLength = fieldValue.value.countTextLength(lengthMode),
                maxLength = maxLength,
                lengthMode = lengthMode,
                singleLine = singleLine,
                inputKind = inputKind,
                error = AccountEditValidation.validateField(this, fieldValue),
            )
        }

        is AccountEditField.Toggle -> {
            val fieldValue = (fieldValues[id] as? AccountEditFieldValue.Toggle) ?: AccountEditFieldValue.Toggle(value)
            EditableFieldState.Toggle(
                id = id,
                label = label,
                description = description,
                value = fieldValue.value,
                error = AccountEditValidation.validateField(this, fieldValue),
            )
        }

        is AccountEditField.KeyValueList -> {
            val fieldValue =
                (fieldValues[id] as? AccountEditFieldValue.KeyValueList) ?: AccountEditFieldValue.KeyValueList(items)
            val rows =
                keyValueRows[id]
                    ?: fieldValue.items.mapIndexed { index, entry ->
                        EditableKeyValueRow(id = -(index + 1L), key = entry.key, value = entry.value)
                    }
            EditableFieldState.KeyValueList(
                id = id,
                label = label,
                description = description,
                items = rows.toImmutableList(),
                maxItems = maxItems,
                maxKeyLength = maxKeyLength,
                maxValueLength = maxValueLength,
                keyPlaceholder = keyPlaceholder,
                valuePlaceholder = valuePlaceholder,
                error = AccountEditValidation.validateField(this, fieldValue),
            )
        }

        is AccountEditField.SingleSelect -> {
            val fieldValue =
                (fieldValues[id] as? AccountEditFieldValue.SingleSelect) ?: AccountEditFieldValue.SingleSelect(selectedId)
            EditableFieldState.SingleSelect(
                id = id,
                label = label,
                description = description,
                selectedId = fieldValue.selectedId,
                options = options,
                allowNone = allowNone,
                error = AccountEditValidation.validateField(this, fieldValue),
            )
        }
    }

private fun validateImageChange(
    change: ProfileImageChange,
    requireHttpsUrl: Boolean,
): AccountEditValidationError? =
    when (change) {
        is ProfileImageChange.SetUrl ->
            if (!AccountEditValidation.validateImageUrl(change.url, requireHttps = requireHttpsUrl)) {
                AccountEditValidationError.InvalidUrl
            } else {
                null
            }

        ProfileImageChange.Unchanged,
        is ProfileImageChange.Upload,
        ProfileImageChange.Remove,
        -> null
    }

private fun ProfileImageChange.normalizedForSubmission(): ProfileImageChange =
    when (this) {
        is ProfileImageChange.SetUrl -> ProfileImageChange.SetUrl(url.trim())
        ProfileImageChange.Unchanged,
        is ProfileImageChange.Upload,
        ProfileImageChange.Remove,
        -> this
    }

private fun ProfileImageSlot.afterSave(change: ProfileImageChange): ProfileImageSlot =
    when (change) {
        ProfileImageChange.Unchanged,
        is ProfileImageChange.Upload,
        -> this

        is ProfileImageChange.SetUrl ->
            copy(
                currentImage = currentImage?.let { change.url.toUiImage(proxy = it.proxy) },
                currentUrl = change.url,
            )
        ProfileImageChange.Remove -> copy(currentImage = null, currentUrl = null)
    }

private fun AccountEditFormState.hasValidationErrors(): Boolean =
    banner?.error != null ||
        avatar?.error != null ||
        displayName?.error != null ||
        bio?.error != null ||
        sections.any { section -> section.fields.any { it.error != null } }

private fun mergeSettingEntries(
    staticEntries: ImmutableList<AccountSettingEntry>,
    dynamicEntries: ImmutableList<AccountSettingEntry>,
): ImmutableList<AccountSettingEntry> {
    if (dynamicEntries.isEmpty()) return staticEntries
    val seen = HashSet<String>(staticEntries.size + dynamicEntries.size)
    val merged = ArrayList<AccountSettingEntry>(staticEntries.size + dynamicEntries.size)
    for (entry in staticEntries) {
        if (seen.add(entry.id)) {
            merged.add(entry)
        }
    }
    for (entry in dynamicEntries) {
        if (seen.add(entry.id)) {
            merged.add(entry)
        }
    }
    return merged.toImmutableList()
}

private fun Throwable.toUiErrorText(): UiText =
    message?.takeIf { it.isNotBlank() }?.let(UiText::Raw)
        ?: UiText.Localized(UiStrings.AccountEditSaveFailed)
