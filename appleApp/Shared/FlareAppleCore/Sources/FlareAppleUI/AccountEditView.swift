import FlareAppleCore
import Foundation
import ImageIO
@preconcurrency import KotlinSharedUI
import SwiftUI
import SwiftUIBackports
import UniformTypeIdentifiers

#if os(iOS)
import PhotosUI
import UIKit
#elseif os(macOS)
import AppKit
#endif

public struct AccountEditView: View {
    @State private var presenter: KotlinPresenter<AccountEditState>
    private let onOpenSettingDestination: (AccountSettingDestination) -> Void
    private let onDismiss: () -> Void

    public init(
        accountKey: MicroBlogKey,
        onOpenSettingDestination: @escaping (AccountSettingDestination) -> Void,
        onDismiss: @escaping () -> Void
    ) {
        self.onOpenSettingDestination = onOpenSettingDestination
        self.onDismiss = onDismiss
        _presenter = .init(
            wrappedValue: .init(
                presenter: AccountEditPresenter(accountKey: accountKey)
            )
        )
    }

    public var body: some View {
        AccountEditContentView(
            state: presenter.state,
            onOpenSettingDestination: onOpenSettingDestination,
            onDismiss: onDismiss
        )
    }
}

nonisolated struct AccountEditPresentation {
    let title: UiStrings
    let showsSaveButton: Bool
    let isSaveEnabled: Bool
    let shouldConfirmDiscard: Bool
    let displayedSettingEntries: [AccountSettingEntry]

    init(state: AccountEditState) {
        title = state.availability.canEditProfile ? .accountEditTitle : .accountSettingsTitle
        showsSaveButton = state.availability.canEditProfile
        isSaveEnabled = state.availability.canEditProfile && state.canSave && !state.isSaving
        shouldConfirmDiscard = state.hasUnsavedChanges && !state.saveSucceeded
        displayedSettingEntries = state.settingEntries.filter { entry in
            #if os(macOS)
            if case .navigation(let navigation) = onEnum(of: entry),
               case .nostrRelays = onEnum(of: navigation.destination) {
                return false
            }
            #endif
            return true
        }
    }
}

struct AccountEditContentView: View {
    let state: AccountEditState
    let onOpenSettingDestination: (AccountSettingDestination) -> Void
    let onDismiss: () -> Void

    @State private var showDiscardAlert = false
    @State private var activeUrlTarget: AccountEditImageTarget?
    @State private var urlDraft = ""
    @State private var bannerLocalFile: ComposeMediaFile?
    @State private var avatarLocalFile: ComposeMediaFile?
    @State private var imageImportError: String?
    @State private var bannerImportTask: Task<Void, Never>?
    @State private var avatarImportTask: Task<Void, Never>?
    @State private var bannerImportGeneration: UInt64 = 0
    @State private var avatarImportGeneration: UInt64 = 0

    #if os(iOS)
    @State private var activePhotoPickerTarget: AccountEditImageTarget?
    @State private var pendingPhotoPickerTarget: AccountEditImageTarget?
    @State private var pickedPhotoItem: PhotosPickerItem?
    #elseif os(macOS)
    @State private var activeFileImporterTarget: AccountEditImageTarget?
    @State private var pendingFileImporterTarget: AccountEditImageTarget?
    #endif

    private var presentation: AccountEditPresentation {
        AccountEditPresentation(state: state)
    }

    private var shouldConfirmDiscard: Bool {
        presentation.shouldConfirmDiscard
    }

    private var displayedSettingEntries: [AccountSettingEntry] {
        presentation.displayedSettingEntries
    }

    @ViewBuilder
    var formContent: some View {
        AccountEditFormContentView(
            state: state,
            bannerLocalFile: bannerLocalFile,
            avatarLocalFile: avatarLocalFile,
            imageImportError: imageImportError,
            displayedSettingEntries: displayedSettingEntries,
            onClearImageImportError: { imageImportError = nil },
            onChooseImage: presentImagePicker(for:),
            onEnterUrl: { target, currentUrl in
                urlDraft = currentUrl ?? ""
                activeUrlTarget = target
            },
            onRemoveImage: { target in
                cancelImageImport(for: target)
                switch target {
                case .banner:
                    bannerLocalFile = nil
                    state.removeBanner()
                case .avatar:
                    avatarLocalFile = nil
                    state.removeAvatar()
                }
            },
            onResetImage: { target in
                cancelImageImport(for: target)
                switch target {
                case .banner:
                    bannerLocalFile = nil
                    state.resetBanner()
                case .avatar:
                    avatarLocalFile = nil
                    state.resetAvatar()
                }
            },
            onOpenSettingDestination: onOpenSettingDestination
        )
    }

