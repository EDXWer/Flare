import FlareAppleCore
@preconcurrency import KotlinSharedUI
import SwiftUI

public struct StatusAddReactionSheet: View {
    private let accountType: AccountType
    @Environment(\.dismiss) private var dismiss
    #if os(iOS)
    @Environment(\.horizontalSizeClass) private var horizontalSizeClass
    #endif
    @State private var presenter: KotlinPresenter<AddReactionState>

    public var body: some View {
        StatusAddReactionSheetLayout(
            state: presenter.state.emojis,
            prefersExplicitClose: prefersExplicitClose,
            onSelect: { emoji in
                presenter.state.select(emoji: emoji)
                dismiss()
            },
            onClose: {
                dismiss()
            }
        )
        #if os(iOS)
        .toolbar(.hidden, for: .navigationBar)
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
        .presentationContentInteraction(.resizes)
        #endif
    }

    private var prefersExplicitClose: Bool {
        #if os(iOS)
        StatusReactionDismissPolicy.prefersExplicitClose(
            isCompactWidth: horizontalSizeClass == .compact,
            isMacOS: false
        )
        #else
        StatusReactionDismissPolicy.prefersExplicitClose(
            isCompactWidth: false,
            isMacOS: true
        )
        #endif
    }
}

struct StatusAddReactionSheetLayout: View {
    let state: UiState<EmojiData>
    let prefersExplicitClose: Bool
    let onSelect: (UiEmoji) -> Void
    let onClose: () -> Void

    var body: some View {
        StateView(state: state) { emojiData in
            EmojiPopup(
                data: emojiData,
                dismissAction: prefersExplicitClose ? .close(onClose) : .none,
                onItemClicked: onSelect
            )
        } loadingContent: {
            ProgressView()
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .overlay(alignment: .topTrailing) {
            if prefersExplicitClose, !isLoadedSuccess {
                EmojiDismissCloseButton(action: onClose)
                    .padding(.top, nonLoadedCloseTopPadding)
                    .padding(.trailing, 12)
            }
        }
    }

    private var isLoadedSuccess: Bool {
        if case .success = onEnum(of: state) {
            return true
        }
        return false
    }

    private var nonLoadedCloseTopPadding: CGFloat {
        #if os(iOS)
        14
        #else
        10
        #endif
    }
}

public extension StatusAddReactionSheet {
    init(
        accountType: AccountType,
        statusKey: MicroBlogKey
    ) {
        self.accountType = accountType
        self._presenter = .init(wrappedValue: .init(presenter: AddReactionPresenter(accountType: accountType, statusKey: statusKey)))
    }
}
