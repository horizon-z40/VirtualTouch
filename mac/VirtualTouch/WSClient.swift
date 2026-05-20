import Foundation
import Starscream

/// Starscream 封装的 WebSocket 客户端，支持断线自动重连，并实现 [Transport]。
final class WSClient: WebSocketDelegate, Transport {

    private(set) var state: TransportState = .disconnected {
        didSet { delegate?.transport(self, didChangeState: state) }
    }

    weak var delegate: TransportDelegate?

    private var socket: WebSocket?
    private var host: String = ""
    private var port: Int = 8765
    private var wantConnected: Bool = false
    private var reconnectAttempt: Int = 0
    private var reconnectTimer: DispatchSourceTimer?

    // MARK: - Transport API

    /// target 形如 "host:port"，host 不能为空；port 缺省 8765
    func connect(target: String) {
        let parts = target.split(separator: ":")
        let host = String(parts.first ?? "")
        let port = parts.count > 1 ? Int(parts[1]) ?? 8765 : 8765
        connect(host: host, port: port)
    }

    func connect(host: String, port: Int) {
        self.host = host
        self.port = port
        self.wantConnected = true
        self.reconnectAttempt = 0
        openSocket()
    }

    func disconnect() {
        wantConnected = false
        cancelReconnect()
        socket?.disconnect()
        socket = nil
        state = .disconnected
    }

    /// 发送 tap 指令。
    /// - Returns: 本次请求的 id，可用于关联回执。
    @discardableResult
    func sendTap(x: Int, y: Int, longPressMs: Int = 0) -> String {
        let id = UUID().uuidString
        var dict: [String: Any] = [
            "type": longPressMs > 0 ? "long_press" : "tap",
            "x": x,
            "y": y,
            "id": id
        ]
        if longPressMs > 0 { dict["duration"] = longPressMs }
        sendJSON(dict)
        return id
    }

    func sendPing() {
        sendJSON(["type": "ping", "id": UUID().uuidString])
    }

    // MARK: - Internal

    private func openSocket() {
        guard !host.isEmpty else { state = .failed("Empty host"); return }
        guard let url = URL(string: "ws://\(host):\(port)") else {
            state = .failed("Invalid host")
            return
        }
        var req = URLRequest(url: url)
        req.timeoutInterval = 5
        let s = WebSocket(request: req)
        s.delegate = self
        socket = s
        state = .connecting
        s.connect()
    }

    private func sendJSON(_ dict: [String: Any]) {
        guard let socket = socket, state == .connected else { return }
        guard let data = try? JSONSerialization.data(withJSONObject: dict),
              let str = String(data: data, encoding: .utf8) else { return }
        socket.write(string: str)
    }

    private func scheduleReconnect() {
        guard wantConnected else { return }
        cancelReconnect()
        reconnectAttempt += 1
        let delay = min(pow(2.0, Double(reconnectAttempt - 1)), 30.0) // 1,2,4,8,...,30s
        let t = DispatchSource.makeTimerSource(queue: .main)
        t.schedule(deadline: .now() + delay)
        t.setEventHandler { [weak self] in self?.openSocket() }
        t.resume()
        reconnectTimer = t
    }

    private func cancelReconnect() {
        reconnectTimer?.cancel()
        reconnectTimer = nil
    }

    // MARK: - WebSocketDelegate

    func didReceive(event: WebSocketEvent, client: WebSocketClient) {
        switch event {
        case .connected:
            reconnectAttempt = 0
            state = .connected
        case .disconnected(let reason, _):
            state = .disconnected
            if wantConnected { scheduleReconnect() } else { _ = reason }
        case .text(let str):
            handleText(str)
        case .binary:
            break
        case .error(let err):
            state = .failed(err?.localizedDescription ?? "unknown error")
            if wantConnected { scheduleReconnect() }
        case .cancelled, .peerClosed:
            state = .disconnected
            if wantConnected { scheduleReconnect() }
        case .ping, .pong, .viabilityChanged, .reconnectSuggested:
            break
        }
    }

    private func handleText(_ str: String) {
        guard let data = str.data(using: .utf8),
              let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return }
        let type = obj["type"] as? String ?? ""
        let id = obj["id"] as? String
        switch type {
        case "ack":
            let ok = obj["ok"] as? Bool ?? false
            let err = obj["error"] as? String
            delegate?.transport(self, didReceiveAck: id, ok: ok, error: err)
        case "hello":
            let device = obj["device"] as? String ?? "Unknown"
            let screen = obj["screen"] as? [String: Any]
            let w = (screen?["w"] as? Int) ?? 0
            let h = (screen?["h"] as? Int) ?? 0
            delegate?.transport(self, didReceiveHello: device, screen: (w, h))
        case "pong":
            break
        default:
            break
        }
    }
}