    var body: some View {
        Form {
            formContent
        }
        #if os(macOS)
        .formStyle(.grouped)
        #endif
        .navigationTitle(presentation.title.text)
        #if os(iOS)
        .navigationBarTitleDisplayMode(state.availability.canEditProfile ? .inline : .large)
        .navigationBarBackButtonHidden(shouldConfirmDiscard)
        #endif
        .interactiveDismissDisabled(shouldConfirmDiscard)
        .toolbar {
            #if os(iOS)
            if shouldConfirmDiscard {
                ToolbarItem(placement: .topBarLeading) {
                    Button {
                        requestDismiss()
                    } label: {
                        Image(systemName: "chevron.backward")
                    }
                    .accessibilityLabel(Text(UiStrings.cancel.text))
                }
            }
            #elseif os(macOS)
            ToolbarItem(placement: .cancellationAction) {
                Button(UiStrings.cancel.text) {
                    requestDismiss()
                }
                .keyboardShortcut(.cancelAction)
            }
            #endif

            if presentation.showsSaveButton {
                ToolbarItem(placement: .confirmationAction) {
                    if state.isSaving {
                        ProgressView()
                            .controlSize(.small)
                    } else {
                        #if os(iOS)
                        Button(UiStrings.accountEditSave.text) {
                            state.save()
                        }
                        .buttonStyle(.borderedProminent)
                        .fontWeight(.semibold)
                        .disabled(!presentation.isSaveEnabled)
                        .accessibilityIdentifier("account_edit_save_button")
                        #else
                        Button(UiStrings.accountEditSave.text) {
                            state.save()
                        }
                        .buttonStyle(.borderedProminent)
                        .disabled(!presentation.isSaveEnabled)
                        .accessibilityIdentifier("account_edit_save_button")
                        #endif
                    }
                }
            }
        }
        .onChange(of: state.saveSucceeded) { _, succeeded in
            if succeeded {
                onDismiss()
            }
        }
        .alert(
            UiStrings.accountEditDiscardTitle.text,
            isPresented: $showDiscardAlert
        ) {
            Button(UiStrings.cancel.text, role: .cancel) {}
            Button(UiStrings.accountEditDiscardConfirm.text, role: .destructive) {
                onDismiss()
            }
        } message: {
            Text(UiStrings.accountEditDiscardMessage.text)
        }
        .alert(
            UiStrings.accountEditEnterImageUrl.text,
            isPresented: Binding(
                get: { activeUrlTarget != nil },
                set: { isPresented in
                    if !isPresented {
                        activeUrlTarget = nil
                    }
                }
            )
        ) {
            TextField(text: $urlDraft) {
                Text(verbatim: "https://")
            }
            #if os(iOS)
            .keyboardType(.URL)
            .textInputAutocapitalization(.never)
            .autocorrectionDisabled()
            #endif
            Button(UiStrings.cancel.text, role: .cancel) {
                activeUrlTarget = nil
            }
            Button(FlareAppleUILocalization.string("Ok", fallback: "OK")) {
                let target = activeUrlTarget
                let trimmed = urlDraft.trimmingCharacters(in: .whitespacesAndNewlines)
                activeUrlTarget = nil
                guard let target else { return }
                cancelImageImport(for: target)
                switch target {
                case .banner:
                    bannerLocalFile = nil
                    state.setBannerUrl(url: trimmed)
                case .avatar:
                    avatarLocalFile = nil
                    state.setAvatarUrl(url: trimmed)
                }
            }
        }
        #if os(iOS)
        .photosPicker(
            isPresented: Binding(
                get: { activePhotoPickerTarget != nil },
                set: { isPresented in
                    if !isPresented {
                        activePhotoPickerTarget = nil
                    }
                }
            ),
            selection: $pickedPhotoItem,
            matching: .images
        )
        .onChange(of: pickedPhotoItem) { _, newItem in
            guard let newItem else { return }
            let target = pendingPhotoPickerTarget ?? activePhotoPickerTarget
            pendingPhotoPickerTarget = nil
            pickedPhotoItem = nil
            guard let target else { return }
            startPhotoImport(newItem, for: target)
        }
        #elseif os(macOS)
        .fileImporter(
            isPresented: Binding(
                get: { activeFileImporterTarget != nil },
                set: { isPresented in
                    if !isPresented {
                        activeFileImporterTarget = nil
                    }
                }
            ),
            allowedContentTypes: [.image],
            allowsMultipleSelection: false
        ) { result in
            let target = pendingFileImporterTarget ?? activeFileImporterTarget
            pendingFileImporterTarget = nil
            activeFileImporterTarget = nil
            guard let target else { return }
            switch result {
            case .success(let urls):
                guard let url = urls.first else { return }
                startFileImport(from: url, for: target)
            case .failure(let error):
                imageImportError = error.localizedDescription
            }
        }
        #endif
        .onDisappear {
            cancelImageImport(for: .banner)
            cancelImageImport(for: .avatar)
        }
    }

    private func cancelImageImport(for target: AccountEditImageTarget) {
        switch target {
        case .banner:
            bannerImportGeneration &+= 1
            bannerImportTask?.cancel()
            bannerImportTask = nil
        case .avatar:
            avatarImportGeneration &+= 1
            avatarImportTask?.cancel()
            avatarImportTask = nil
        }
    }

    private func currentImportGeneration(for target: AccountEditImageTarget) -> UInt64 {
        switch target {
        case .banner: bannerImportGeneration
        case .avatar: avatarImportGeneration
        }
    }

    private func setImportTask(_ task: Task<Void, Never>?, for target: AccountEditImageTarget) {
        switch target {
        case .banner: bannerImportTask = task
        case .avatar: avatarImportTask = task
        }
    }

    private func finishImportTask(for target: AccountEditImageTarget, generation: UInt64) {
        guard currentImportGeneration(for: target) == generation else { return }
        setImportTask(nil, for: target)
    }

    private func requestDismiss() {
        if shouldConfirmDiscard {
            showDiscardAlert = true
        } else {
            onDismiss()
        }
    }

    private func presentImagePicker(for target: AccountEditImageTarget) {
        imageImportError = nil
        #if os(iOS)
        pendingPhotoPickerTarget = target
        activePhotoPickerTarget = target
        #elseif os(macOS)
        pendingFileImporterTarget = target
        activeFileImporterTarget = target
        #endif
    }

    #if os(iOS)
    private func startPhotoImport(_ item: PhotosPickerItem, for target: AccountEditImageTarget) {
        cancelImageImport(for: target)
        let generation = currentImportGeneration(for: target)
        let task = Task { @MainActor in
            await importPickedPhoto(item, for: target, generation: generation)
        }
        setImportTask(task, for: target)
    }

    private func importPickedPhoto(
        _ item: PhotosPickerItem,
        for target: AccountEditImageTarget,
        generation: UInt64
    ) async {
        defer { finishImportTask(for: target, generation: generation) }
        do {
            let picked = try await item.loadTransferable(type: PickedAccountImage.self)
            guard !Task.isCancelled, currentImportGeneration(for: target) == generation else { return }
            guard let picked else {
                imageImportError = FlareAppleUILocalization.string("import_error", fallback: "Failed to import image")
                return
            }
            applyImportedImage(file: picked.file, mimeType: picked.mimeType, for: target)
        } catch is CancellationError {
            return
        } catch {
            guard !Task.isCancelled, currentImportGeneration(for: target) == generation else { return }
            imageImportError = error.localizedDescription
        }
    }
    #elseif os(macOS)
    private func startFileImport(from url: URL, for target: AccountEditImageTarget) {
        cancelImageImport(for: target)
        let generation = currentImportGeneration(for: target)
        let task = Task { @MainActor in
            await importFile(from: url, for: target, generation: generation)
        }
        setImportTask(task, for: target)
    }

    private func importFile(
        from url: URL,
        for target: AccountEditImageTarget,
        generation: UInt64
    ) async {
        defer { finishImportTask(for: target, generation: generation) }
        do {
            let copied = try await Self.copyImage(from: url)
            guard !Task.isCancelled, currentImportGeneration(for: target) == generation else { return }
            applyImportedImage(file: copied.file, mimeType: copied.mimeType, for: target)
        } catch is CancellationError {
            return
        } catch {
            guard !Task.isCancelled, currentImportGeneration(for: target) == generation else { return }
            imageImportError = error.localizedDescription
        }
    }

