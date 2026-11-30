import SwiftUI
import KotlinSharedUI

public struct AvatarView: View {
    @Environment(\.timelineAppearance.avatarShape) private var avatarShape
    private let data: UiMedia?
    private let avatarShapeOverride: AvatarShape?

    public init(data: UiMedia?) {
        self.init(data: data, avatarShape: nil)
    }

    init(data: UiMedia?, avatarShape: AvatarShape?) {
        self.data = data
        self.avatarShapeOverride = avatarShape
    }

    public var body: some View {
        NetworkImage(data: data)
            .clipShape((avatarShapeOverride ?? avatarShape) == .circle ? AnyShape(.circle) : AnyShape(.rect(cornerRadius: 8)))
    }
}
