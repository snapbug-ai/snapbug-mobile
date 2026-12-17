import SwiftUI
import Snapbug

final class SampleAppState {
    static let shared = SampleAppState()
    var currentScreen = "ProductList"

    private init() {}
}

@main
struct SampleApp: App {

    #if DEBUG
    @UIApplicationDelegateAdaptor(SnapbugAppDelegate.self) var snapbugDelegate
    #endif

    init() {
        #if DEBUG
        // The simulator needs no host (defaults to localhost); on a physical device
        // pass your Mac's LAN IP: serverHost: "192.168.x.x"
        Snapbug.start(config: .init(
            screenNameProvider: { SampleAppState.shared.currentScreen },
            appVersion: Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String
        ))
        #endif
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
        }
    }
}