    @concurrent
    private static func copyImage(from url: URL) async throws -> (file: ComposeMediaFile, mimeType: String?) {
        let file = try ComposeMediaFile(copying: url)
        guard let source = CGImageSourceCreateWithURL(file.url as CFURL, nil),
              let identifier = CGImageSourceGetType(source) else {
            throw CocoaError(.fileReadCorruptFile)
        }
        return (file, UTType(identifier as String)?.preferredMIMEType)
    }
    #endif

    private func applyImportedImage(file: ComposeMediaFile, mimeType: String?, for target: AccountEditImageTarget) {
        let fileItem = FileItem(
            name: file.url.lastPathComponent,
            pathProvider: { @Sendable [file] in file.url.path },
            type: .image,
            mimeType: mimeType
        )
        switch target {
        case .banner:
            bannerLocalFile = file
            state.setBannerFile(file: fileItem)
        case .avatar:
            avatarLocalFile = file
            state.setAvatarFile(file: fileItem)
        }
    }
}

struct AccountEditFormContentView: View {
    let state: AccountEditState
    let bannerLocalFile: ComposeMediaFile?
    let avatarLocalFile: ComposeMediaFile?
    let imageImportError: String?
    let displayedSettingEntries: [AccountSettingEntry]
    let onClearImageImportError: () -> Void
    let onChooseImage: (AccountEditImageTarget) -> Void
    let onEnterUrl: (AccountEditImageTarget, String?) -> Void
    let onRemoveImage: (AccountEditImageTarget) -> Void
    let onResetImage: (AccountEditImageTarget) -> Void
    let onOpenSettingDestination: (AccountSettingDestination) -> Void

    private static let singleSelectNoneTag = "__flare_account_edit_none__"

    var body: some View {
        if let saveError = state.saveError {
            Section {
                errorBanner(message: saveError.text) {
                    state.clearSaveError()
                }
            }
        }

        if let imageImportError {
            Section {
                errorBanner(message: imageImportError, onDismiss: onClearImageImportError)
            }
        }

        if state.availability.canEditProfile, let draftState = state.profileDraftState {
            profileEditorSections(draftState: draftState)
        }

        if !displayedSettingEntries.isEmpty {
            accountSettingsSection(showHeader: state.availability.canEditProfile)
        }
    }

    @ViewBuilder
    private func profileEditorSections(draftState: UiState<AccountEditFormState>) -> some View {
        switch onEnum(of: draftState) {
        case .loading:
            Section {
                ProgressView()
                    .frame(maxWidth: .infinity, alignment: .center)
                    .padding(.vertical, 24)
            }
        case .error(let error):
            Section {
                VStack(alignment: .leading, spacing: 12) {
                    Text(verbatim: error.throwable.message ?? FlareAppleUILocalization.string("error", fallback: "Error"))
                        .foregroundStyle(.red)
                    Button(UiStrings.accountEditRetry.text) {
                        state.retryLoad()
                    }
                    .buttonStyle(.bordered)
                    .accessibilityIdentifier("account_edit_retry_button")
                }
                .padding(.vertical, 4)
            }
        case .success(let success):
            let form = success.data
            if form.banner != nil || form.avatar != nil {
                Section {
                    AccountEditHeaderPreview(
                        banner: form.banner,
                        avatar: form.avatar,
                        bannerLocalFile: bannerLocalFile,
                        avatarLocalFile: avatarLocalFile,
                        onChooseImage: onChooseImage,
                        onEnterUrl: onEnterUrl,
                        onRemove: onRemoveImage,
                        onReset: onResetImage
                    )
                    .listRowInsets(EdgeInsets())
                    #if os(iOS)
                    .listRowBackground(Color.clear)
                    #endif
                } footer: {
                    if form.banner?.error != nil || form.avatar?.error != nil {
                        VStack(alignment: .leading, spacing: 4) {
                            if let bannerError = form.banner?.error {
                                Text("\(UiStrings.accountEditBanner.text): \(validationErrorMessage(bannerError))")
                                    .font(.caption)
                                    .foregroundStyle(.red)
                            }
                            if let avatarError = form.avatar?.error {
                                Text("\(UiStrings.accountEditAvatar.text): \(validationErrorMessage(avatarError))")
                                    .font(.caption)
                                    .foregroundStyle(.red)
                            }
                        }
                    }
                }
            }

            #if os(iOS)
            if let displayName = form.displayName {
                Section {
                    LabeledContent(UiStrings.accountEditDisplayName.text) {
                        AccountEditControlledTextField(
                            value: displayName.value,
                            placeholder: displayName.placeholder?.text ?? UiStrings.accountEditDisplayName.text,
                            singleLine: true,
                            inputKind: .plain,
                            trailingAligned: true,
                            onValueChange: { state.updateDisplayName(value: $0) }
                        )
                    }
                } footer: {
                    coreSlotFooter(slot: displayName)
                }
            }

            if let bio = form.bio {
                Section {
                    AccountEditControlledTextField(
                        value: bio.value,
                        placeholder: bio.placeholder?.text ?? UiStrings.accountEditBio.text,
                        singleLine: false,
                        inputKind: .plain,
                        onValueChange: { state.updateBio(value: $0) }
                    )
                    .padding(.vertical, 2)
                } header: {
                    Text(UiStrings.accountEditBio.text)
                } footer: {
                    coreSlotFooter(slot: bio)
                }
            }

            ForEach(form.sections, id: \.id) { section in
                let chunks = partitionAppleSectionFields(section.fields)
                ForEach(Array(chunks.enumerated()), id: \.element.id) { chunkIndex, chunk in
                    switch chunk {
                    case .standardRun(_, let fields):
                        Section {
                            ForEach(fields, id: \.id) { field in
                                declarativeFieldRow(field)
                            }
                        } header: {
                            if chunkIndex == 0, let title = section.title {
                                Text(title.text)
                            }
                        }
                    case .keyValueGroup(let kvField):
                        iosKeyValueListSection(kvField)
                    }
                }
            }
            #else
            if form.displayName != nil || form.bio != nil {
                Section {
                    if let displayName = form.displayName {
                        editableTextSlotRow(
                            label: UiStrings.accountEditDisplayName.text,
                            slot: displayName,
                            singleLine: true,
                            onValueChange: { state.updateDisplayName(value: $0) }
                        )
                    }
                    if let bio = form.bio {
                        editableTextSlotRow(
                            label: UiStrings.accountEditBio.text,
                            slot: bio,
                            singleLine: false,
                            onValueChange: { state.updateBio(value: $0) }
                        )
                    }
                }
            }

            ForEach(form.sections, id: \.id) { section in
                Section {
                    ForEach(section.fields, id: \.id) { field in
                        declarativeFieldRow(field)
                    }
                } header: {
                    if let title = section.title {
                        Text(title.text)
                    }
                }
            }
            #endif
        }
    }

