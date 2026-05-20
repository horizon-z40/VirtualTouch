import Foundation

/// 一个预设：把一个全局快捷键映射到 Android 屏幕上的一个坐标。
struct Preset: Identifiable, Codable, Equatable, Hashable {
    var id: UUID = UUID()
    var name: String
    var x: Int
    var y: Int
    /// 长按时长（毫秒）；0 表示普通 tap。
    var longPressMs: Int = 0
}
