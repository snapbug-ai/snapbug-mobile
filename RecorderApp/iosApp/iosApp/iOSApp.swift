import SwiftUI
import ComposeApp

@main
struct iOSApp: App {
    var body: some Scene {
        WindowGroup {
            ContentView()
                .onOpenURL { url in
                    AuthDeeplink_iosKt.handleAuthDeeplink(url: url)
                }
        }
    }
}