    #if os(iOS)
    @ViewBuilder
    private func coreSlotFooter(slot: EditableTextState) -> some View {
        let isOverLimit = slot.maxLength.map { slot.currentLength > $0.int32Value } ?? false
        if slot.error != nil || slot.maxLength != nil {
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                if let error = slot.error {
                    Text(validationErrorMessage(error))
                        .foregroundStyle(.red)
                }
                Spacer(minLength: 0)
                if let maxLength = slot.maxLength {
                    Text("\(slot.currentLength) / \(maxLength.int32Value)")
                        .monospacedDigit()
                        .foregroundStyle(isOverLimit ? Color.red : Color.secondary)
                }
            }
        }
    }

    private func iosKeyValueListSection(_ kvField: EditableFieldStateKeyValueList) -> some View {
        Section {
            ForEach(kvField.items, id: \.id) { entry in
                HStack(alignment: .center, spacing: 12) {
                    Button(role: .destructive) {
                        state.removeKeyValueItem(fieldId: kvField.id, rowId: entry.id)
                    } label: {
                        Image(systemName: "minus.circle.fill")
                            .font(.title3)
                            .foregroundStyle(.red)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(Text(FlareAppleUILocalization.string("delete", fallback: "Delete")))

                    VStack(alignment: .leading, spacing: 4) {
                        AccountEditControlledTextField(
                            value: entry.key,
                            placeholder: kvField.keyPlaceholder?.text ?? UiStrings.accountEditFieldKeyPlaceholder.text,
                            singleLine: true,
                            inputKind: .plain,
                            onValueChange: { newKey in
                                state.updateKeyValueKey(
                                    fieldId: kvField.id,
                                    rowId: entry.id,
                                    key: newKey
                                )
                            }
                        )
                        .font(.subheadline.weight(.semibold))

                        AccountEditControlledTextField(
                            value: entry.value,
                            placeholder: kvField.valuePlaceholder?.text ?? UiStrings.accountEditFieldValuePlaceholder.text,
                            singleLine: true,
                            inputKind: .plain,
                            onValueChange: { newValue in
                                state.updateKeyValueValue(
                                    fieldId: kvField.id,
                                    rowId: entry.id,
                                    value: newValue
                                )
                            }
                        )
                        .font(.body)
                    }
                }
                .padding(.vertical, 2)
                .swipeActions(edge: .trailing, allowsFullSwipe: true) {
                    Button(role: .destructive) {
                        state.removeKeyValueItem(fieldId: kvField.id, rowId: entry.id)
                    } label: {
                        Label(
                            FlareAppleUILocalization.string("delete", fallback: "Delete"),
                            systemImage: "trash"
                        )
                    }
                }
            }

            if kvField.items.count < Int(kvField.maxItems) {
                Button {
                    state.addKeyValueItem(fieldId: kvField.id)
                } label: {
                    HStack(spacing: 12) {
                        Image(systemName: "plus.circle.fill")
                            .font(.title3)
                            .foregroundStyle(.green)
                        Text(UiStrings.accountEditAddField.text)
                            .foregroundStyle(.primary)
                    }
                }
            }
        } header: {
            Text(kvField.label.text)
        } footer: {
            if kvField.description_ != nil || kvField.error != nil {
                VStack(alignment: .leading, spacing: 4) {
                    if let description = kvField.description_ {
                        Text(description.text)
                    }
                    if let error = kvField.error {
                        Text(validationErrorMessage(error))
                            .foregroundStyle(.red)
                    }
                }
            }
        }
    }
    #endif

    private func editableTextSlotRow(
        label: String,
        slot: EditableTextState,
        singleLine: Bool,
        onValueChange: @escaping (String) -> Void
    ) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text(label)
                    .font(.subheadline.weight(.medium))
                Spacer()
                if let maxLength = slot.maxLength {
                    Text("\(slot.currentLength) / \(maxLength.int32Value)")
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(slot.currentLength > maxLength.int32Value ? Color.red : Color.secondary)
                }
            }
            AccountEditControlledTextField(
                value: slot.value,
                placeholder: slot.placeholder?.text ?? "",
                singleLine: singleLine,
                inputKind: .plain,
                onValueChange: onValueChange
            )
            if let error = slot.error {
                Text(validationErrorMessage(error))
                    .font(.caption)
                    .foregroundStyle(.red)
            }
        }
        .padding(.vertical, 2)
    }

    @ViewBuilder
    private func declarativeFieldRow(_ field: any EditableFieldState) -> some View {
        switch onEnum(of: field) {
        case .text(let textField):
            #if os(iOS)
            if textField.singleLine {
                VStack(alignment: .leading, spacing: 6) {
                    LabeledContent(textField.label.text) {
                        AccountEditControlledTextField(
                            value: textField.value,
                            placeholder: textField.placeholder?.text ?? (textField.inputKind == .date ? "YYYY-MM-DD" : textField.label.text),
                            singleLine: true,
                            inputKind: textField.inputKind,
                            trailingAligned: true,
                            onValueChange: { state.updateTextField(fieldId: textField.id, value: $0) }
                        )
                    }
                    if textField.description_ != nil || textField.maxLength != nil || textField.error != nil {
                        HStack(alignment: .firstTextBaseline, spacing: 8) {
                            if let error = textField.error {
                                Text(validationErrorMessage(error))
                                    .font(.caption)
                                    .foregroundStyle(.red)
                            } else if let description = textField.description_ {
                                Text(description.text)
                                    .font(.caption)
                                    .flareSecondaryText()
                            }
                            Spacer(minLength: 0)
                            if let maxLength = textField.maxLength {
                                Text("\(textField.currentLength) / \(maxLength.int32Value)")
                                    .font(.caption.monospacedDigit())
                                    .foregroundStyle(textField.currentLength > maxLength.int32Value ? Color.red : Color.secondary)
                            }
                        }
                    }
                }
                .padding(.vertical, 2)
            } else {
                VStack(alignment: .leading, spacing: 6) {
                    HStack {
                        Text(textField.label.text)
                            .font(.subheadline.weight(.medium))
                        Spacer()
                        if let maxLength = textField.maxLength {
                            Text("\(textField.currentLength) / \(maxLength.int32Value)")
                                .font(.caption.monospacedDigit())
                                .foregroundStyle(textField.currentLength > maxLength.int32Value ? Color.red : Color.secondary)
                        }
                    }
                    AccountEditControlledTextField(
                        value: textField.value,
                        placeholder: textField.placeholder?.text ?? "",
                        singleLine: false,
                        inputKind: textField.inputKind,
                        onValueChange: { state.updateTextField(fieldId: textField.id, value: $0) }
                    )
                    if let error = textField.error {
                        Text(validationErrorMessage(error))
                            .font(.caption)
                            .foregroundStyle(.red)
                    } else if let description = textField.description_ {
                        Text(description.text)
                            .font(.caption)
                            .flareSecondaryText()
                    }
                }
                .padding(.vertical, 2)
            }
            #else
            VStack(alignment: .leading, spacing: 6) {
                HStack {
                    Text(textField.label.text)
                        .font(.subheadline.weight(.medium))
                    Spacer()
                    if let maxLength = textField.maxLength {
                        Text("\(textField.currentLength) / \(maxLength.int32Value)")
                            .font(.caption.monospacedDigit())
                            .foregroundStyle(textField.currentLength > maxLength.int32Value ? Color.red : Color.secondary)
                    }
                }
                if let description = textField.description_ {
                    Text(description.text)
                        .font(.caption)
                        .flareSecondaryText()
                }
                AccountEditControlledTextField(
                    value: textField.value,
                    placeholder: textField.placeholder?.text ?? (textField.inputKind == .date ? "YYYY-MM-DD" : ""),
                    singleLine: textField.singleLine,
                    inputKind: textField.inputKind,
                    onValueChange: { state.updateTextField(fieldId: textField.id, value: $0) }
                )
                if let error = textField.error {
                    Text(validationErrorMessage(error))
                        .font(.caption)
                        .foregroundStyle(.red)
                }
            }
            .padding(.vertical, 2)
            #endif

        case .toggle(let toggleField):
            VStack(alignment: .leading, spacing: 4) {
                Toggle(
                    isOn: Binding(
                        get: { toggleField.value },
                        set: { state.updateToggleField(fieldId: toggleField.id, value: $0) }
                    )
                ) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(toggleField.label.text)
                        if let description = toggleField.description_ {
                            Text(description.text)
                                .font(.caption)
                                .flareSecondaryText()
                        }
                    }
                }
                if let error = toggleField.error {
                    Text(validationErrorMessage(error))
                        .font(.caption)
                        .foregroundStyle(.red)
                }
            }

        case .keyValueList(let kvField):
            VStack(alignment: .leading, spacing: 10) {
                Text(kvField.label.text)
                    .font(.subheadline.weight(.medium))
                if let description = kvField.description_ {
                    Text(description.text)
                        .font(.caption)
                        .flareSecondaryText()
                }
                ForEach(kvField.items, id: \.id) { entry in
                    #if os(iOS)
                    VStack(alignment: .leading, spacing: 8) {
                        HStack(alignment: .center, spacing: 8) {
                            AccountEditControlledTextField(
                                value: entry.key,
                                placeholder: kvField.keyPlaceholder?.text ?? UiStrings.accountEditFieldKeyPlaceholder.text,
                                singleLine: true,
                                inputKind: .plain,
                                onValueChange: { newKey in
                                    state.updateKeyValueKey(
                                        fieldId: kvField.id,
                                        rowId: entry.id,
                                        key: newKey
                                    )
                                }
                            )
                            .font(.subheadline.weight(.medium))
                            .frame(maxWidth: .infinity)
                            Button(role: .destructive) {
                                state.removeKeyValueItem(fieldId: kvField.id, rowId: entry.id)
                            } label: {
                                Image(systemName: "xmark.circle.fill")
                                    .foregroundStyle(.secondary)
                            }
                            .buttonStyle(.borderless)
                            .accessibilityLabel(Text(FlareAppleUILocalization.string("delete", fallback: "Delete")))
                        }
                        Divider()
                        AccountEditControlledTextField(
                            value: entry.value,
                            placeholder: kvField.valuePlaceholder?.text ?? UiStrings.accountEditFieldValuePlaceholder.text,
                            singleLine: true,
                            inputKind: .plain,
                            onValueChange: { newValue in
                                state.updateKeyValueValue(
                                    fieldId: kvField.id,
                                    rowId: entry.id,
                                    value: newValue
                                )
                            }
                        )
                        .font(.subheadline)
                        .frame(maxWidth: .infinity)
                    }
                    .padding(10)
                    .background(
                        RoundedRectangle(cornerRadius: 10, style: .continuous)
                            .fill(Color.secondary.opacity(0.08))
                    )
                    #else
                    HStack(alignment: .center, spacing: 8) {
                        AccountEditControlledTextField(
                            value: entry.key,
                            placeholder: kvField.keyPlaceholder?.text ?? UiStrings.accountEditFieldKeyPlaceholder.text,
                            singleLine: true,
                            inputKind: .plain,
                            onValueChange: { newKey in
                                state.updateKeyValueKey(
                                    fieldId: kvField.id,
                                    rowId: entry.id,
                                    key: newKey
                                )
                            }
                        )
                        .frame(width: 150)
                        AccountEditControlledTextField(
                            value: entry.value,
                            placeholder: kvField.valuePlaceholder?.text ?? UiStrings.accountEditFieldValuePlaceholder.text,
                            singleLine: true,
                            inputKind: .plain,
                            onValueChange: { newValue in
                                state.updateKeyValueValue(
                                    fieldId: kvField.id,
                                    rowId: entry.id,
                                    value: newValue
                                )
                            }
                        )
                        .frame(maxWidth: .infinity)
                        Button(role: .destructive) {
                            state.removeKeyValueItem(fieldId: kvField.id, rowId: entry.id)
                        } label: {
                            Image(fontAwesome: .xmark)
                        }
                        .buttonStyle(.borderless)
                        .accessibilityLabel(Text(FlareAppleUILocalization.string("delete", fallback: "Delete")))
                    }
                    #endif
                }
                if kvField.items.count < Int(kvField.maxItems) {
                    Button {
                        state.addKeyValueItem(fieldId: kvField.id)
                    } label: {
                        Label {
                            Text(UiStrings.accountEditAddField.text)
                        } icon: {
                            Image(fontAwesome: .plus)
                        }
                    }
                    .buttonStyle(.borderless)
                }
                if let error = kvField.error {
                    Text(validationErrorMessage(error))
                        .font(.caption)
                        .foregroundStyle(.red)
                }
            }
            .padding(.vertical, 2)

        case .singleSelect(let selectField):
            let selectionBinding = Binding<String>(
                get: { selectField.selectedId ?? Self.singleSelectNoneTag },
                set: { newValue in
                    state.updateSingleSelectField(
                        fieldId: selectField.id,
                        selectedId: newValue == Self.singleSelectNoneTag ? nil : newValue
                    )
                }
            )
            VStack(alignment: .leading, spacing: 4) {
                #if os(iOS)
                HStack(alignment: .center, spacing: 12) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(selectField.label.text)
                        if let description = selectField.description_ {
                            Text(description.text)
                                .font(.caption)
                                .flareSecondaryText()
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    Picker(selectField.label.text, selection: selectionBinding) {
                        if selectField.allowNone || selectField.selectedId == nil {
                            Text(UiStrings.accountEditNone.text)
                                .tag(Self.singleSelectNoneTag)
                        }
                        ForEach(selectField.options, id: \.id) { option in
                            Text(option.label.text)
                                .tag(option.id)
                        }
                    }
                    .labelsHidden()
                    .pickerStyle(.menu)
                    .tint(.secondary)
                    .fixedSize()
                }
                #else
                Picker(selection: selectionBinding) {
                    if selectField.allowNone || selectField.selectedId == nil {
                        Text(UiStrings.accountEditNone.text)
                            .tag(Self.singleSelectNoneTag)
                    }
                    ForEach(selectField.options, id: \.id) { option in
                        Text(option.label.text)
                            .tag(option.id)
                    }
                } label: {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(selectField.label.text)
                        if let description = selectField.description_ {
                            Text(description.text)
                                .font(.caption)
                                .flareSecondaryText()
                        }
                    }
                }
                #endif
                if let error = selectField.error {
                    Text(validationErrorMessage(error))
                        .font(.caption)
                        .foregroundStyle(.red)
                }
            }
        }
    }

    private func accountSettingsSection(showHeader: Bool) -> some View {
        Section {
            ForEach(displayedSettingEntries, id: \.id) { entry in
                switch onEnum(of: entry) {
                case .navigation(let navigation):
                    Button {
                        onOpenSettingDestination(navigation.destination)
                    } label: {
                        HStack(spacing: 12) {
                            #if os(iOS)
                            ZStack {
                                RoundedRectangle(cornerRadius: 7, style: .continuous)
                                    .fill(iosSettingBadgeColor(for: navigation.icon))
                                Image(systemName: iosSettingBadgeSymbol(for: navigation.icon))
                                    .font(.system(size: 14, weight: .semibold))
                                    .foregroundStyle(.white)
                            }
                            .frame(width: 29, height: 29)
                            #else
                            ZStack {
                                RoundedRectangle(cornerRadius: 7, style: .continuous)
                                    .fill(Color.accentColor.opacity(0.14))
                                navigation.icon.image
                                    .font(.system(size: 13))
                                    .foregroundStyle(Color.accentColor)
                            }
                            .frame(width: 28, height: 28)
                            #endif

                            VStack(alignment: .leading, spacing: 2) {
                                Text(navigation.title.text)
                                    .foregroundStyle(.primary)
                                if let subtitle = navigation.subtitle {
                                    Text(subtitle.text)
                                        .font(.caption)
                                        .flareSecondaryText()
                                }
                            }
                            Spacer()
                            Image(systemName: "chevron.right")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(.tertiary)
                        }
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("account_setting_\(navigation.id)")
                }
            }
        } header: {
            if showHeader {
                Text(UiStrings.accountEditSectionAccountSettings.text)
            }
        }
    }

    #if os(iOS)
    private func iosSettingBadgeSymbol(for icon: UiIcon) -> String {
        switch icon {
        case .list:
            "list.bullet"
        case .settings:
            "gearshape.fill"
        case .world:
            "globe"
        case .profile:
            "person.fill"
        case .notification:
            "bell.fill"
        default:
            "slider.horizontal.3"
        }
    }

    private func iosSettingBadgeColor(for icon: UiIcon) -> Color {
        switch icon {
        case .list:
            .teal
        case .settings:
            .indigo
        case .world:
            .blue
        default:
            .pink
        }
    }
    #endif

    private func errorBanner(message: String, onDismiss: @escaping () -> Void) -> some View {
        HStack(alignment: .top, spacing: 10) {
            Image(fontAwesome: .circleExclamation)
                .foregroundStyle(.red)
            Text(verbatim: message)
                .font(.subheadline)
                .foregroundStyle(.red)
                .frame(maxWidth: .infinity, alignment: .leading)
            Button(action: onDismiss) {
                Image(fontAwesome: .xmark)
                    .foregroundStyle(.secondary)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Text(FlareAppleUILocalization.string("Close", fallback: "Close")))
        }
    }

    private func validationErrorMessage(_ error: AccountEditValidationError) -> String {
        switch onEnum(of: error) {
        case .required:
            UiStrings.accountEditErrorBlank.text
        case .tooLong(let tooLong):
            "\(UiStrings.accountEditErrorTooLong.text) (\(tooLong.maxLength))"
        case .invalidUrl:
            UiStrings.accountEditErrorInvalidUrl.text
        case .invalidDate:
            UiStrings.accountEditErrorInvalidDate.text
        }
    }
}

