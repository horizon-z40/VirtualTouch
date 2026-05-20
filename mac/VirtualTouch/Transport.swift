import Foundation

/// 通用传输层状态。
enum TransportState: Equatable {
    case disconnected
    case connecting
    case connected
    case failed(String)
}

/// Mac 端与 Android 通讯的统一传输协议（WebSocket / BLE 都实现它）。
protocol Transport: AnyObject {
    var state: TransportState { get }
    var delegate: TransportDelegate? { get set }

    /// WebSocket 用：传 host:port 字符串"host:port"；BLE 用：传 peripheral identifier；空表示自动扫描。
    func connect(target: String)
    func disconnect()

    @discardableResult
    func sendTap(x: Int, y: Int, longPressMs: Int) -> String

    func sendPing()
}

protocol TransportDelegate: AnyObject {
    func transport(_ t: Transport, didChangeState state: TransportState)
    func transport(_ t: Transport, didReceiveAck id: String?, ok: Bool, error: String?)
    func transport(_ t: Transport, didReceiveHello device: String, screen: (Int, Int))
}

/// 用户在 Settings 中可选择的传输方式。
enum TransportKind: String, CaseIterable, Identifiable {
    case wifi
    case ble

    var id: String { rawValue }
    var displayName: String {
        switch self {
        case .wifi: return "Wi-Fi"
        case .ble:  return "Bluetooth"
        }
    }
}
