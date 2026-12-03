package io.github.anetesa.elm327.app

import io.github.anetesa.elm327.AdapterProfile
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.popoverPresentationController
import platform.darwin.freeifaddrs
import platform.darwin.getifaddrs
import platform.darwin.ifaddrs
import platform.darwin.inet_ntop
import platform.posix.AF_INET
import platform.posix.INET_ADDRSTRLEN
import platform.posix.sockaddr_in

/**
 * iOS: Bluetooth LE and Wi‑Fi. Apps have no Bluetooth Classic serial port on iOS (only MFi accessories do), and
 * the phone's name cannot be changed, so the BLE server advertises the adapter's own name instead.
 */
class IosPlatform : Platform {
    private val time = NSDateFormatter().apply {
        dateFormat = "HH:mm:ss.SSS"
        locale = NSLocale(localeIdentifier = "en_US_POSIX")
    }

    override val transports = listOf(TransportKind.BLE, TransportKind.WIFI)

    override fun server(kind: TransportKind, profile: AdapterProfile, failed: (String) -> Unit): LinkServer? = when (kind) {
        TransportKind.WIFI -> TcpServer()
        TransportKind.BLE -> BleServer(profile.bluetoothName)
        TransportKind.CLASSIC -> {
            failed("not available on iOS")
            null
        }
    }

    override fun bluetoothName(): String? = null

    override val canRenameBluetooth = false

    override fun renameBluetooth(name: String) = Unit

    @OptIn(ExperimentalForeignApi::class)
    override fun addresses(): List<String> = memScoped {
        val list = alloc<CPointerVar<ifaddrs>>()
        if (getifaddrs(list.ptr) != 0) return emptyList()
        val found = mutableListOf<String>()
        var item = list.value
        while (item != null) {
            val entry = item.pointed
            val address = entry.ifa_addr
            val name = entry.ifa_name?.toKString().orEmpty()
            if (address != null && address.pointed.sa_family.toInt() == AF_INET && name != "lo0") {
                val text = allocArray<ByteVar>(INET_ADDRSTRLEN)
                inet_ntop(AF_INET, address.reinterpret<sockaddr_in>().pointed.sin_addr.ptr, text, INET_ADDRSTRLEN.toUInt())
                found += "${text.toKString()} ($name)"
            }
            item = entry.ifa_next
        }
        freeifaddrs(list.value)
        found
    }

    override fun share(text: String) {
        @Suppress("DEPRECATION")
        val root = UIApplication.sharedApplication.keyWindow?.rootViewController ?: return
        val sheet = UIActivityViewController(activityItems = listOf(text), applicationActivities = null)
        // On iPad the sheet is a popover and needs an anchor
        sheet.popoverPresentationController?.sourceView = root.view
        root.presentViewController(sheet, animated = true, completion = null)
    }

    override fun clock(): String = time.stringFromDate(NSDate())

    override fun trace(text: String) = println("ElmEmulator $text")
}