#if os(iOS)
private enum AppleSectionFieldChunk: Identifiable {
    case standardRun(id: String, fields: [any EditableFieldState])
    case keyValueGroup(EditableFieldStateKeyValueList)

    var id: String {
        switch self {
        case .standardRun(let id, _): id
        case .keyValueGroup(let field): "kv_\(field.id)"
        }
    }
}

private func partitionAppleSectionFields(_ fields: [any EditableFieldState]) -> [AppleSectionFieldChunk] {
    var chunks: [AppleSectionFieldChunk] = []
    var currentRun: [any EditableFieldState] = []
    for field in fields {
        if case .keyValueList(let kvField) = onEnum(of: field) {
            if !currentRun.isEmpty {
                chunks.append(.standardRun(id: "run_\(chunks.count)_\(currentRun[0].id)", fields: currentRun))
                currentRun.removeAll()
            }
            chunks.append(.keyValueGroup(kvField))
        } else {
            currentRun.append(field)
        }
    }
    if !currentRun.isEmpty {
        chunks.append(.standardRun(id: "run_\(chunks.count)_\(currentRun[0].id)", fields: currentRun))
    }
    return chunks
}
#endif

enum AccountEditImageTarget: Identifiable {
    case banner
    case avatar

    var id: Self { self }
}

