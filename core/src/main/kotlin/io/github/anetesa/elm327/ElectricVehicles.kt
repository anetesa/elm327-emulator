package io.github.anetesa.elm327

import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Electric cars whose battery is read through its management unit. Byte layouts follow the open OVMS
 * project (vehicle_nissanleaf, vehicle_kianiroev, vehicle_hyundai_ioniq5; MIT) and community PID lists
 * for VW MEB; the values are made up but plausible for a used car, with one weaker cell in each pack.
 */
@Suppress("MagicNumber") // raw bytes, laid out as the battery units send them
object ElectricVehicles {

    /** What the battery looks like; voltages in V, temperatures in °C. */
    class Pack(
        val stateOfCharge: Double,
        val stateOfHealth: Double,
        val cells: Int,
        val cellVolts: Double,
        val weakCell: Int,
        val weakCellVolts: Double,
        val temperatures: List<Int>,
    ) {
        fun cell(i: Int, t: Double) = if (i == weakCell) weakCellVolts else cellVolts + 0.002 * sin(i + t / 30)
        val packVolts get() = cellVolts * cells
    }

    // --- Nissan Leaf: LBC 79B → 7BB, KWP groups 21 01 (pack), 02 (cells), 04 (temperatures), 61 (SOH, ZE1)

    /** Nissan Leaf 30 kWh (AZE0, 2016): no OBD at all; SOH only as an estimate from Ah (80 Ah when new). */
    fun leaf2016() = leaf(
        vin = "SJNFAAZE0U6000000",
        pack = Pack(62.5, 89.5, 96, 3.94, 37, 3.902, listOf(14, 15, 15, 14)),
        newAh = 80.0,
        ze1 = false,
    )

    /** Nissan Leaf 40 kWh (ZE1, 2019): reports its SOH itself in group 61. */
    fun leaf2019() = leaf(
        vin = "SJNFAAZE1U0000000",
        pack = Pack(80.4, 93.0, 96, 4.02, 61, 3.991, listOf(18, 19, 19, 18)),
        newAh = 115.0,
        ze1 = true,
    )

    private fun leaf(vin: String, pack: Pack, newAh: Double, ze1: Boolean): Vehicle {
        fun group1(): List<Int> {
            val r = MutableList(if (ze1) 51 else 41) { 0xFF }
            put(r, 18, 2, (pack.packVolts * 100).roundToInt())
            put(r, 20, 2, 12_600) // 12 V battery, mV
            val ah = newAh * pack.stateOfHealth / 100
            if (ze1) {
                put(r, 28, 2, (pack.stateOfHealth * 102.4).roundToInt())
                put(r, 31, 3, (pack.stateOfCharge * 10_000).roundToInt())
                put(r, 35, 3, (ah * 10_000).roundToInt())
            } else {
                put(r, 26, 2, (pack.stateOfHealth * 100).roundToInt())
                put(r, 29, 3, (pack.stateOfCharge * 10_000).roundToInt())
                put(r, 33, 3, (ah * 10_000).roundToInt())
            }
            return listOf(0x61, 0x01) + r
        }
        val temperatures = pack.temperatures.flatMap { listOf(0x02, 0x50, it) }.toMutableList().apply {
            this[8] = 0xFF // the third sensor is absent on these packs
            addAll(listOf(pack.temperatures.first(), 0x00))
        }
        return Vehicle(
            bus = Bus.CAN,
            vin = vin,
            pids = emptyMap(),
            answersObd = false,
            battery = BatteryUnit(
                requestId = "79B",
                responseId = "7BB",
                answers = mapOf<String, (Double) -> List<Int>>(
                    "2101" to { _ -> group1() },
                    "2102" to { t ->
                        listOf(0x61, 0x02) + (0 until pack.cells).flatMap { word((pack.cell(it, t) * 1000).roundToInt()) } +
                            word((pack.packVolts * 100).roundToInt()) + word((pack.packVolts * 100).roundToInt())
                    },
                    "2104" to { _ -> listOf(0x61, 0x04) + temperatures },
                ) + if (ze1) mapOf<String, (Double) -> List<Int>>("2161" to { _ -> listOf(0x61, 0x61, 0x00, 0x00) + word((pack.stateOfHealth * 100).roundToInt()) }) else emptyMap(),
            ),
            // The charger unit knows the VIN (KWP 21 81): 17 ASCII characters and two zeros, as OVMS reads it
            otherUnits = listOf(
                BatteryUnit(
                    requestId = "797",
                    responseId = "79A",
                    answers = mapOf<String, (Double) -> List<Int>>("2181" to { _ -> listOf(0x61, 0x81) + vin.map { it.code } + listOf(0, 0) }),
                ),
            ),
        )
    }

