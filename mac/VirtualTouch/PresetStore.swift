import Foundation

/// 通过 UserDefaults 持久化预设列表 / 服务器地址。
enum PresetStore {

    private static let presetsKey = "vt.presets"
    private static let defaultPresetMigrationKey = "vt.defaultPreset.2700x1950.v1"
    private static let hostKey = "vt.host"
    private static let portKey = "vt.port"

    static func loadPresets() -> [Preset] {
        let presets: [Preset]
        if let data = UserDefaults.standard.data(forKey: presetsKey) {
            presets = (try? JSONDecoder().decode([Preset].self, from: data)) ?? []
        } else {
            presets = []
        }
        return migrateDefaultPresetIfNeeded(presets)
    }

    static func savePresets(_ presets: [Preset]) {
        if let data = try? JSONEncoder().encode(presets) {
            UserDefaults.standard.set(data, forKey: presetsKey)
        }
    }

    private static func migrateDefaultPresetIfNeeded(_ presets: [Preset]) -> [Preset] {
        guard !UserDefaults.standard.bool(forKey: defaultPresetMigrationKey) else {
            return presets
        }

        var migrated = presets
        if !migrated.contains(where: { $0.id == Preset.defaultTapID }) {
            migrated.insert(Preset.defaultTap, at: 0)
        }
        savePresets(migrated)
        UserDefaults.standard.set(true, forKey: defaultPresetMigrationKey)
        return migrated
    }

    static func loadHost() -> String {
        UserDefaults.standard.string(forKey: hostKey) ?? ""
    }

    static func saveHost(_ host: String) {
        UserDefaults.standard.set(host, forKey: hostKey)
    }

    static func loadPort() -> Int {
        let p = UserDefaults.standard.integer(forKey: portKey)
        return p == 0 ? 8765 : p
    }

    static func savePort(_ port: Int) {
        UserDefaults.standard.set(port, forKey: portKey)
    }

    // MARK: - Transport

    private static let transportKey = "vt.transport"
    private static let bleTargetKey = "vt.ble.target"

    static func loadTransport() -> TransportKind {
        let raw = UserDefaults.standard.string(forKey: transportKey) ?? TransportKind.wifi.rawValue
        return TransportKind(rawValue: raw) ?? .wifi
    }

    static func saveTransport(_ kind: TransportKind) {
        UserDefaults.standard.set(kind.rawValue, forKey: transportKey)
    }

    static func loadBleTarget() -> String {
        UserDefaults.standard.string(forKey: bleTargetKey) ?? ""
    }

    static func saveBleTarget(_ id: String) {
        UserDefaults.standard.set(id, forKey: bleTargetKey)
    }
}