struct AccountEditHeaderPreview: View {
    let banner: EditableImageState?
    let avatar: EditableImageState?
    let bannerLocalFile: ComposeMediaFile?
    let avatarLocalFile: ComposeMediaFile?
    let onChooseImage: (AccountEditImageTarget) -> Void
    let onEnterUrl: (AccountEditImageTarget, String?) -> Void
    let onRemove: (AccountEditImageTarget) -> Void
    let onReset: (AccountEditImageTarget) -> Void

    #if os(iOS)
    private let bannerHeight: CGFloat = 144
    private let avatarSize: CGFloat = 88
    #else
    private let bannerHeight: CGFloat = 140
    private let avatarSize: CGFloat = 84
    #endif

    private var ringColor: Color {
        #if os(iOS)
        Color(uiColor: .systemGroupedBackground)
        #else
        Color(nsColor: .controlBackgroundColor)
        #endif
    }

    var body: some View {
        ZStack(alignment: .topLeading) {
            VStack(spacing: 0) {
                if let banner {
                    ZStack(alignment: .bottomTrailing) {
                        slotImageView(
                            slot: banner,
                            localFile: bannerLocalFile,
                            isAvatar: false
                        )
                        .frame(maxWidth: .infinity)
                        .frame(height: bannerHeight)
                        .clipped()

                        #if os(macOS)
                        Label {
                            Text(UiStrings.accountEditBanner.text)
                        } icon: {
                            Image(systemName: "camera")
                        }
                        .font(.caption.weight(.medium))
                        .padding(.horizontal, 10)
                        .padding(.vertical, 6)
                        .foregroundStyle(.white)
                        .background(.black.opacity(0.62), in: Capsule())
                        .overlay {
                            imageSlotMenu(slot: banner, target: .banner) {
                                Color.clear
                            }
                            .menuStyle(.borderlessButton)
                            .menuIndicator(.hidden)
                            .opacity(0.02)
                        }
                        .padding(10)
                        #else
                        imageSlotMenu(slot: banner, target: .banner) {
                            Label {
                                Text(UiStrings.accountEditBanner.text)
                            } icon: {
                                Image(systemName: "camera.fill")
                            }
                            .font(.caption.weight(.semibold))
                            .padding(.horizontal, 12)
                            .padding(.vertical, 7)
                            .foregroundStyle(.primary)
                            .backport
                            .glassEffect(.regularInteractive, in: .capsule, fallbackBackground: .regularMaterial)
                        }
                        .buttonStyle(.plain)
                        .tint(.primary)
                        .padding(12)
                        #endif
                    }
                    #if os(iOS)
                    .clipShape(RoundedRectangle(cornerRadius: 26, style: .continuous))
                    #else
                    .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                    #endif
                    if avatar != nil {
                        Color.clear
                            .frame(height: avatarSize / 2 + 8)
                    }
                } else if avatar != nil {
                    Color.clear
                        .frame(height: avatarSize + 16)
                }
            }

            if let avatar {
                let topOffset = banner != nil ? bannerHeight - avatarSize / 2 : 8
                #if os(macOS)
                ZStack(alignment: .bottomTrailing) {
                    slotImageView(
                        slot: avatar,
                        localFile: avatarLocalFile,
                        isAvatar: true
                    )
                    .frame(width: avatarSize, height: avatarSize)
                    .clipShape(Circle())
                    .overlay {
                        Circle()
                            .stroke(ringColor, lineWidth: 3.5)
                    }

                    Image(systemName: "camera")
                        .font(.caption2)
                        .foregroundStyle(.white)
                        .padding(6)
                        .background(.black.opacity(0.74), in: Circle())
                        .overlay {
                            Circle()
                                .stroke(ringColor, lineWidth: 2)
                        }
                        .overlay {
                            imageSlotMenu(slot: avatar, target: .avatar) {
                                Color.clear
                            }
                            .menuStyle(.borderlessButton)
                            .menuIndicator(.hidden)
                            .opacity(0.02)
                        }
                }
                .padding(.leading, 16)
                .padding(.top, topOffset)
                #else
                imageSlotMenu(slot: avatar, target: .avatar) {
                    ZStack(alignment: .bottomTrailing) {
                        slotImageView(
                            slot: avatar,
                            localFile: avatarLocalFile,
                            isAvatar: true
                        )
                        .frame(width: avatarSize, height: avatarSize)
                        .clipShape(Circle())
                        .overlay {
                            Circle()
                                .stroke(ringColor, lineWidth: 3.5)
                        }

                        Image(systemName: "camera.fill")
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(.primary)
                            .padding(8)
                            .backport
                            .glassEffect(.regularInteractive, in: .circle, fallbackBackground: .regularMaterial)
                    }
                }
                .buttonStyle(.plain)
                .tint(.secondary)
                .padding(.leading, 16)
                .padding(.top, topOffset)
                #endif
            }
        }
        .accessibilityElement(children: .contain)
    }

