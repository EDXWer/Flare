import UIKit

@MainActor
enum MediaOrientationController {
    static var isLandscape: Bool {
        activeWindowScene?.effectiveGeometry.interfaceOrientation.isLandscape ?? false
    }

    static func setLandscape(_ enabled: Bool, onError: (@MainActor () -> Void)? = nil) {
        guard let scene = activeWindowScene else {
            onError?()
            return
        }

        scene.mediaKeyWindow?.rootViewController?.setNeedsUpdateOfSupportedInterfaceOrientations()
        let orientations: UIInterfaceOrientationMask = enabled ? .landscapeRight : .portrait
        scene.requestGeometryUpdate(.iOS(interfaceOrientations: orientations)) { error in
            print("Media orientation request failed: \(error)")
            guard let onError else { return }
            Task { @MainActor in
                onError()
            }
        }
    }

    static func whenRotationCompletes(_ completion: @escaping @MainActor () -> Void) {
        guard let coordinator = activeWindowScene?.mediaKeyWindow?.rootViewController?.transitionCoordinator else {
            completion()
            return
        }
        coordinator.animate(alongsideTransition: nil) { _ in
            Task { @MainActor in
                completion()
            }
        }
    }

    private static var activeWindowScene: UIWindowScene? {
        UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .first { $0.activationState == .foregroundActive }
    }
}

private extension UIWindowScene {
    var mediaKeyWindow: UIWindow? {
        windows.first { $0.isKeyWindow }
    }
}
