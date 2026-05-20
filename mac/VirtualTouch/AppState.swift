import Foundation
import SwiftUI
import Combine

@MainActor
final class AppState: ObservableObject, TransportDelegate {

    // MARK: - Persisted
    @Published var host: String { didSet { PresetStore.saveHost(host) } }
    @Published var port: Int   { didSet { PresetStore.savePort(port) } }
    @Published var transportKind: TransportKind {
        didSet {
            PresetStore.saveTransport(transportKind)
            switchTransport()
        }
    }
    /// BLE 选定设备的 identifier UUID 字符串（空表示自动选第一个）。
    @Published var bleTargetID: String { didSet { PresetStore.saveBleTarget(bleTargetID) } }

    @Published var presets: [Preset] {
        didSet {
            PresetStore.savePresets(presets)
            hotkey.sync(presets: presets)
        }
    }

    // MARK: - Runtime
    @Published var connectionState: TransportState = .disconnected
    @Published var remoteDevice: String = ""
    @Published var remoteScreen: (Int, Int) = (0, 0)
    @Published var lastAck: String = "-"

    /// 暴露给 Settings 的 BLE 客户端（用于扫描列表展示）。
    let bleClient: BLEClient = BLEClient()
    private let wsClient: WSClient = WSClient()

    /// 当前生效的传输层。
    private(set) var current: Transport

    private lazy var hotkey: HotkeyManager = HotkeyManager { [weak self] preset in
        self?.trigger(preset)
    }

    init() {
        self.host = PresetStore.loadHost()
        self.port = PresetStore.loadPort()
        self.presets = PresetStore.loadPresets()
        self.transportKind = PresetStore.loadTransport()
        self.bleTargetID = PresetStore.loadBleTarget()

        // 默认先选 ws 作为 current；初始化 init 完后 switchTransport 会按需切换
        self.current = wsClient
        wsClient.delegate = self
        bleClient.delegate = self
        switchTransport()

        // 同步快捷键
        self.hotkey.sync(presets: self.presets)
        // 自动尝试连接
        autoConnectIfPossible()
    }

    // MARK: - Connection

    private func switchTransport() {
        // 切换前断掉旧连接
        current.disconnect()
        current = (transportKind == .wifi) ? wsClient : bleClient
        connectionState = current.state
    }

    private func autoConnectIfPossible() {
        switch transportKind {
        case .wifi:
            if !host.isEmpty { connect() }
        case .ble:
            // 不自动连接 BLE，避免无意中开启扫描；用户需在 Settings 中点击连接。
            break
        }
    }

    func connect() {
        switch transportKind {
        case .wifi:
            current.connect(target: "\(host):\(port)")
        case .ble:
            current.connect(target: bleTargetID)
        }
    }

    func disconnect() {
        current.disconnect()
    }

    func startBleScan() {
        bleClient.startScanning()
    }

    func stopBleScan() {
        bleClient.stopScanning()
    }

    var isConnected: Bool {
        if case .connected = connectionState { return true }
        return false
    }

    // MARK: - Presets

    func addPreset() {
        presets.append(Preset(name: "Preset \(presets.count + 1)", x: 540, y: 1200))
    }

    func deletePreset(_ preset: Preset) {
        presets.removeAll { $0.id == preset.id }
    }

    func update(_ preset: Preset) {
        guard let idx = presets.firstIndex(where: { $0.id == preset.id }) else { return }
        presets[idx] = preset
    }

    // MARK: - Trigger

    func trigger(_ preset: Preset) {
        guard isConnected else {
            lastAck = "Not connected"
            return
        }
        let id = current.sendTap(x: preset.x, y: preset.y, longPressMs: preset.longPressMs)
        lastAck = "Sent \(preset.name) → (\(preset.x), \(preset.y)) [\(id.prefix(6))…]"
    }

    func sendTestTap() {
        guard isConnected else { lastAck = "Not connected"; return }
        let id = current.sendTap(x: 100, y: 100, longPressMs: 0)
        lastAck = "Sent test (100,100) [\(id.prefix(6))…]"
    }

    // MARK: - TransportDelegate

    nonisolated func transport(_ t: Transport, didChangeState state: TransportState) {
        Task { @MainActor in self.connectionState = state }
    }

    nonisolated func transport(_ t: Transport, didReceiveAck id: String?, ok: Bool, error: String?) {
        Task { @MainActor in
            let shortId = id.map { String($0.prefix(6)) + "…" } ?? "-"
            self.lastAck = "Ack \(shortId): " + (ok ? "OK" : "FAIL (\(error ?? "?"))")
        }
    }

    nonisolated func transport(_ t: Transport, didReceiveHello device: String, screen: (Int, Int)) {
        Task { @MainActor in
            self.remoteDevice = device
            self.remoteScreen = screen
        }
    }
}