    @ViewBuilder
    private func slotImageView(
        slot: EditableImageState,
        localFile: ComposeMediaFile?,
        isAvatar: Bool
    ) -> some View {
        switch onEnum(of: slot.change) {
        case .remove:
            placeholderView(isAvatar: isAvatar, isRemoved: true)
        case .upload:
            if let localFile, let localImage = localImageView(from: localFile.url) {
                localImage
                    .resizable()
                    .scaledToFill()
            } else {
                placeholderView(isAvatar: isAvatar, isRemoved: false)
            }
        case .setUrl(let change):
            let trimmed = change.url.trimmingCharacters(in: .whitespacesAndNewlines)
            if !trimmed.isEmpty, slot.error == nil {
                NetworkImage(data: UiMediaImage(url: trimmed, proxy: slot.proxy), contentMode: .fill)
            } else {
                placeholderView(isAvatar: isAvatar, isRemoved: false)
            }
        case .unchanged:
            if let currentImage = slot.currentImage {
                NetworkImage(data: currentImage, contentMode: .fill)
            } else if let rawUrl = slot.currentUrl?.trimmingCharacters(in: .whitespacesAndNewlines), !rawUrl.isEmpty {
                NetworkImage(data: UiMediaImage(url: rawUrl, proxy: slot.proxy), contentMode: .fill)
            } else {
                placeholderView(isAvatar: isAvatar, isRemoved: false)
            }
        }
    }

