import SwiftUI

@main
struct VirtualTouchApp: App {

    @StateObject private var state = AppState()
    @State private var showSettings = false

    var body: some Scene {
        MenuBarExtra("VirtualTouch", systemImage: menuIcon) {
            ContentView(showSettings: $showSettings)
                .environmentObject(state)
        }
        .menuBarExtraStyle(.window)

        Settings {
            SettingsView()
                .environmentObject(state)
                .frame(minWidth: 560, minHeight: 480)
        }
    }

    private var menuIcon: String {
        switch state.connectionState {
        case .connected:    return "dot.radiowaves.left.and.right"
        case .connecting:   return "antenna.radiowaves.left.and.right.slash"
        case .failed:       return "exclamationmark.triangle"
        case .disconnected: return "antenna.radiowaves.left.and.right.slash"
        }
    }
}
