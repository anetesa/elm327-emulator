package io.github.anetesa.elm327.app

import io.github.anetesa.elm327.ElmSession
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import platform.CoreBluetooth.CBATTErrorSuccess
import platform.CoreBluetooth.CBATTRequest
import platform.CoreBluetooth.CBAdvertisementDataLocalNameKey
import platform.CoreBluetooth.CBAdvertisementDataServiceUUIDsKey
import platform.CoreBluetooth.CBAttributePermissionsReadable
import platform.CoreBluetooth.CBAttributePermissionsWriteable
import platform.CoreBluetooth.CBCentral
import platform.CoreBluetooth.CBCharacteristic
import platform.CoreBluetooth.CBCharacteristicPropertyNotify
import platform.CoreBluetooth.CBCharacteristicPropertyRead
import platform.CoreBluetooth.CBCharacteristicPropertyWrite
import platform.CoreBluetooth.CBCharacteristicPropertyWriteWithoutResponse
import platform.CoreBluetooth.CBManagerStatePoweredOn
import platform.CoreBluetooth.CBManagerStateUnauthorized
import platform.CoreBluetooth.CBMutableCharacteristic
import platform.CoreBluetooth.CBMutableService
import platform.CoreBluetooth.CBPeripheralManager
import platform.CoreBluetooth.CBPeripheralManagerDelegateProtocol
import platform.CoreBluetooth.CBService
import platform.CoreBluetooth.CBUUID
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.create
import platform.darwin.NSObject
import platform.posix.memcpy

/**
 * A Bluetooth LE adapter as the popular ones look (Vgate iCar Pro, Veepeak BLE and their clones), from an iPhone:
 * service FFF0 with a notify characteristic FFF1 for replies and a write characteristic FFF2 for commands.
 * iOS tells a peripheral nothing about connections, so a client counts as connected once it subscribes to FFF1.
 * Replies go out as notifications of at most the central's maximum update length, one after another.
 */
class BleServer(name: String) : LinkServer {
    override val kind = TransportKind.BLE
    private val peripheral = Peripheral(name)

    override fun start(scope: CoroutineScope, host: ServerHost) = peripheral.start(host)

    override fun stop() = peripheral.stop()
}

/** The CoreBluetooth side of [BleServer]: a Kotlin class cannot be an NSObject and a LinkServer at once. */
@OptIn(ExperimentalForeignApi::class)
private class Peripheral(private val name: String) : NSObject(), CBPeripheralManagerDelegateProtocol {
    private val kind = TransportKind.BLE

    private var manager: CBPeripheralManager? = null
    private var host: ServerHost? = null
    private val clients = mutableMapOf<String, Client>()

    private val notify = CBMutableCharacteristic(
        type = NOTIFY_UUID,
        properties = CBCharacteristicPropertyNotify or CBCharacteristicPropertyRead,
        value = null,
        permissions = CBAttributePermissionsReadable,
    )
    private val write = CBMutableCharacteristic(
        type = WRITE_UUID,
        properties = CBCharacteristicPropertyWrite or CBCharacteristicPropertyWriteWithoutResponse,
        value = null,
        permissions = CBAttributePermissionsWriteable,
    )

    private class Client(val central: CBCentral) {
        /** The transmit queue had room again: the waiting notification may go. */
        val ready = Channel<Unit>(Channel.CONFLATED)
        var session: ElmSession? = null
    }

    fun start(host: ServerHost) {
        this.host = host
        // The delegate is called on the main queue, as the rest of the app
        manager = CBPeripheralManager(delegate = this, queue = null)
    }

    fun stop() {
        manager?.let {
            it.stopAdvertising()
            it.removeAllServices()
            it.delegate = null
        }
        clients.values.forEach { it.session?.close() }
        clients.clear()
        manager = null
        host = null
    }

    override fun peripheralManagerDidUpdateState(peripheral: CBPeripheralManager) {
        val host = host ?: return
        when (peripheral.state) {
            CBManagerStatePoweredOn -> {
                // Advertising starts once the service is registered (didAddService)
                peripheral.addService(
                    CBMutableService(type = SERVICE_UUID, primary = true).apply { setCharacteristics(listOf(notify, write)) },
                )
            }
            CBManagerStateUnauthorized -> host.status(kind, ServerStatus.Failed("Bluetooth permission denied"))
            else -> host.status(kind, ServerStatus.Failed("Bluetooth is off"))
        }
    }

