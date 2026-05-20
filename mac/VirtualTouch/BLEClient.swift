import Foundation
import CoreBluetooth

/// 扫描发现的 BLE 设备摘要。
struct BLEDevice: Identifiable, Equatable {
    let id: UUID
    let name: String
}

/// CoreBluetooth 客户端，扫描 VirtualTouch 服务、写命令、订阅事件通知。
final class BLEClient: NSObject, ObservableObject, Transport {

    // GATT UUIDs（与 Android 端一致）
    static let serviceUUID = CBUUID(string: "A1F0")
    static let cmdCharUUID = CBUUID(string: "A1F1")
    static let evtCharUUID = CBUUID(string: "A1F2")

    private(set) var state: TransportState = .disconnected {
        didSet { delegate?.transport(self, didChangeState: state) }
    }

    weak var delegate: TransportDelegate?

    /// 扫描期间收集到的设备。Settings 显示用。
    @Published var discovered: [BLEDevice] = []

    /// 当前请求连接的目标 identifier；nil 表示自动选第一个。
    private var desiredTargetID: UUID?

    private var central: CBCentralManager?
    private var peripheral: CBPeripheral?
    private var cmdChar: CBCharacteristic?
    private var evtChar: CBCharacteristic?
    private var rxBuffer = Data()

    // 排队等待发送（central 还没 ready 时）
    private var pendingWrites: [Data] = []

    override init() {
        super.init()
    }

    // MARK: - Transport API

    /// target 可以是 peripheral identifier (UUID String)；为空时连接第一个发现的。
    func connect(target: String) {
        desiredTargetID = UUID(uuidString: target)
        state = .connecting
        if central == nil {
            central = CBCentralManager(delegate: self, queue: .main)
        } else {
            startScan()
        }
    }

    func disconnect() {
        if let p = peripheral {
            central?.cancelPeripheralConnection(p)
        }
        central?.stopScan()
        peripheral = nil
        cmdChar = nil
        evtChar = nil
        rxBuffer.removeAll()
        state = .disconnected
    }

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

    /// 启动扫描；Settings 中可调用以列出设备。
    func startScanning() {
        if central == nil {
            central = CBCentralManager(delegate: self, queue: .main)
        } else if central?.state == .poweredOn {
            startScan()
        }
    }

    func stopScanning() {
        central?.stopScan()
    }

    // MARK: - Internals

    private func startScan() {
        guard let central = central, central.state == .poweredOn else { return }
        discovered.removeAll()
        central.scanForPeripherals(withServices: [Self.serviceUUID], options: nil)
    }

    private func sendJSON(_ dict: [String: Any]) {
        guard let data = try? JSONSerialization.data(withJSONObject: dict) else { return }
        writeChunked(data)
    }

    private func writeChunked(_ data: Data) {
        guard let p = peripheral, let ch = cmdChar else {
            // 缓存
            pendingWrites.append(data)
            return
        }
        // 单包最大长度（含 1 字节包头）
        let maxLen = max(20, p.maximumWriteValueLength(for: .withoutResponse))
        let payloadCap = maxLen - 1
        var idx = 0
        while idx < data.count {
            let end = min(idx + payloadCap, data.count)
            let isLast = end == data.count
            var chunk = Data()
            chunk.append(isLast ? 0x00 : 0x80)
            chunk.append(data[idx..<end])
            p.writeValue(chunk, for: ch, type: .withoutResponse)
            idx = end
        }
    }

    private func handleIncoming(_ data: Data) {
        guard !data.isEmpty else { return }
        let header = data[0]
        let payload = data.dropFirst()
        rxBuffer.append(payload)
        if header == 0x00 {
            // last chunk
            let pkt = rxBuffer
            rxBuffer.removeAll()
            handleJsonData(pkt)
        }
    }

    private func handleJsonData(_ data: Data) {
        guard let obj = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else { return }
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
        default:
            break
        }
    }

    private func flushPending() {
        let copy = pendingWrites
        pendingWrites.removeAll()
        for d in copy { writeChunked(d) }
    }
}

// MARK: - CBCentralManagerDelegate

extension BLEClient: CBCentralManagerDelegate {
    func centralManagerDidUpdateState(_ cm: CBCentralManager) {
        switch cm.state {
        case .poweredOn:
            startScan()
        case .poweredOff:
            state = .failed("Bluetooth is off")
        case .unauthorized:
            state = .failed("Bluetooth permission denied")
        case .unsupported:
            state = .failed("Bluetooth not supported")
        default:
            break
        }
    }

    func centralManager(_ cm: CBCentralManager, didDiscover p: CBPeripheral,
                        advertisementData: [String : Any], rssi RSSI: NSNumber) {
        let name = p.name ?? (advertisementData[CBAdvertisementDataLocalNameKey] as? String) ?? "Unknown"
        if !discovered.contains(where: { $0.id == p.identifier }) {
            discovered.append(BLEDevice(id: p.identifier, name: name))
        }
        // 按 desiredTargetID 选连
        if let want = desiredTargetID, p.identifier != want { return }
        // 找到目标，停止扫描并连接
        cm.stopScan()
        peripheral = p
        p.delegate = self
        cm.connect(p, options: nil)
    }

    func centralManager(_ cm: CBCentralManager, didConnect p: CBPeripheral) {
        p.discoverServices([Self.serviceUUID])
    }

    func centralManager(_ cm: CBCentralManager, didFailToConnect p: CBPeripheral, error: Error?) {
        state = .failed(error?.localizedDescription ?? "connect failed")
    }

    func centralManager(_ cm: CBCentralManager, didDisconnectPeripheral p: CBPeripheral, error: Error?) {
        peripheral = nil
        cmdChar = nil
        evtChar = nil
        state = .disconnected
    }
}

// MARK: - CBPeripheralDelegate

extension BLEClient: CBPeripheralDelegate {
    func peripheral(_ p: CBPeripheral, didDiscoverServices error: Error?) {
        guard let svcs = p.services else { return }
        for s in svcs where s.uuid == Self.serviceUUID {
            p.discoverCharacteristics([Self.cmdCharUUID, Self.evtCharUUID], for: s)
        }
    }

    func peripheral(_ p: CBPeripheral, didDiscoverCharacteristicsFor service: CBService, error: Error?) {
        guard let chars = service.characteristics else { return }
        for ch in chars {
            if ch.uuid == Self.cmdCharUUID { cmdChar = ch }
            if ch.uuid == Self.evtCharUUID {
                evtChar = ch
                p.setNotifyValue(true, for: ch)
            }
        }
        if cmdChar != nil && evtChar != nil {
            state = .connected
            flushPending()
        }
    }

    func peripheral(_ p: CBPeripheral, didUpdateValueFor characteristic: CBCharacteristic, error: Error?) {
        guard characteristic.uuid == Self.evtCharUUID, let value = characteristic.value else { return }
        handleIncoming(value)
    }
}
