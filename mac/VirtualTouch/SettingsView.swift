import SwiftUI
import KeyboardShortcuts

struct SettingsView: View {

    @EnvironmentObject var state: AppState

    var body: some View {
        TabView {
            connectionTab
                .tabItem { Label("Server", systemImage: "network") }
            presetsTab
                .tabItem { Label("Presets", systemImage: "list.bullet.rectangle") }
            aboutTab
                .tabItem { Label("About", systemImage: "info.circle") }
        }
        .padding()
    }

    // MARK: - Server

    private var connectionTab: some View {
        Form {
            Section("Transport") {
                Picker("", selection: $state.transportKind) {
                    ForEach(TransportKind.allCases) { kind in
                        Text(kind.displayName).tag(kind)
                    }
                }
                .pickerStyle(.segmented)
                .labelsHidden()
            }

            if state.transportKind == .wifi {
                wifiSection
            } else {
                bleSection
            }

            Section("Last activity") {
                Text(state.lastAck).font(.callout).foregroundStyle(.secondary)
            }
        }
        .formStyle(.grouped)
    }

    private var wifiSection: some View {
        Section("Android Server") {
            TextField("Host (IP)", text: $state.host)
                .textFieldStyle(.roundedBorder)

            HStack {
                Text("Port")
                TextField("8765", value: $state.port, formatter: portFormatter)
                    .textFieldStyle(.roundedBorder)
                    .frame(width: 100)
            }

            HStack {
                Button("Connect") { state.connect() }
                    .disabled(state.host.isEmpty)
                Button("Disconnect") { state.disconnect() }
                    .disabled(!state.isConnected && state.connectionState != .connecting)
                Spacer()
                statusBadge
            }

            if state.isConnected {
                Text("Device: \(state.remoteDevice) — Screen: \(state.remoteScreen.0)×\(state.remoteScreen.1)")
                    .font(.callout)
                    .foregroundStyle(.secondary)
            }

            Button("Send Test Tap (100,100)") { state.sendTestTap() }
                .disabled(!state.isConnected)
        }
    }

    private var bleSection: some View {
        Section("Bluetooth (BLE)") {
            HStack {
                Button("Scan") { state.startBleScan() }
                Button("Stop") { state.stopBleScan() }
                Spacer()
                statusBadge
            }

            BLEDeviceList()
                .environmentObject(state)

            HStack {
                Button("Connect") { state.connect() }
                Button("Disconnect") { state.disconnect() }
                    .disabled(!state.isConnected && state.connectionState != .connecting)
            }

            if state.isConnected {
                Text("Device: \(state.remoteDevice) — Screen: \(state.remoteScreen.0)×\(state.remoteScreen.1)")
                    .font(.callout).foregroundStyle(.secondary)
            }

            Button("Send Test Tap (100,100)") { state.sendTestTap() }
                .disabled(!state.isConnected)
        }
    }

    private var statusBadge: some View {
        HStack(spacing: 6) {
            Circle().fill(badgeColor).frame(width: 8, height: 8)
            Text(badgeText).font(.caption).foregroundStyle(.secondary)
        }
    }

    private var badgeColor: Color {
        switch state.connectionState {
        case .connected: return .green
        case .connecting: return .orange
        case .failed: return .red
        case .disconnected: return .gray
        }
    }

    private var badgeText: String {
        switch state.connectionState {
        case .connected: return "Connected"
        case .connecting: return "Connecting…"
        case .failed(let e): return "Failed: \(e)"
        case .disconnected: return "Disconnected"
        }
    }

    private var portFormatter: NumberFormatter {
        let f = NumberFormatter()
        f.numberStyle = .none
        f.minimum = 1
        f.maximum = 65535
        return f
    }

    // MARK: - Presets

    private var presetsTab: some View {
        VStack(alignment: .leading) {
            HStack {
                Text("Presets").font(.headline)
                Spacer()
                Button {
                    state.addPreset()
                } label: {
                    Label("Add", systemImage: "plus")
                }
            }
            .padding(.horizontal, 8)

            if state.presets.isEmpty {
                Text("No presets. Click ‘Add’ to create one.")
                    .foregroundStyle(.secondary)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                ScrollView {
                    VStack(spacing: 12) {
                        ForEach(state.presets) { p in
                            PresetRow(preset: p)
                                .environmentObject(state)
                        }
                    }
                    .padding(8)
                }
            }
        }
    }

    private var aboutTab: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("VirtualTouch").font(.title).bold()
            Text("Press a hotkey on your Mac → tap a fixed coordinate on your Android device.")
            Text("• Connection: WebSocket on the same Wi-Fi network")
            Text("• Android requirement: Accessibility Service enabled")
            Spacer()
        }
        .padding()
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// 单个预设行
private struct PresetRow: View {

    @EnvironmentObject var state: AppState
    @State var preset: Preset

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                TextField("Name", text: $preset.name)
                    .textFieldStyle(.roundedBorder)
                Spacer()
                Button(role: .destructive) {
                    state.deletePreset(preset)
                } label: {
                    Image(systemName: "trash")
                }
                .buttonStyle(.borderless)
            }

            HStack {
                Text("X")
                TextField("X", value: $preset.x, formatter: intFormatter)
                    .textFieldStyle(.roundedBorder)
                    .frame(width: 90)
                Text("Y")
                TextField("Y", value: $preset.y, formatter: intFormatter)
                    .textFieldStyle(.roundedBorder)
                    .frame(width: 90)
                Text("Long press (ms)")
                TextField("0 = tap", value: $preset.longPressMs, formatter: intFormatter)
                    .textFieldStyle(.roundedBorder)
                    .frame(width: 90)
                Spacer()
                Button {
                    state.trigger(preset)
                } label: {
                    Image(systemName: "play.fill")
                }
                .buttonStyle(.bordered)
                .help("Trigger now")
            }

            HStack {
                Text("Shortcut").bold()
                KeyboardShortcuts.Recorder(for: HotkeyManager.shortcutName(for: preset.id))
            }
        }
        .padding(10)
        .background(Color(NSColor.controlBackgroundColor))
        .clipShape(RoundedRectangle(cornerRadius: 8))
        .onChange(of: preset) { newValue in
            state.update(newValue)
        }
    }

    private var intFormatter: NumberFormatter {
        let f = NumberFormatter()
        f.numberStyle = .none
        f.minimum = 0
        return f
    }
}

/// BLE 扫描结果列表（可点击设置目标）。
private struct BLEDeviceList: View {
    @EnvironmentObject var state: AppState

    var body: some View {
        BLEDeviceListInner(ble: state.bleClient, state: state)
    }
}

/// 真正监听 BLEClient 的内层 View，避免重复创建。
private struct BLEDeviceListInner: View {
    @ObservedObject var ble: BLEClient
    @ObservedObject var state: AppState

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            if ble.discovered.isEmpty {
                Text("No devices yet. Click Scan to start.")
                    .font(.callout).foregroundStyle(.secondary)
            } else {
                ForEach(ble.discovered) { dev in
                    HStack {
                        let isSelected = state.bleTargetID == dev.id.uuidString
                        Image(systemName: isSelected ? "largecircle.fill.circle" : "circle")
                            .foregroundStyle(isSelected ? Color.accentColor : .secondary)
                        Text(dev.name)
                        Text(dev.id.uuidString.prefix(8) + "…")
                            .font(.caption).foregroundStyle(.tertiary)
                        Spacer()
                    }
                    .contentShape(Rectangle())
                    .onTapGesture {
                        state.bleTargetID = dev.id.uuidString
                    }
                }
            }
        }
    }
}
