package io.github.anetesa.elm327

import kotlin.math.roundToInt

/**
 * Chinese electric cars. MG and BYD answer requests to their battery units, laid out as the open OVMS project
 * reads them (vehicle_mgev, vehicle_byd_atto3; MIT). The Geely Geometry C broadcasts its battery frames on the
 * OBD connector's CAN bus, as decoded by juanmaus/geely-geometry-c-dbc (MIT, big-endian signals).
 */
@Suppress("MagicNumber") // raw bytes and signal positions, as the sources give them
object ChineseElectricVehicles {

    private val NO_FAULT_CODES = listOf(0x59, 0x02, 0xFF)

    /**
     * MG5 Long Range (2022): answers OBD (fuel type "electric"); the battery unit on 7E5 → 7ED reports the
     * cells by module (min and max of each, 21 modules of 4 cells), SOH 93.4 %, module 10 holds the weak cell.
     * Odometer and VIN at the gateway (710 → 718).
     */
    fun mg5(): Vehicle {
        val vin = "LSJA24U90NS000000"
        val pack = ElectricVehicles.Pack(68.0, 93.4, 84, 3.86, 37, 3.82, listOf(23, 24, 25, 24))
        fun did(id: Int, data: List<Int>) = listOf(0x62, id shr 8, id and 0xFF) + data
        fun cells(t: Double) = (0 until pack.cells).map { pack.cell(it, t) }
        val bms = mutableMapOf<String, (Double) -> List<Int>>(
            "22B046" to { _ -> did(0xB046, word((pack.stateOfCharge * 10).roundToInt())) },
            "22B042" to { t -> did(0xB042, word((pack.packVolts(t) * 4).roundToInt())) },
            // 40000 is zero, 0.025 A per step, above it the pack gives current
            "22B043" to { t -> did(0xB043, word(40_000 + (DriveCycle.current(t) * 40).roundToInt())) },
            "22B058" to { t -> did(0xB058, word((cells(t).max() * 1000).roundToInt())) },
            "22B059" to { t -> did(0xB059, word((cells(t).min() * 1000).roundToInt())) },
            "22B056" to { _ -> did(0xB056, listOf((pack.temperatures.average() + 40).roundToInt() * 2)) },
            "22B061" to { _ -> did(0xB061, word((pack.stateOfHealth * 100).roundToInt())) },
            "1902FF" to { _ -> NO_FAULT_CODES },
        )
        MG_MODULES.forEachIndexed { m, id ->
            bms["22" + id.toString(16).uppercase()] = { t ->
                val module = cells(t).subList(m * 4, m * 4 + 4)
                val temps = pack.temperatures
                did(
                    id,
                    word(((module.min() - 1) * 2000).roundToInt()) + word(((module.max() - 1) * 2000).roundToInt()) +
                        listOf((temps.min() + 40) * 2, (temps.max() + 40) * 2),
                )
            }
        }
        return Vehicle(
            bus = Bus.CAN,
            vin = vin,
            pids = mapOf(
                0x0D to { _ -> listOf(0) },
                0x42 to { _ -> word(14_100) },
                0x46 to { _ -> listOf(9 + 40) },
                0x51 to { _ -> listOf(0x08) }, // fuel type: electric
            ),
            battery = BatteryUnit(requestId = "7E5", responseId = "7ED", answers = bms),
            otherUnits = listOf(
                BatteryUnit(
                    requestId = "710",
                    responseId = "718",
                    answers = mapOf<String, (Double) -> List<Int>>(
                        "22B921" to { _ -> did(0xB921, listOf(0x00, 0x8C, 0xA0)) }, // 36 000 km
                        "22F190" to { _ -> did(0xF190, vin.map { it.code }) },
                    ),
                ),
            ),
        )
    }

    /** Module ids of the MG battery unit, in order (OVMS mg_obd_pids.h); the MG5 has 21 of them. */
    private val MG_MODULES = listOf(
        0xB001, 0xB009, 0xB011, 0xB019, 0xB021, 0xB029, 0xB0A3, 0xB0AB, 0xB0B3, 0xB0BB, 0xB0C3, 0xB0CB,
        0xB0DB, 0xB0DC, 0xB0DD, 0xB0DE, 0xB10E, 0xB10F, 0xB110, 0xB111, 0xB112,
    )

