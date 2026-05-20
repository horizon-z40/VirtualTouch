package com.virtualtouch

import android.content.Intent
import android.os.Handler
import android.os.Looper

/**
 * 极简事件总线：用于在 [WsServerService] 与 UI 之间广播状态变化。
 */
object TapBus {
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile var listening: Boolean = false
    @Volatile var listenAddress: String? = null
    @Volatile var clientCount: Int = 0
    @Volatile var lastTap: String? = null

    // BLE
    @Volatile var bleEnabled: Boolean = false
    @Volatile var bleState: String = "OFF"
    @Volatile var bleSupported: Boolean = true
    @Volatile var bleError: String? = null

    private val listeners = mutableListOf<() -> Unit>()

    fun addListener(l: () -> Unit) {
        synchronized(listeners) { listeners.add(l) }
    }

    fun removeListener(l: () -> Unit) {
        synchronized(listeners) { listeners.remove(l) }
    }

    fun notifyChanged() {
        val snapshot = synchronized(listeners) { listeners.toList() }
        mainHandler.post { snapshot.forEach { runCatching { it() } } }
    }
}
