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
        StateView(state: presenter.state.emojis) { emojiData in
            EmojiPopup(
                data: emojiData,
                dismissAction: prefersExplicitClose ? .close { dismiss() } : .none
            ) { emoji in
                presenter.state.select(emoji: emoji)
                dismiss()
            }
        } loadingContent: {
            ProgressView()
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .overlay(alignment: .topTrailing) {
            if prefersExplicitClose, !isLoadedSuccess {
                EmojiDismissCloseButton {
                    dismiss()
                }
                .padding(.top, nonLoadedCloseTopPadding)
                .padding(.trailing, 12)
            }
        }
        #if os(iOS)
        .toolbar(.hidden, for: .navigationBar)
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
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

    private var isLoadedSuccess: Bool {
        if case .success = onEnum(of: presenter.state.emojis) {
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
