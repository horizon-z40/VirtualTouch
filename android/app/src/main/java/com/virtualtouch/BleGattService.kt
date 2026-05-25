package com.virtualtouch

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.util.UUID

/**
 * Android 作为 BLE Peripheral / GATT Server。
 *
 * - 广播一个固定 service UUID (A1F0)，name = "VirtualTouch"；
 * - Cmd 特征 (A1F1, write) : Mac 写入 JSON 命令（支持分包，包头 1 字节：0x80=more, 0x00=last）；
 * - Evt 特征 (A1F2, notify) : 主动推送 hello/ack/pong；
 *
 * 收到 tap 命令后通过 [TapBus.dispatchTap] 走原有的无障碍点击流程。
 */
class BleGattService(private val ctx: Context) {

    enum class State { OFF, STARTING, ADVERTISING, CONNECTED, ERROR, UNSUPPORTED }

    @Volatile var state: State = State.OFF
        private set

    @Volatile var lastError: String? = null
        private set

    private var gattServer: BluetoothGattServer? = null
    private var advertiser: BluetoothLeAdvertiser? = null
    private val connectedDevices = mutableSetOf<BluetoothDevice>()
    private val notifyDevices = mutableSetOf<BluetoothDevice>()

    /** 单连接收包缓冲（key = device address）。 */
    private val rxBuffers = mutableMapOf<String, StringBuilder>()

    private val mainHandler = Handler(Looper.getMainLooper())

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (!hasPermissions()) { setError("Missing BLE permissions"); return false }
        val bm = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            ?: run { setError("No BluetoothManager"); return false }
        val adapter = bm.adapter ?: run { setError("Bluetooth not available"); return false }
        if (!adapter.isEnabled) { setError("Bluetooth disabled"); return false }
        val adv = adapter.bluetoothLeAdvertiser
        if (adv == null) { state = State.UNSUPPORTED; lastError = "BLE Advertising not supported"; return false }

        state = State.STARTING

        // Build GATT server
        val server = bm.openGattServer(ctx, gattCallback) ?: run { setError("openGattServer failed"); return false }
        val service = BluetoothGattService(SERVICE_UUID, BluetoothGattService.SERVICE_TYPE_PRIMARY)

        val cmdChar = BluetoothGattCharacteristic(
            CMD_CHAR_UUID,
            BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
            BluetoothGattCharacteristic.PERMISSION_WRITE
        )
        service.addCharacteristic(cmdChar)

        val evtChar = BluetoothGattCharacteristic(
            EVT_CHAR_UUID,
            BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            BluetoothGattCharacteristic.PERMISSION_READ
        )
        // CCCD descriptor for notify subscription
        val cccd = BluetoothGattDescriptor(
            CCCD_UUID,
            BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE
        )
        evtChar.addDescriptor(cccd)
        service.addCharacteristic(evtChar)

        server.addService(service)
        gattServer = server

        // Start advertising
        // Workaround: some ROMs cap device name length; rename to "VirtualTouch" if possible.
        try { adapter.name = ADV_NAME } catch (_: Throwable) {}

        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
            .setConnectable(true)
            .build()

        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(true)
            .addServiceUuid(android.os.ParcelUuid(SERVICE_UUID))
            .build()

