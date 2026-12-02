package io.github.anetesa.elm327

import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Used petrol cars whose engine, gearbox and instrument cluster each remember the mileage and answer manufacturer
 * requests on their own ids — the way a buyer's check compares them. Identifiers and scaling are facts from owners'
 * logs in OBDb; the cars and the VINs are made up.
 */
@Suppress("MagicNumber") // raw values, exactly as the units send them
object UsedCars {

    /**
     * A 2011 Skoda Octavia 1.8 TSI with a 7-speed DSG whose cluster was rolled back: the engine (22 295A) and the
     * gearbox (22 3841, 0.1 km) remember about 187 000 km, the cluster (22 2203, two bytes in steps of 10 km before
     * 2016) shows 98 000. The gearbox also gives its clutch temperatures and pressures and the oil temperature.
     */
    fun octaviaRolledBack(): Vehicle = Vehicle(
        bus = Bus.CAN,
        vin = "TMBJF73T0B9000001",
        pids = idle(),
        otherUnits = listOf(
            BatteryUnit(
                "7E0",
                "7E8",
                mapOf(
                    "22295A" to { _ -> reply("22295A", int(187_000, 3)) },
                    "22100D" to { _ -> reply("22100D", listOf(1)) },
                ),
            ),
            BatteryUnit(
                "7E1",
                "7E9",
                mapOf(
                    "223841" to { _ -> reply("223841", int(1_870_123, 4)) },
                    "22102B" to { t -> reply("22102B", listOf(warm(t, 30.0, 70.0))) },
                    "22102C" to { t -> reply("22102C", listOf(warm(t, 28.0, 62.0))) },
                    // Bar × 10 + 1: clutch 1 holds 2.5 bar at a standstill in first gear, clutch 2 is open
                    "22214C" to { _ -> reply("22214C", listOf(35)) },
                    "22214D" to { _ -> reply("22214D", listOf(10)) },
                    "222104" to { t -> reply("222104", warm(t, 25.0, 75.0).let { listOf(it, 0) }) },
                ),
            ),
            BatteryUnit("714", "77E", mapOf("222203" to { _ -> reply("222203", int(9_800, 2)) })),
        ),
    )

    /**
     * A 2015 Ford Focus 2.0 with the 6-speed automatic and an honest mileage: engine, gearbox and cluster all say
     * about 142 380 km (22 DD01). The engine counts misfires per cylinder (cylinder 2 keeps misfiring) and gives
     * the gear and the gearbox line pressure.
     */
    fun focusHonest(): Vehicle = Vehicle(
        bus = Bus.CAN,
        vin = "X9FPXXEEDPEA00001",
        pids = idle(),
        otherUnits = listOf(
            BatteryUnit(
                "7E0",
                "7E8",
                mapOf(
                    "22DD01" to { _ -> reply("22DD01", int(142_380, 3)) },
                    "22160E" to { _ -> reply("22160E", int(0, 2)) },
                    "22160F" to { t -> reply("22160F", int(3 + (t / 4).toInt(), 2)) },
                    "221610" to { _ -> reply("221610", int(0, 2)) },
                    "221611" to { _ -> reply("221611", int(1, 2)) },
                    "221616" to { t -> reply("221616", int(4 + (t / 4).toInt(), 2)) },
                    // Gear in half steps: 2 = first gear; line pressure in steps of 5 psi: 20 = 100 psi
                    "2211B3" to { _ -> reply("2211B3", listOf(2)) },
                    "2211C0" to { t -> reply("2211C0", listOf(20 + (2 * sin(t)).roundToInt())) },
                ),
            ),
            BatteryUnit("7E1", "7E9", mapOf("22DD01" to { _ -> reply("22DD01", int(142_377, 3)) })),
            BatteryUnit("726", "72E", mapOf("22DD01" to { _ -> reply("22DD01", int(142_380, 3)) })),
        ),
    )

    /** A warm engine at idle: the standard live data every scan reads first. */
    private fun idle(): Map<Int, (Double) -> List<Int>> {
        fun rpm(t: Double) = 780 + 20 * sin(t / 2)
        return mapOf(
            0x04 to { _ -> listOf(48) },
            0x05 to { t -> listOf(warm(t, 70.0, 90.0) + 40) },
            0x0C to { t -> word((rpm(t) * 4).roundToInt()) },
            0x0D to { _ -> listOf(0) },
            0x0F to { _ -> listOf(22 + 40) },
            0x11 to { _ -> listOf(36) },
            0x42 to { _ -> word(14_100) },
        )
    }

    /** A temperature from [from] approaching [to] in a few minutes. */
    private fun warm(t: Double, from: Double, to: Double) = (to - (to - from) * exp(-t / 120)).roundToInt()

    /** A positive UDS / KWP reply: service + 0x40, the echoed identifier, then the data. */
    private fun reply(request: String, data: List<Int>): List<Int> {
        val bytes = request.chunked(2).map { it.toInt(16) }
        return listOf(bytes[0] + 0x40) + bytes.drop(1) + data
    }

    /** [value] as [bytes] big-endian bytes. */
    private fun int(value: Int, bytes: Int) = (bytes - 1 downTo 0).map { value shr (it * 8) and 0xFF }
}