    // --- Hyundai / Kia: BMS 7E4 → 7EC, UDS 22 01 01 (pack), 05 (SOH), 02–04 and 0A–0C (32 cells each)

    /** Hyundai Kona Electric 64 kWh (2020): answers OBD (fuel type "electric"), 98 cells. */
    fun konaElectric() = hyundaiKia(
        vin = "KMHK581G0LU000000",
        pack = Pack(71.0, 94.2, 98, 3.92, 50, 3.88, listOf(21, 22, 22, 21)),
        cellPages = listOf("02", "03", "04"),
        lifetime = Lifetime(9_234.5, 8_987.1, 1_520),
    )

    /** Hyundai Ioniq 5 77 kWh (2022, E-GMP): 192 cells on six pages. */
    fun ioniq5() = hyundaiKia(
        vin = "KMHKN81EFNU000000",
        pack = Pack(55.0, 97.1, 192, 3.81, 140, 3.78, listOf(24, 25, 25, 24)),
        cellPages = listOf("02", "03", "04", "0A", "0B", "0C"),
        lifetime = Lifetime(5_870.3, 5_702.8, 960),
    )

    /** What the battery has been through: energy in and out over its life, hours in operation. */
    class Lifetime(val chargedKwh: Double, val dischargedKwh: Double, val hours: Int)

    private fun hyundaiKia(vin: String, pack: Pack, cellPages: List<String>, lifetime: Lifetime): Vehicle {
        fun main(t: Double): List<Int> {
            val d = MutableList(54) { 0 }
            d[4] = (pack.stateOfCharge * 2).roundToInt()
            put(d, 10, 2, 0xFFF6) // −1.0 A: standing, the 12 V system draws a little
            put(d, 12, 2, (pack.packVolts * 10).roundToInt())
            d[14] = pack.temperatures.max()
            d[15] = pack.temperatures.min()
            pack.temperatures.forEachIndexed { i, v -> d[16 + i] = v }
            val volts = (0 until pack.cells).map { pack.cell(it, t) }
            d[23] = (volts.max() * 50).roundToInt()
            d[24] = volts.indexOf(volts.max()) + 1
            d[25] = (volts.min() * 50).roundToInt()
            d[26] = pack.weakCell + 1
            // Lifetime counters (OVMS): energy charged and discharged in 0.1 kWh, operating time in seconds
            put(d, 38, 4, (lifetime.chargedKwh * 10).roundToInt())
            put(d, 42, 4, (lifetime.dischargedKwh * 10).roundToInt())
            put(d, 46, 4, lifetime.hours * 3600)
            return listOf(0x62, 0x01, 0x01) + d
        }
        fun health(): List<Int> {
            val d = MutableList(46) { 0 }
            put(d, 25, 2, (pack.stateOfHealth * 10).roundToInt())
            d[31] = (pack.stateOfCharge * 2).roundToInt()
            return listOf(0x62, 0x01, 0x05) + d
        }
        fun page(index: Int, id: String): (Double) -> List<Int> = { t ->
            val first = index * 32
            val present = (pack.cells - first).coerceIn(0, 32)
            val mask = if (present == 32) 0xFFFFFFFFL else (0xFFFFFFFFL shl (32 - present)) and 0xFFFFFFFFL
            listOf(0x62, 0x01, id.toInt(16)) + (3 downTo 0).map { (mask shr (it * 8) and 0xFF).toInt() } +
                (0 until 32).map { i -> if (i < present) (pack.cell(first + i, t) * 50).roundToInt() else 0 }
        }
        return Vehicle(
            bus = Bus.CAN,
            vin = vin,
            pids = mapOf(
                0x0D to { _ -> listOf(0) },
                0x42 to { _ -> word(14_200) },
                0x46 to { _ -> listOf(8 + 40) },
                0x51 to { _ -> listOf(0x08) }, // fuel type: electric
                0xA6 to { _ -> listOf(0x00, 0x08, 0x5A, 0x5C) }, // 54 653.2 km
            ),
            battery = BatteryUnit(
                requestId = "7E4",
                responseId = "7EC",
                answers = mapOf<String, (Double) -> List<Int>>("220101" to { t -> main(t) }, "220105" to { _ -> health() }) +
                    cellPages.mapIndexed { i, id -> "2201$id" to page(i, id) },
            ),
        )
    }