    override fun peripheralManager(peripheral: CBPeripheralManager, didAddService: CBService, error: NSError?) {
        if (error != null) {
            host?.status(kind, ServerStatus.Failed("cannot add the service: ${error.localizedDescription}"))
            return
        }
        peripheral.startAdvertising(
            mapOf(
                CBAdvertisementDataServiceUUIDsKey to listOf(SERVICE_UUID),
                CBAdvertisementDataLocalNameKey to name,
            ),
        )
    }

    override fun peripheralManagerDidStartAdvertising(peripheral: CBPeripheralManager, error: NSError?) {
        val status = if (error == null) listening() else ServerStatus.Failed("cannot advertise: ${error.localizedDescription}")
        host?.status(kind, status)
    }

    @ObjCSignatureOverride
    override fun peripheralManager(peripheral: CBPeripheralManager, central: CBCentral, didSubscribeToCharacteristic: CBCharacteristic) {
        val host = host ?: return
        val id = central.identifier.UUIDString
        if (clients.containsKey(id)) return
        val client = Client(central)
        clients[id] = client
        val label = id.take(8)
        // iOS cannot drop a central: an unstable link just stops answering, as a dead adapter does
        client.session = host.openSession(kind, label, send = { send(client, it) }, drop = { clients.remove(id)?.session?.close() })
        host.status(kind, ServerStatus.Connected(label))
        host.log(kind, label, "connected")
    }

    @ObjCSignatureOverride
    override fun peripheralManager(peripheral: CBPeripheralManager, central: CBCentral, didUnsubscribeFromCharacteristic: CBCharacteristic) {
        val id = central.identifier.UUIDString
        clients.remove(id)?.session?.close()
        host?.log(kind, id.take(8), "disconnected")
        if (clients.isEmpty()) host?.status(kind, listening())
    }

    override fun peripheralManager(peripheral: CBPeripheralManager, didReceiveWriteRequests: List<*>) {
        val requests = didReceiveWriteRequests.filterIsInstance<CBATTRequest>()
        for (request in requests) {
            if (request.characteristic.UUID != WRITE_UUID) continue
            val bytes = request.value?.toByteArray() ?: continue
            clients[request.central.identifier.UUIDString]?.session?.receive(bytes)
        }
        // One response for the whole batch, as CoreBluetooth asks
        requests.firstOrNull()?.let { peripheral.respondToRequest(it, CBATTErrorSuccess) }
    }

    override fun peripheralManager(peripheral: CBPeripheralManager, didReceiveReadRequest: CBATTRequest) {
        didReceiveReadRequest.value = NSData()
        peripheral.respondToRequest(didReceiveReadRequest, CBATTErrorSuccess)
    }

    override fun peripheralManagerIsReadyToUpdateSubscribers(peripheral: CBPeripheralManager) {
        clients.values.forEach { it.ready.trySend(Unit) }
    }

    /** Sends a reply as notifications; when the transmit queue is full, waits until it has room. */
    private suspend fun send(client: Client, bytes: ByteArray) {
        val size = client.central.maximumUpdateValueLength.toInt().coerceAtLeast(MIN_CHUNK)
        for (chunk in bytes.asList().chunked(size)) {
            val value = chunk.toByteArray().toNSData()
            while (true) {
                val manager = manager ?: return
                while (client.ready.tryReceive().isSuccess) Unit
                if (manager.updateValue(value, forCharacteristic = notify, onSubscribedCentrals = listOf(client.central))) break
                withTimeoutOrNull(NOTIFY_TIMEOUT_MS) { client.ready.receive() } ?: return
            }
        }
    }

    private fun listening() = ServerStatus.Listening("advertising as \"$name\"")
}

// Top level: a subclass of NSObject cannot keep fields in its companion
private val SERVICE_UUID: CBUUID = CBUUID.UUIDWithString("FFF0")
private val NOTIFY_UUID: CBUUID = CBUUID.UUIDWithString("FFF1")
private val WRITE_UUID: CBUUID = CBUUID.UUIDWithString("FFF2")

/** 23-byte ATT MTU less the 3-byte header. */
private const val MIN_CHUNK = 20
private const val NOTIFY_TIMEOUT_MS = 1000L

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    val bytes = ByteArray(size)
    if (size > 0) bytes.usePinned { memcpy(it.addressOf(0), this.bytes, length) }
    return bytes
}

@OptIn(ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)
private fun ByteArray.toNSData(): NSData =
    if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.toULong()) }