    private func placeholderView(isAvatar: Bool, isRemoved: Bool) -> some View {
        ZStack {
            ringColor
            if isAvatar {
                #if os(iOS)
                Color(uiColor: .secondarySystemGroupedBackground)
                Color.accentColor.opacity(0.12)
                #else
                Color.accentColor.opacity(0.14)
                #endif
            } else {
                LinearGradient(
                    colors: [
                        Color.accentColor.opacity(0.18),
                        Color.indigo.opacity(0.12),
                    ],
                    startPoint: .topLeading,
                    endPoint: .bottomTrailing
                )
            }
            #if os(iOS)
            Image(systemName: isRemoved ? "trash" : (isAvatar ? "person.fill" : "photo"))
                .font(.system(size: isAvatar ? 32 : 24, weight: .medium))
                .foregroundStyle(.secondary)
            #else
            Image(fontAwesome: isRemoved ? .trash : (isAvatar ? .circleUser : .image))
                .font(.system(size: isAvatar ? 30 : 24))
                .foregroundStyle(.secondary)
            #endif
        }
    }

    private func localImageView(from url: URL) -> Image? {
        #if os(iOS)
        guard let image = UIImage(contentsOfFile: url.path) else { return nil }
        return Image(uiImage: image)
        #elseif os(macOS)
        guard let image = NSImage(contentsOf: url) else { return nil }
        return Image(nsImage: image)
        #endif
    }

    @ViewBuilder
    private func imageSlotMenu<LabelContent: View>(
        slot: EditableImageState,
        target: AccountEditImageTarget,
        @ViewBuilder label: () -> LabelContent
    ) -> some View {
        let isChanged: Bool = switch onEnum(of: slot.change) {
        case .unchanged: false
        case .upload, .setUrl, .remove: true
        }
        let hasImage: Bool = switch onEnum(of: slot.change) {
        case .remove:
            false
        case .upload, .setUrl:
            true
        case .unchanged:
            slot.currentImage != nil || !(slot.currentUrl?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
        }
        Menu {
            if slot.supportsUpload {
                Button {
                    onChooseImage(target)
                } label: {
                    Label {
                        Text(UiStrings.accountEditChooseImage.text)
                    } icon: {
                        #if os(iOS)
                        Image(systemName: "photo.on.rectangle")
                        #else
                        Image(fontAwesome: .image)
                        #endif
                    }
                }
            }
            if slot.supportsUrlInput {
                Button {
                    let initialUrl: String? = switch onEnum(of: slot.change) {
                    case .setUrl(let setUrl): setUrl.url
                    default: slot.currentUrl
                    }
                    onEnterUrl(target, initialUrl)
                } label: {
                    Label {
                        Text(UiStrings.accountEditEnterImageUrl.text)
                    } icon: {
                        Image(systemName: "link")
                    }
                }
            }
            if slot.canRemove && hasImage {
                Button(role: .destructive) {
                    onRemove(target)
                } label: {
                    Label {
                        Text(UiStrings.accountEditRemoveImage.text)
                    } icon: {
                        #if os(iOS)
                        Image(systemName: "trash")
                        #else
                        Image(fontAwesome: .trash)
                        #endif
                    }
                }
            }
            if isChanged {
                Button {
                    onReset(target)
                } label: {
                    Label {
                        Text(UiStrings.accountEditReset.text)
                    } icon: {
                        Image(systemName: "arrow.counterclockwise")
                    }
                }
            }
        } label: {
            label()
        }
        .menuStyle(.borderlessButton)
    }
}

private struct AccountEditControlledTextField: View {
    let value: String
    let placeholder: String
    let singleLine: Bool
    let inputKind: AccountEditFieldText.InputKind
    let trailingAligned: Bool
    let onValueChange: (String) -> Void

    @State private var localText: String
    @State private var lastDispatched: String
    @State private var pendingEchoes: [String] = []

    init(
        value: String,
        placeholder: String,
        singleLine: Bool,
        inputKind: AccountEditFieldText.InputKind,
        trailingAligned: Bool = false,
        onValueChange: @escaping (String) -> Void
    ) {
        self.value = value
        self.placeholder = placeholder
        self.singleLine = singleLine
        self.inputKind = inputKind
        self.trailingAligned = trailingAligned
        self.onValueChange = onValueChange
        _localText = State(initialValue: value)
        _lastDispatched = State(initialValue: value)
    }

    var body: some View {
        Group {
            if singleLine {
                TextField(text: $localText, prompt: placeholder.isEmpty ? nil : Text(verbatim: placeholder)) {
                    EmptyView()
                }
            } else {
                TextField(text: $localText, prompt: placeholder.isEmpty ? nil : Text(verbatim: placeholder), axis: .vertical) {
                    EmptyView()
                }
                .lineLimit(3...8)
            }
        }
        #if os(iOS)
        .multilineTextAlignment(trailingAligned && singleLine ? .trailing : .leading)
        .keyboardType(inputKind == .url ? .URL : .default)
        .textInputAutocapitalization(inputKind == .url || inputKind == .date ? .never : .sentences)
        .autocorrectionDisabled(inputKind == .url || inputKind == .date)
        #elseif os(macOS)
        .labelsHidden()
        .textFieldStyle(.roundedBorder)
        .multilineTextAlignment(.leading)
        #endif
        .onChange(of: localText) { _, newValue in
            guard newValue != lastDispatched else { return }
            lastDispatched = newValue
            pendingEchoes.append(newValue)
            onValueChange(newValue)
        }
        .onChange(of: value) { _, externalValue in
            if let matchIndex = pendingEchoes.firstIndex(of: externalValue) {
                pendingEchoes.removeFirst(matchIndex + 1)
                return
            }
            if externalValue != localText {
                pendingEchoes.removeAll()
                lastDispatched = externalValue
                localText = externalValue
            }
        }
    }
}

#if os(iOS)
private nonisolated struct PickedAccountImage: Transferable {
    let file: ComposeMediaFile
    let mimeType: String?

    static var transferRepresentation: some TransferRepresentation {
        FileRepresentation(importedContentType: .image) { received in
            let file = try ComposeMediaFile(copying: received.file)
            guard let source = CGImageSourceCreateWithURL(file.url as CFURL, nil),
                  let identifier = CGImageSourceGetType(source) else {
                throw CocoaError(.fileReadCorruptFile)
            }
            return PickedAccountImage(
                file: file,
                mimeType: UTType(identifier as String)?.preferredMIMEType
            )
        }
    }
}
#endif
