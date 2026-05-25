package com.virtualtouch

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import org.java_websocket.WebSocket
import org.java_websocket.handshake.ClientHandshake
import org.java_websocket.server.WebSocketServer
import org.json.JSONObject
import java.net.InetSocketAddress

/**
 * 常驻前台服务，运行一个 WebSocket Server，端口 [PORT]。
 * 收到 tap 指令后调用 [TapAccessibilityService] 在屏幕上完成点击。
 */
class WsServerService : Service() {

    private var server: InternalServer? = null
    private var ble: BleGattService? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundCompat()
        startServer()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_BLE_START -> startBle()
            ACTION_BLE_STOP -> stopBle()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        Log.i(TAG, "service destroying")
        try { server?.stop(1000) } catch (_: Throwable) {}
        server = null
        stopBle()
        TapBus.listening = false
        TapBus.listenAddress = null
        TapBus.clientCount = 0
        TapBus.notifyChanged()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startBle() {
        if (ble != null) return
        if (!BleGattService.isSupported(this)) {
            TapBus.bleSupported = false
            TapBus.bleEnabled = false
            TapBus.bleState = "UNSUPPORTED"
            TapBus.notifyChanged()
            return
        }
        val svc = BleGattService(this)
        val ok = svc.start()
        if (!ok) {
            TapBus.bleEnabled = false
            TapBus.bleState = svc.state.name
            TapBus.bleError = svc.lastError
            TapBus.notifyChanged()
            return
        }
        ble = svc
        TapBus.bleEnabled = true
        TapBus.bleState = svc.state.name
        TapBus.bleError = svc.lastError
        TapBus.notifyChanged()
    }

    private fun stopBle() {
        ble?.stop()
        ble = null
        TapBus.bleEnabled = false
        TapBus.bleState = "OFF"
        TapBus.notifyChanged()
    }

    private fun startServer() {
        val ip = NetUtils.getLocalIpv4(this) ?: "0.0.0.0"
        val srv = InternalServer(InetSocketAddress(PORT))
        srv.isReuseAddr = true
        srv.start()
        server = srv
        TapBus.listening = true
        TapBus.listenAddress = "ws://$ip:$PORT"
        TapBus.notifyChanged()
        Log.i(TAG, "WebSocket Server started at ${TapBus.listenAddress}")
    }

    // ---------- Foreground ----------
    private fun startForegroundCompat() {
        val channelId = "vt_ws"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(channelId) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(channelId, "VirtualTouch", NotificationManager.IMPORTANCE_LOW)
                )
            }
        }
        val pi = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification: Notification = Notification.Builder(this, channelId)
            .setContentTitle("VirtualTouch")
            .setContentText("Listening on port $PORT")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    // ---------- WebSocket Server ----------
    private inner class InternalServer(addr: InetSocketAddress) : WebSocketServer(addr) {

        private val mainHandler = Handler(Looper.getMainLooper())

        override fun onOpen(conn: WebSocket, handshake: ClientHandshake?) {
            TapBus.clientCount = connections.size
            TapBus.notifyChanged()
            Log.i(TAG, "client connected: ${conn.remoteSocketAddress}")
            // hello
            val metrics = resources.displayMetrics
            val hello = JSONObject()
                .put("type", "hello")
                .put("device", Build.MANUFACTURER + " " + Build.MODEL)
                .put("version", 1)
                .put(
                    "screen", JSONObject()
                        .put("w", metrics.widthPixels)
                        .put("h", metrics.heightPixels)
                )
            runCatching { conn.send(hello.toString()) }
        }

        override fun onClose(conn: WebSocket, code: Int, reason: String?, remote: Boolean) {
            TapBus.clientCount = connections.size
            TapBus.notifyChanged()
            Log.i(TAG, "client closed: $code $reason")
        }

        override fun onError(conn: WebSocket?, ex: Exception) {
            Log.e(TAG, "ws error", ex)
        }

        override fun onStart() {
            Log.i(TAG, "ws server onStart")
        }

        override fun onMessage(conn: WebSocket, message: String) {
            val obj = try {
                JSONObject(message)
            } catch (t: Throwable) {
                conn.sendAck(null, false, "BAD_REQUEST"); return
            }

            val id = obj.optString("id", null)
            when (obj.optString("type")) {
                "ping" -> {
                    conn.send(JSONObject().put("type", "pong").put("id", id).toString())
                }
                "tap" -> handleTap(conn, obj, id, longPress = false)
                "long_press" -> handleTap(conn, obj, id, longPress = true)
                else -> conn.sendAck(id, false, "BAD_REQUEST")
            }
        }

        private fun handleTap(conn: WebSocket, obj: JSONObject, id: String?, longPress: Boolean) {
            val svc = TapAccessibilityService.instance
            if (svc == null) {
                conn.sendAck(id, false, "ACCESSIBILITY_NOT_ENABLED"); return
            }
            val x = obj.optDouble("x", -1.0).toFloat()
            val y = obj.optDouble("y", -1.0).toFloat()
            val metrics = resources.displayMetrics
            if (x < 0 || y < 0 || x > metrics.widthPixels || y > metrics.heightPixels) {
                conn.sendAck(id, false, "INVALID_COORDINATE"); return
            }
            val duration = if (longPress) {
                obj.optLong("duration", 600L)
            } else {
                TapAccessibilityService.DEFAULT_TAP_DURATION_MS
            }
            mainHandler.post {
                val ok = svc.tap(x, y, duration)
                TapBus.lastTap = "(${x.toInt()}, ${y.toInt()}) ${if (ok) "OK" else "FAIL"}"
                TapBus.notifyChanged()
                conn.sendAck(id, ok, if (ok) null else "INTERNAL_ERROR")
            }
        }

        private fun WebSocket.sendAck(id: String?, ok: Boolean, error: String?) {
            val json = JSONObject().put("type", "ack").put("ok", ok)
            if (id != null) json.put("id", id)
            if (error != null) json.put("error", error)
            runCatching { send(json.toString()) }
        }
    }

    companion object {
        private const val TAG = "WsServerService"
        private const val NOTIF_ID = 1001
        const val PORT = 8765

        const val ACTION_BLE_START = "com.virtualtouch.action.BLE_START"
        const val ACTION_BLE_STOP = "com.virtualtouch.action.BLE_STOP"

        fun start(ctx: Context) {
            val intent = Intent(ctx, WsServerService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(intent)
            } else {
                ctx.startService(intent)
            }
        }

        fun startBle(ctx: Context) {
            val intent = Intent(ctx, WsServerService::class.java).setAction(ACTION_BLE_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(intent)
            } else {
                ctx.startService(intent)
            }
        }

        fun stopBle(ctx: Context) {
            val intent = Intent(ctx, WsServerService::class.java).setAction(ACTION_BLE_STOP)
            ctx.startService(intent)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, WsServerService::class.java))
        }
    }
}
