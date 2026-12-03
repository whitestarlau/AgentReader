import SwiftUI
import Foundation
import AgentReaderKit

@main
struct AgentReaderApp: App {
    var body: some Scene {
        WindowGroup {
            ComposeView()
                .ignoresSafeArea(.keyboard)
                // Files opened from Files.app / AirDrop / Mail arrive here.
                .onOpenURL { url in
                    IosFileExporterKt.handleIncomingFile(url: url)
                }
        }
    }
}