    // --- VW MEB: BMS on 29-bit ids 17FC007B → 17FE007B; over OBD only charge and voltage are known

    /**
     * VW ID.4 77 kWh (2021): no OBD answers on 11-bit; the battery unit and the odometer on 29-bit ids, the
     * pack's energy now at the gateway (11-bit 710 → 77A). Identifiers and scales as in evDash (MIT) and the
     * WiCAN MEB profile: 96 cells, one weaker; 74.6 of 77 kWh left after 41 000 km.
     */
    fun id4(): Vehicle {
        val pack = Pack(64.0, 0.0, 96, 3.85, 41, 3.812, listOf(19, 20, 21, 20))
        fun did(id: Int, data: List<Int>) = listOf(0x62, id shr 8, id and 0xFF) + data
        val bms = mutableMapOf<String, (Double) -> List<Int>>(
            "22028C" to { _ -> did(0x028C, listOf((pack.stateOfCharge * 2.5).roundToInt())) },
            "221E3B" to { _ -> did(0x1E3B, word((pack.packVolts * 4).roundToInt())) },
            // 150000 is zero, 0.01 A per step, below it the pack gives current: standing, 2.4 A out for the 12 V side
            "221E3D" to { _ -> did(0x1E3D, long(150_000 - 240)) },
            "221E33" to { t -> did(0x1E33, word(((0 until pack.cells).maxOf { pack.cell(it, t) }) * 4096)) },
            "221E34" to { t -> did(0x1E34, word(((0 until pack.cells).minOf { pack.cell(it, t) }) * 4096)) },
            "221E0E" to { _ -> did(0x1E0E, word(pack.temperatures.max() * 64.0)) },
            "221E0F" to { _ -> did(0x1E0F, word(pack.temperatures.min() * 64.0)) },
            // Lifetime energy in 1/8583.07 kWh: 8 bytes of other counters, then charged, then discharged (negative)
            "221E32" to { _ ->
                did(0x1E32, List(8) { 0 } + long((11_840.0 * MEB_ENERGY_UNITS).toLong()) + long(-(11_310.0 * MEB_ENERGY_UNITS).toLong()))
            },
        )
        for (id in 0x40..0xAB) {
            val cell = id - 0x40
            bms["221E" + id.toString(16).uppercase()] = { t ->
                did(0x1E00 + id, if (cell < pack.cells) word((pack.cell(cell, t) - 1) * 1000) else listOf(0x0F, 0xFE))
            }
        }
        return Vehicle(
            bus = Bus.CAN,
            vin = "WVGZZZE2ZMP000000",
            pids = emptyMap(),
            answersObd = false,
            battery = BatteryUnit(requestId = "17FC007B", responseId = "17FE007B", answers = bms),
            otherUnits = listOf(
                BatteryUnit(
                    requestId = "17FC0076",
                    responseId = "17FE0076",
                    answers = mapOf<String, (Double) -> List<Int>>("22295A" to { _ -> did(0x295A, listOf(0x00, 0xA0, 0x28)) }), // 41 000 km
                ),
                BatteryUnit(
                    requestId = "710",
                    responseId = "77A",
                    answers = mapOf<String, (Double) -> List<Int>>(
                        "222AB2" to { _ -> did(0x2AB2, word(74.6 / 0.05) + listOf(0, 0)) },
                        // The standard UDS identifier: the VIN in ASCII
                        "22F190" to { _ -> did(0xF190, "WVGZZZE2ZMP000000".map { it.code }) },
                    ),
                ),
            ),
        )
    }

    private const val MEB_ENERGY_UNITS = 8583.07123641215

    private fun word(value: Double) = word(value.roundToInt())

    /** Four bytes, big-endian (two's complement for a negative value). */
    private fun long(value: Long) = (3 downTo 0).map { (value shr (it * 8) and 0xFF).toInt() }

    /** Writes [value] big-endian into [size] bytes at [at]. */
    private fun put(bytes: MutableList<Int>, at: Int, size: Int, value: Int) {
        for (i in 0 until size) bytes[at + i] = value shr (8 * (size - 1 - i)) and 0xFF
    }
}
