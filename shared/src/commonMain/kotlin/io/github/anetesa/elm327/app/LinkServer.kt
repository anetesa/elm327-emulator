package io.github.anetesa.elm327.app

import io.github.anetesa.elm327.AdapterProfile
import io.github.anetesa.elm327.ElmSession
import kotlinx.coroutines.CoroutineScope

enum class TransportKind(val title: String) {
    CLASSIC("Bluetooth Classic (SPP)"),
    BLE("Bluetooth LE"),
    WIFI("Wi‑Fi (TCP)"),
}

sealed interface ServerStatus {
    data object Off : ServerStatus

    data class Listening(val detail: String) : ServerStatus

    data class Connected(val client: String) : ServerStatus

    data class Failed(val message: String) : ServerStatus
}

/** What a transport server needs from the app: a session per client, status and log lines. */
interface ServerHost {
    fun status(kind: TransportKind, status: ServerStatus)

    fun log(kind: TransportKind, client: String, text: String)

    /** A fresh emulated adapter for [client]; [drop] disconnects the client when the link "fails". */
    fun openSession(kind: TransportKind, client: String, send: suspend (ByteArray) -> Unit, drop: () -> Unit): ElmSession
}

/** A transport the emulated adapter is reachable through. */
interface LinkServer {
    val kind: TransportKind

    fun start(scope: CoroutineScope, host: ServerHost)

    fun stop()
}

/** What differs between Android and iOS: the Bluetooth stacks, the network addresses, sharing, the clock. */
interface Platform {
    /** The transports this phone can offer: iOS has no Bluetooth Classic serial port for apps. */
    val transports: List<TransportKind>

    /** A server for [kind]; null with the reason in [failed] when it cannot run (Bluetooth off). */
    fun server(kind: TransportKind, profile: AdapterProfile, failed: (String) -> Unit): LinkServer?

    /** The name scanner apps see; null when the phone does not tell it. */
    fun bluetoothName(): String?

    /** Android can rename the phone's Bluetooth; on iOS the BLE server advertises the adapter's own name. */
    val canRenameBluetooth: Boolean

    fun renameBluetooth(name: String)

    /** IPv4 addresses of this phone with their interfaces, «192.168.43.1 (wlan0)». */
    fun addresses(): List<String>

    fun share(text: String)

    /** The time of day for the log, «14:03:27.512». */
    fun clock(): String

    /** A log line for the computer: logcat on Android, the Xcode console on iOS. */
    fun trace(text: String)
}

/**
 * Serves one client of a stream transport (RFCOMM, TCP) until it disconnects: reads its bytes
 * into the session and writes the session's replies back. [read] returns -1 at the end of the stream.
 */
internal suspend fun serveStream(
    kind: TransportKind,
    client: String,
    host: ServerHost,
    read: suspend (ByteArray) -> Int,
    write: suspend (ByteArray) -> Unit,
    close: () -> Unit,
) {
    host.status(kind, ServerStatus.Connected(client))
    host.log(kind, client, "connected")
    val session = host.openSession(
        kind,
        client,
        send = { bytes ->
            try {
                write(bytes)
            } catch (_: Exception) {
                close()
            }
        },
        drop = close,
    )
    try {
        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            val count = read(buffer)
            if (count < 0) break
            if (count > 0) session.receive(buffer.copyOf(count))
        }
    } catch (_: Exception) {
        // The client went away or the server was stopped
    } finally {
        session.close()
        close()
        host.log(kind, client, "disconnected")
    }
}

private const val BUFFER_SIZE = 1024