        adv.startAdvertising(settings, data, advCallback)
        advertiser = adv
        TapBus.notifyChanged()
        return true
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        try { advertiser?.stopAdvertising(advCallback) } catch (_: Throwable) {}
        try { gattServer?.close() } catch (_: Throwable) {}
        advertiser = null
        gattServer = null
        connectedDevices.clear()
        notifyDevices.clear()
        rxBuffers.clear()
        state = State.OFF
        TapBus.notifyChanged()
    }

    private fun setError(msg: String) {
        Log.w(TAG, msg)
        state = State.ERROR
        lastError = msg
        TapBus.notifyChanged()
    }

    private fun hasPermissions(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val needs = arrayOf(
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT
            )
            for (p in needs) {
                if (ContextCompat.checkSelfPermission(ctx, p) != PackageManager.PERMISSION_GRANTED) return false
            }
        }
        return true
    }

    // ---------------- AdvertiseCallback ----------------
    private val advCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(s: AdvertiseSettings) {
            state = State.ADVERTISING
            TapBus.notifyChanged()
            Log.i(TAG, "advertising started")
        }
        override fun onStartFailure(errorCode: Int) {
            setError("advertise failed code=$errorCode")
        }
    }

    // ---------------- GattServerCallback ----------------
    private val gattCallback = object : BluetoothGattServerCallback() {

        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    connectedDevices += device
                    state = State.CONNECTED
                    Log.i(TAG, "connected: ${device.address}")
                    // 主动 hello
                    mainHandler.post { sendHello(device) }
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    connectedDevices -= device
                    notifyDevices -= device
                    rxBuffers.remove(device.address)
                    state = if (connectedDevices.isEmpty()) State.ADVERTISING else State.CONNECTED
                    Log.i(TAG, "disconnected: ${device.address}")
                }
            }
            TapBus.notifyChanged()
        }

        @SuppressLint("MissingPermission")
        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray
        ) {
            if (characteristic.uuid == CMD_CHAR_UUID) {
                handleCmdChunk(device, value)
            }
            if (responseNeeded) {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, null)
            }
        }

        @SuppressLint("MissingPermission")
        override fun onDescriptorWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray
        ) {
            if (descriptor.uuid == CCCD_UUID) {
                val enable = value.isNotEmpty() &&
                    value[0] == BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE[0]
                if (enable) notifyDevices += device else notifyDevices -= device
                Log.i(TAG, "cccd ${device.address} notify=$enable")
            }
            if (responseNeeded) {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, null)
            }
        }

        @SuppressLint("MissingPermission")
        override fun onCharacteristicReadRequest(
            device: BluetoothDevice,
            requestId: Int,
            offset: Int,
            characteristic: BluetoothGattCharacteristic
        ) {
            // Reply empty bytes (we use notifications)
            gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, ByteArray(0))
        }
    }

    // ---------------- Chunk assembly ----------------

    private fun handleCmdChunk(device: BluetoothDevice, value: ByteArray) {
        if (value.isEmpty()) return
        val header = value[0].toInt() and 0xFF
        val payload = value.copyOfRange(1, value.size)
        val buf = rxBuffers.getOrPut(device.address) { StringBuilder() }
        buf.append(String(payload, Charsets.UTF_8))
        if (header and 0x80 == 0) {
            // last chunk → parse JSON
            val str = buf.toString()
            buf.setLength(0)
            handleJson(device, str)
        }
    }

    private fun handleJson(device: BluetoothDevice, raw: String) {
        val obj = try { JSONObject(raw) } catch (_: Throwable) {
            sendAck(device, null, false, "BAD_REQUEST"); return
        }
        val id = obj.optString("id", null)
        when (obj.optString("type")) {
            "ping" -> sendNotify(device, JSONObject().put("type","pong").put("id", id).toString())
            "tap" -> handleTap(device, obj, id, longPress = false)
            "long_press" -> handleTap(device, obj, id, longPress = true)
            else -> sendAck(device, id, false, "BAD_REQUEST")
        }
    }

    private fun handleTap(device: BluetoothDevice, obj: JSONObject, id: String?, longPress: Boolean) {
        val svc = TapAccessibilityService.instance
        if (svc == null) { sendAck(device, id, false, "ACCESSIBILITY_NOT_ENABLED"); return }
        val x = obj.optDouble("x", -1.0).toFloat()
        val y = obj.optDouble("y", -1.0).toFloat()
        val metrics = ctx.resources.displayMetrics
        if (x < 0 || y < 0 || x > metrics.widthPixels || y > metrics.heightPixels) {
            sendAck(device, id, false, "INVALID_COORDINATE"); return
        }
        val duration = if (longPress) {
            obj.optLong("duration", 600L)
        } else {
            TapAccessibilityService.DEFAULT_TAP_DURATION_MS
        }
        mainHandler.post {
            val ok = svc.tap(x, y, duration)
            TapBus.lastTap = "(${x.toInt()}, ${y.toInt()}) ${if (ok) "OK" else "FAIL"} (BLE)"
            TapBus.notifyChanged()
            sendAck(device, id, ok, if (ok) null else "INTERNAL_ERROR")
        }
    }

    // ---------------- Notify ----------------

    @SuppressLint("MissingPermission")
    private fun sendHello(device: BluetoothDevice) {
        val metrics = ctx.resources.displayMetrics
        val hello = JSONObject()
            .put("type", "hello")
            .put("device", "${Build.MANUFACTURER} ${Build.MODEL}")
            .put("version", 1)
            .put("screen", JSONObject().put("w", metrics.widthPixels).put("h", metrics.heightPixels))
        sendNotify(device, hello.toString())
    }

    @SuppressLint("MissingPermission")
    private fun sendAck(device: BluetoothDevice, id: String?, ok: Boolean, error: String?) {
        val json = JSONObject().put("type", "ack").put("ok", ok)
        if (id != null) json.put("id", id)
        if (error != null) json.put("error", error)
        sendNotify(device, json.toString())
    }

    @SuppressLint("MissingPermission")
    private fun sendNotify(device: BluetoothDevice, str: String) {
        val server = gattServer ?: return
        if (device !in notifyDevices) {
            // Notification not subscribed yet, drop silently
            return
        }
        val service = server.getService(SERVICE_UUID) ?: return
        val ch = service.getCharacteristic(EVT_CHAR_UUID) ?: return
        val bytes = str.toByteArray(Charsets.UTF_8)
        val chunks = bytes.toList().chunked(MTU_PAYLOAD)
        for ((i, chunk) in chunks.withIndex()) {
            val isLast = i == chunks.lastIndex
            val out = ByteArray(chunk.size + 1)
            out[0] = (if (isLast) 0x00 else 0x80).toByte()
            for ((j, b) in chunk.withIndex()) out[j + 1] = b
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    server.notifyCharacteristicChanged(device, ch, false, out)
                } else {
                    @Suppress("DEPRECATION")
                    ch.value = out
                    @Suppress("DEPRECATION")
                    server.notifyCharacteristicChanged(device, ch, false)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "notify failed", t)
                break
            }
        }
    }

    companion object {
        private const val TAG = "BleGattService"
        private const val ADV_NAME = "VirtualTouch"
        private const val MTU_PAYLOAD = 180 // 留余量给 ATT/L2CAP 头

        val SERVICE_UUID: UUID = UUID.fromString("0000A1F0-0000-1000-8000-00805F9B34FB")
        val CMD_CHAR_UUID: UUID = UUID.fromString("0000A1F1-0000-1000-8000-00805F9B34FB")
        val EVT_CHAR_UUID: UUID = UUID.fromString("0000A1F2-0000-1000-8000-00805F9B34FB")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805F9B34FB")

        fun isSupported(ctx: Context): Boolean {
            val bm = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return false
            val adapter = bm.adapter ?: return false
            return runCatching { adapter.bluetoothLeAdvertiser != null }.getOrDefault(false)
        }
    }
}