    /**
     * BYD Atto 3 60 kWh (2023, LFP blade cells): answers OBD; the battery unit on 7E7 → 7EF reports charge,
     * voltage, current and the extreme temperatures, numbers little-endian. No SOH or cells in the open data.
     */
    fun atto3(): Vehicle {
        val pack = ElectricVehicles.Pack(76.0, 100.0, 126, 3.30, 0, 3.30, listOf(20, 21, 22, 21))
        fun did(id: Int, data: List<Int>) = listOf(0x62, id shr 8, id and 0xFF) + data
        fun le(v: Int) = listOf(v and 0xFF, v shr 8 and 0xFF)
        return Vehicle(
            bus = Bus.CAN,
            vin = "LGXCE4CC0P0000000",
            pids = mapOf(
                0x0D to { _ -> listOf(0) },
                0x42 to { _ -> word(13_800) },
                0x51 to { _ -> listOf(0x08) },
            ),
            battery = BatteryUnit(
                requestId = "7E7",
                responseId = "7EF",
                answers = mapOf<String, (Double) -> List<Int>>(
                    "220005" to { _ -> did(0x0005, listOf(pack.stateOfCharge.roundToInt())) },
                    "220008" to { t -> did(0x0008, le(pack.packVolts(t).roundToInt())) },
                    // 5000 is zero, 0.1 A per step
                    "220009" to { t -> did(0x0009, le(5000 + (DriveCycle.current(t) * 10).roundToInt())) },
                    "22002F" to { _ -> did(0x002F, listOf(pack.temperatures.min() + 40)) },
                    "220031" to { _ -> did(0x0031, listOf(pack.temperatures.max() + 40)) },
                    "1902FF" to { _ -> NO_FAULT_CODES },
                ),
            ),
        )
    }

    /**
     * Geely Geometry C 53 kWh (2024, GE13): answers OBD, and the battery unit broadcasts on IF_CAN (the OBD
     * connector's CAN pins): 0x17A state of charge, 0x250 pack current and voltage, 0x3F1 the odometer. Pack
     * voltage as the DBC author fitted it: 354.2 V open-circuit and 42.9 mΩ.
     */
    fun geometryC(): Vehicle {
        val soc = 35.9
        fun volts(t: Double) = 354.2 - 0.0429 * DriveCycle.current(t)
        return Vehicle(
            bus = Bus.CAN,
            vin = "L6T7824Z0RN000000",
            pids = mapOf(
                0x0D to { _ -> listOf(0) },
                0x51 to { _ -> listOf(0x08) },
            ),
            broadcast = mapOf(
                0x17A to { _ -> listOf(motorola(37 to 10 to soc / 0.1)) },
                0x250 to { t -> listOf(motorola(7 to 16 to (DriveCycle.current(t) + 500) / 0.025, 23 to 8 to volts(t) - 256)) },
                0x3F1 to { _ -> listOf(motorola(7 to 24 to 24_746.7 / 0.1)) },
            ),
        )
    }

    /**
     * XPeng G6 Long Range (2024): answers OBD; the battery unit on 704 → 784 (UDS 22 11xx) as laid out in
     * stevelea/xpcardata: charge, SOH 96.4 %, voltage, current, extreme cells and temperatures, odometer.
     */
    fun xpengG6(): Vehicle {
        val pack = ElectricVehicles.Pack(72.5, 96.4, 104, 3.87, 61, 3.84, listOf(18, 20, 22, 21))
        fun did(id: Int, data: List<Int>) = listOf(0x62, id shr 8, id and 0xFF) + data
        fun cells(t: Double) = (0 until pack.cells).map { pack.cell(it, t) }
        return Vehicle(
            bus = Bus.CAN,
            vin = "LJVAA4NA0RT000000",
            pids = mapOf(0x0D to { _ -> listOf(0) }, 0x51 to { _ -> listOf(0x08) }),
            battery = BatteryUnit(
                requestId = "704",
                responseId = "784",
                answers = mapOf<String, (Double) -> List<Int>>(
                    "221109" to { _ -> did(0x1109, word((pack.stateOfCharge * 10).roundToInt())) },
                    "22110A" to { _ -> did(0x110A, word((pack.stateOfHealth * 10).roundToInt())) },
                    "221101" to { t -> did(0x1101, word((pack.packVolts(t) * 10).roundToInt())) },
                    // 0.5 A per step, 1600 A is zero
                    "221103" to { t -> did(0x1103, word(((DriveCycle.current(t) + 1600) * 2).roundToInt())) },
                    "221105" to { t -> did(0x1105, word((cells(t).max() * 1000).roundToInt())) },
                    "221106" to { t -> did(0x1106, word((cells(t).min() * 1000).roundToInt())) },
                    "221107" to { _ -> did(0x1107, listOf(pack.temperatures.max() + 40)) },
                    "221108" to { _ -> did(0x1108, listOf(pack.temperatures.min() + 40)) },
                    "220101" to { _ -> did(0x0101, listOf(0x00, 0x30, 0x39)) }, // 12 345 km
                    "1902FF" to { _ -> NO_FAULT_CODES },
                ),
            ),
        )
    }

    /** An 8-byte frame of big-endian ("@0" in a DBC) signals: (start bit = the most significant one, length) → raw. */
    private fun motorola(vararg signals: Pair<Pair<Int, Int>, Double>): List<Int> {
        val data = IntArray(8)
        for ((position, value) in signals) {
            val (start, length) = position
            val raw = value.roundToInt().toLong()
            var at = start
            for (i in length - 1 downTo 0) {
                val byte = at / 8
                val bit = at % 8
                data[byte] = if ((raw shr i) and 1L == 1L) data[byte] or (1 shl bit) else data[byte] and (1 shl bit).inv()
                at = if (bit == 0) (byte + 1) * 8 + 7 else at - 1
            }
        }
        return data.toList()
    }
}
