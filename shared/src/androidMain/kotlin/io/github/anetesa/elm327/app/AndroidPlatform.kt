package io.github.anetesa.elm327.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.anetesa.elm327.AdapterProfile
import java.net.Inet4Address
import java.net.NetworkInterface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Android: Bluetooth Classic, BLE and Wi‑Fi; the phone's Bluetooth name can be changed to one scanners look for. */
@SuppressLint("MissingPermission") // the activity asks for the Bluetooth permissions before starting
class AndroidPlatform(private val context: Context) : Platform {
    private val bluetooth = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val time = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT)

    override val transports = TransportKind.entries

    override fun server(kind: TransportKind, profile: AdapterProfile, failed: (String) -> Unit): LinkServer? {
        if (kind == TransportKind.WIFI) return TcpServer()
        val manager = bluetooth
        val adapter = manager?.adapter
        if (adapter == null || !adapter.isEnabled) {
            failed("Bluetooth is off")
            return null
        }
        return if (kind == TransportKind.CLASSIC) ClassicServer(adapter) else BleServer(context, manager)
    }

    override fun bluetoothName(): String? = bluetooth?.adapter?.name

    override val canRenameBluetooth = true

    override fun renameBluetooth(name: String) {
        bluetooth?.adapter?.setName(name)
    }

    override fun addresses(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { nic -> nic.inetAddresses.toList().filterIsInstance<Inet4Address>().map { "${it.hostAddress} (${nic.name})" } }
    }.getOrDefault(emptyList())

    override fun share(text: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        context.startActivity(Intent.createChooser(send, "Share log").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun clock(): String = synchronized(time) { time.format(Date()) }

    override fun trace(text: String) {
        Log.i(LOG_TAG, text)
    }

    private companion object {
        const val LOG_TAG = "ElmEmulator"
    }
}
