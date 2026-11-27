package io.github.anetesa.elm327.app

import io.ktor.network.selector.SelectorManager
import io.ktor.network.sockets.ServerSocket
import io.ktor.network.sockets.Socket
import io.ktor.network.sockets.aSocket
import io.ktor.network.sockets.openReadChannel
import io.ktor.network.sockets.openWriteChannel
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Wi‑Fi adapters are TCP servers, usually at 192.168.0.10:35000. Here the phone listens on every
 * network it is on — its own hotspot included — and the app shows the addresses to type in.
 * The same code serves on Android and iOS (Ktor sockets).
 */
class TcpServer(private val port: Int = DEFAULT_PORT) : LinkServer {
    override val kind = TransportKind.WIFI
    private var selector: SelectorManager? = null
    private var server: ServerSocket? = null
    private var job: Job? = null
    private var running = false

    override fun start(scope: CoroutineScope, host: ServerHost) {
        running = true
        job = scope.launch(Dispatchers.IO) {
            val selector = SelectorManager(Dispatchers.IO).also { selector = it }
            try {
                val socket = aSocket(selector).tcp().bind("0.0.0.0", port) { reuseAddress = true }
                server = socket
                host.status(kind, ServerStatus.Listening("port $port"))
                while (isActive) {
                    val client = socket.accept()
                    launch { serve(client, host) }
                }
            } catch (e: Exception) {
                if (running) host.status(kind, ServerStatus.Failed(e.message ?: "cannot listen on port $port"))
            }
        }
    }

    private suspend fun serve(client: Socket, host: ServerHost) {
        val input = client.openReadChannel()
        val output = client.openWriteChannel(autoFlush = true)
        val name = client.remoteAddress.toString().removePrefix("/")
        serveStream(
            kind,
            name,
            host,
            read = { buffer -> input.readAvailable(buffer, 0, buffer.size) },
            write = { bytes ->
                output.writeFully(bytes)
                output.flush()
            },
            close = {
                client.close()
                if (running) host.status(kind, ServerStatus.Listening("port $port"))
            },
        )
    }

    override fun stop() {
        running = false
        runCatching { server?.close() }
        job?.cancel()
        runCatching { selector?.close() }
        server = null
        job = null
        selector = null
    }

    companion object {
        const val DEFAULT_PORT = 35000
    }
}
