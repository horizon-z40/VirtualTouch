import Foundation
import KeyboardShortcuts

/// 把所有预设的快捷键统一通过 KeyboardShortcuts 注册。
/// - 每个预设的 `id` 对应一个 `KeyboardShortcuts.Name`。
/// - 当用户在 UI 中录制快捷键时，KeyboardShortcuts 会自动持久化到 UserDefaults。
final class HotkeyManager {

    typealias Handler = (Preset) -> Void

    private var registered: Set<UUID> = []
    private var presetById: [UUID: Preset] = [:]
    private let onTrigger: Handler

    init(onTrigger: @escaping Handler) {
        self.onTrigger = onTrigger
    }

    /// 同步当前所有预设；新的注册，移除的取消。
    func sync(presets: [Preset]) {
        presetById = Dictionary(uniqueKeysWithValues: presets.map { ($0.id, $0) })

        let want = Set(presets.map { $0.id })
        // 移除多余
        let toRemove = registered.subtracting(want)
        for id in toRemove {
            KeyboardShortcuts.disable(shortcutName(for: id))
            KeyboardShortcuts.onKeyDown(for: shortcutName(for: id), action: {})
        }
        registered.subtract(toRemove)

        // 新增
        for id in want where !registered.contains(id) {
            let name = shortcutName(for: id)
            KeyboardShortcuts.onKeyDown(for: name) { [weak self] in
                guard let self = self, let p = self.presetById[id] else { return }
                self.onTrigger(p)
            }
            registered.insert(id)
        }
    }

    static func shortcutName(for id: UUID) -> KeyboardShortcuts.Name {
        if id == Preset.defaultTapID {
            return KeyboardShortcuts.Name(
                "vt.preset.\(id.uuidString)",
                default: KeyboardShortcuts.Shortcut(.one, modifiers: [.command])
            )
        }
        return KeyboardShortcuts.Name("vt.preset.\(id.uuidString)")
    }

    private func shortcutName(for id: UUID) -> KeyboardShortcuts.Name {
        HotkeyManager.shortcutName(for: id)
    }
}
