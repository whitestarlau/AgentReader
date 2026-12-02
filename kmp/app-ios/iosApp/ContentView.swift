import SwiftUI
import UIKit
import AgentReaderKit

/// Hosts the shared Compose UI (`MainViewController()` in `ui/src/iosMain`).
struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
