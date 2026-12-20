import SwiftUI
import SwiftUIBackports

struct TabBarMinimizeModifier: ViewModifier {
    let minimizesOnScroll: Bool

    func body(content: Content) -> some View {
        content
            .backport
            .tabBarMinimizeBehavior(minimizesOnScroll ? .onScrollDown : .never)
    }
}
