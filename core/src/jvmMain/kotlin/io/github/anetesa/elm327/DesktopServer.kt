package io.github.anetesa.elm327

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.net.ServerSocket

/**
 * The emulator on a computer, without a phone: a Wi-Fi adapter on TCP port 35000 with the car named in the first
 * argument. An Android emulator reaches it at 10.0.2.2:35000. Run with `./gradlew :core:runServer --args=octavia`.
 */
fun main(args: Array<String>) = runBlocking {
    val cars = mapOf(
        "petrol" to { DemoVehicles.petrol() },
        "audi" to { AudiQ5.coldStart() },
        "octavia" to { UsedCars.octaviaRolledBack() },
        "focus" to { UsedCars.focusHonest() },
        "zeekrx" to { Zeekr.x() },
        "zeekrx-slow" to { Zeekr.x(Zeekr.F500.POSITIVE, slowBattery = true) },
        "zeekr001" to { Zeekr.soc001() },
        "monjaro" to { OwnerReportCars.monjaroHiP() },
        "voyah" to { OwnerReportCars.voyahFree() },
        "lavida" to { OwnerReportCars.eLavida() },
    )
    val name = args.firstOrNull() ?: "petrol"
    val car = cars[name] ?: error("Unknown car $name, one of ${cars.keys}")
    val port = args.getOrNull(1)?.toInt() ?: PORT
    val server = ServerSocket(port)
    println("ELM327 emulator: $name on port $port")
    while (true) {
        val socket = withContext(Dispatchers.IO) { server.accept() }
        println("Client ${socket.inetAddress}")
        val output = socket.getOutputStream()
        val stats = RequestStats()
        val session = ElmSession(
            this,
            AdapterProfiles.Genuine,
            car(),
            send = { bytes -> withContext(Dispatchers.IO) { output.write(bytes); output.flush() } },
            onEvent = {
                if (it is SessionEvent.Command) {
                    stats.record(it.target, it.command, it.reply)
                    val to = if (it.command.startsWith("AT")) "" else "[${it.target}] "
                    println("> $to${it.command}  ${it.reply.trim().replace("\r", " | ")}")
                }
            },
        )
        withContext(Dispatchers.IO) {
            val input = socket.getInputStream()
            val buffer = ByteArray(BUFFER)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                session.receive(buffer.copyOf(n))
            }
        }
        session.close()
        socket.close()
        println("Client gone. What it asked, unit by unit:")
        stats.summary().forEach { println("  $it") }
    }
}

private const val PORT = 35000
private const val BUFFER = 1024
