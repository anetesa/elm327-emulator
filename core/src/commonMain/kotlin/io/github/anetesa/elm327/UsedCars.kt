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
        pids = idle(longTermTrim = 3.1),
        ecuName = "ECM\u0000-EngineControl",
        calibrations = listOf("06J906027FG 3341" to 0x7A31C0E2L),
        inUseRatios = listOf(2210, 8740, 1987, 2210, 0, 0, 2034, 2210, 0, 0, 1740, 2210, 0, 0, 260, 290, 2011, 2210, 0, 0),
        monitorTests = misfireTests(listOf(0, 0, 0, 0)),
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
        pids = idle(longTermTrim = 1.6),
        ecuName = "ECM\u0000-EngineControl",
        calibrations = listOf("FV6A-14C204-AFB" to 0x1C44E0A9L),
        inUseRatios = listOf(1830, 6120, 1702, 1830, 0, 0, 1755, 1830, 0, 0, 1640, 1830, 0, 0, 210, 240, 1688, 1830, 0, 0),
        // The engine unit counts misfires in cylinder 2 and has set P0302 for them
        stored = listOf(0x0302),
        pending = listOf(0x0302),
        monitorTests = misfireTests(listOf(0, 9, 0, 1)),
        freezeCode = 0x0302,
        freezePids = mapOf(
            0x04 to listOf(54),
            0x05 to listOf(86 + 40),
            0x0C to word(1450 * 4),
            0x0D to listOf(38),
            0x06 to listOf(trim(4.7)),
            0x07 to listOf(trim(1.6)),
            0x11 to listOf(41),
        ),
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

    /** A warm petrol engine at idle: the standard live data a scan reads, with a slightly lean long-term trim. */
    private fun idle(longTermTrim: Double): Map<Int, (Double) -> List<Int>> {
        fun rpm(t: Double) = 780 + 20 * sin(t / 2)
        return mapOf(
            0x04 to { t -> listOf((19 + 2 * sin(t / 3)).roundToInt() * 255 / 100) },
            0x05 to { t -> listOf(warm(t, 70.0, 90.0) + 40) },
            0x06 to { t -> listOf(trim(2 * sin(t))) },
            0x07 to { _ -> listOf(trim(longTermTrim)) },
            0x0B to { _ -> listOf(31) },
            0x0C to { t -> word((rpm(t) * 4).roundToInt()) },
            0x0D to { _ -> listOf(0) },
            0x0E to { t -> listOf(((8 + 2 * sin(t)) + 64).times(2).roundToInt()) },
            0x0F to { _ -> listOf(22 + 40) },
            0x10 to { t -> word((rpm(t) / 260 * 100).roundToInt()) },
            0x11 to { _ -> listOf(36) },
            0x1F to { t -> word(t.roundToInt()) },
            0x21 to { _ -> word(0) },
            0x2F to { _ -> listOf(46 * 255 / 100) },
            0x30 to { _ -> listOf(255) },
            0x31 to { _ -> word(18_400) },
            0x33 to { _ -> listOf(100) },
            0x42 to { _ -> word(14_100) },
            0x46 to { _ -> listOf(6 + 40) },
            0x4E to { _ -> word(21_300) },
            0x5C to { t -> listOf(warm(t, 60.0, 95.0) + 40) },
        )
    }

    private fun trim(percent: Double) = (128 + percent * 128 / 100).roundToInt()

    /** Mode 06 misfire counters per cylinder: this drive (0C) and the average of the last ten (0B). */
    private fun misfireTests(perCylinder: List<Int>): Map<Int, List<MonitorTest>> {
        fun counts(current: Int, average: Int) = listOf(
            MonitorTest(0x0B, 0x24, 0, 0xFFFF) { average },
            MonitorTest(0x0C, 0x24, 0, 0xFFFF) { current },
        )
        return mapOf(0xA1 to counts(perCylinder.sum(), perCylinder.sum() / 2)) +
            perCylinder.mapIndexed { i, n -> 0xA2 + i to counts(n, n / 2) }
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
