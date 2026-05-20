import SwiftUI

/// 菜单栏面板：显示连接状态、预设列表（可一键触发）。
struct ContentView: View {

    @EnvironmentObject var state: AppState
    @Binding var showSettings: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            header

            Divider()

            HStack {
                Text("Presets").font(.headline)
                Spacer()
                Button { state.addPreset() } label: {
                    Image(systemName: "plus.circle")
                }.buttonStyle(.borderless)
            }

            if state.presets.isEmpty {
                Text("No presets yet.\nOpen Settings to add one.")
                    .font(.callout)
                    .foregroundStyle(.secondary)
                    .padding(.vertical, 8)
            } else {
                ForEach(state.presets) { p in
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(p.name).bold()
                            Text("(\(p.x), \(p.y))" + (p.longPressMs > 0 ? "  \(p.longPressMs)ms" : ""))
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                        Spacer()
                        Button {
                            state.trigger(p)
                        } label: {
                            Image(systemName: "play.fill")
                        }
                        .buttonStyle(.borderless)
                        .help("Trigger now")
                    }
                    .padding(.vertical, 2)
                }
            }

            Divider()

            HStack {
                Text(state.lastAck).font(.caption).foregroundStyle(.secondary)
                    .lineLimit(1).truncationMode(.middle)
                Spacer()
            }

            HStack {
                SettingsLink {
                    Text("Settings…")
                }
                Spacer()
                Button("Quit") { NSApplication.shared.terminate(nil) }
            }
        }
        .padding(14)
        .frame(width: 320)
    }

    @ViewBuilder
    private var header: some View {
        HStack(spacing: 8) {
            Circle()
                .fill(stateColor)
                .frame(width: 10, height: 10)
            Text(stateText).bold()
            Spacer()
            if state.isConnected, !state.remoteDevice.isEmpty {
                Text(state.remoteDevice)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }
        }
    }

    private var stateColor: Color {
        switch state.connectionState {
        case .connected: return .green
        case .connecting: return .orange
        case .failed: return .red
        case .disconnected: return .gray
        }
    }

    private var stateText: String {
        switch state.connectionState {
        case .connected: return "Connected"
        case .connecting: return "Connecting…"
        case .failed(let e): return "Failed: \(e)"
        case .disconnected: return "Disconnected"
        }
    }
}
