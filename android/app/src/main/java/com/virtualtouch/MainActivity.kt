package com.virtualtouch

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.virtualtouch.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private val listener: () -> Unit = { refreshUi() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        binding.btnStart.setOnClickListener { WsServerService.start(this) }
        binding.btnStop.setOnClickListener { WsServerService.stop(this) }

        binding.btnBleStart.setOnClickListener {
            if (ensureBlePermissions()) WsServerService.startBle(this)
        }
        binding.btnBleStop.setOnClickListener { WsServerService.stopBle(this) }
        binding.btnLocalTap.setOnClickListener { performLocalTap() }

        // 初始能力检测
        TapBus.bleSupported = BleGattService.isSupported(this)
        seedDefaultTapCoordinates()

        ensureNotificationPermission()
        WsServerService.start(this)
    }

    override fun onResume() {
        super.onResume()
        TapBus.addListener(listener)
        refreshUi()
    }

    override fun onPause() {
        TapBus.removeListener(listener)
        super.onPause()
    }

    private fun refreshUi() {
        binding.tvAccessibility.text =
            if (TapAccessibilityService.isEnabled())
                getString(R.string.accessibility_on)
            else
                getString(R.string.accessibility_off)

        binding.tvServer.text =
            if (TapBus.listening) (TapBus.listenAddress ?: "starting…")
            else getString(R.string.server_stopped)

        binding.tvClients.text = getString(R.string.clients_count, TapBus.clientCount)
        binding.tvLastTap.text = TapBus.lastTap ?: "-"
        binding.tvScreenSize.text = getString(
            R.string.screen_size,
            resources.displayMetrics.widthPixels,
            resources.displayMetrics.heightPixels
        )

        val bleText = when {
            !TapBus.bleSupported -> getString(R.string.ble_unsupported)
            TapBus.bleError != null && TapBus.bleState == "ERROR" -> "ERROR: ${TapBus.bleError}"
            else -> TapBus.bleState
        }
        binding.tvBle.text = bleText
    }

    private fun seedDefaultTapCoordinates() {
        val metrics = resources.displayMetrics
        if (binding.inputTapX.text.isNullOrBlank()) {
            binding.inputTapX.setText((metrics.widthPixels / 2).toString())
        }
        if (binding.inputTapY.text.isNullOrBlank()) {
            binding.inputTapY.setText((metrics.heightPixels / 2).toString())
        }
    }

    private fun performLocalTap() {
        val svc = TapAccessibilityService.instance
        if (svc == null) {
            showLocalTapError(getString(R.string.local_tap_accessibility_required))
            return
        }

        val x = binding.inputTapX.text?.toString()?.trim()?.toFloatOrNull()
        val y = binding.inputTapY.text?.toString()?.trim()?.toFloatOrNull()
        if (x == null || y == null) {
            showLocalTapError(getString(R.string.local_tap_invalid_number))
            return
        }

        val metrics = resources.displayMetrics
        if (x < 0f || y < 0f || x > metrics.widthPixels || y > metrics.heightPixels) {
            showLocalTapError(
                getString(R.string.local_tap_out_of_bounds, metrics.widthPixels, metrics.heightPixels)
            )
            return
        }

        val ok = svc.tap(x, y)
        val result = getString(
            if (ok) R.string.local_tap_success else R.string.local_tap_failed,
            x.toInt(),
            y.toInt()
        )
        binding.tvLocalTapResult.text = result
        TapBus.lastTap = "(${x.toInt()}, ${y.toInt()}) ${if (ok) "OK" else "FAIL"} (LOCAL)"
        TapBus.notifyChanged()
    }

    private fun showLocalTapError(message: String) {
        binding.tvLocalTapResult.text = message
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this, Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001
                )
            }
        }
    }

    /** 检查并请求 BLE 运行时权限（Android 12+），返回是否当前已具备。 */
    private fun ensureBlePermissions(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val perms = arrayOf(
            Manifest.permission.BLUETOOTH_ADVERTISE,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN
        )
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        return if (missing.isEmpty()) true
        else {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), REQ_BLE_PERMS)
            false
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_BLE_PERMS && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
            WsServerService.startBle(this)
        }
    }

    companion object {
        private const val REQ_BLE_PERMS = 2001
    }
}
