package io.github.anetesa.elm327

import kotlin.math.roundToInt

/**
 * Renault Zoe Phase 2 ZE50 (2021): no OBD answers through the gateway; the battery unit (LBC) on 29-bit ids
 * 18DADBF1 → 18DAF1DB, the odometer at the EVC (18DADAF1 → 18DAF1DA) and the VIN at the body unit (745 → 765),
 * laid out as OVMS reads them (vehicle_renaultzoe_ph2, MIT): 96 cells, cell 50 the weak one, SOH 92.5 %.
 */
@Suppress("MagicNumber") // raw bytes, as the units send them
object RenaultZoe {

    fun ze50(): Vehicle {
        val vin = "VF1AG000X64000000"
        val pack = ElectricVehicles.Pack(80.5, 92.5, 96, 4.02, 49, 3.98, List(12) { 19 + it % 5 })
        fun did(id: Int, data: List<Int>) = listOf(0x62, id shr 8, id and 0xFF) + data
        fun long(v: Long) = (3 downTo 0).map { (v shr (it * 8) and 0xFF).toInt() }
        val lbc = mutableMapOf<String, (Double) -> List<Int>>(
            "229002" to { _ -> did(0x9002, word((pack.stateOfCharge * 100).roundToInt())) },
            "229003" to { _ -> did(0x9003, word((pack.stateOfHealth * 100).roundToInt())) },
            "229005" to { t -> did(0x9005, word((pack.packVolts(t) * 10).roundToInt())) },
            // 1/32 A per step, 1020 A is zero, above zero is charge
            "22925D" to { t -> did(0x925D, word(((1020 - DriveCycle.current(t)) * 32).roundToInt())) },
            "229012" to { _ -> did(0x9012, word(((pack.temperatures.average() + 40) * 16).roundToInt())) },
            "229243" to { _ -> did(0x9243, long(12_345_678)) },
            "229245" to { _ -> did(0x9245, long(12_000_000)) },
            "1902FF" to { _ -> listOf(0x59, 0x02, 0xFF) },
        )
        (0x9131..0x913C).forEachIndexed { i, id ->
            lbc["22" + id.toString(16).uppercase()] = { _ -> did(id, word((pack.temperatures[i] + 40) * 16)) }
        }
        val cellIds = (0x9021..0x903F) + (0x9041..0x905F) + (0x9061..0x907F) + (0x9081..0x9083)
        cellIds.forEachIndexed { i, id ->
            lbc["22" + id.toString(16).uppercase()] = { t -> did(id, word((pack.cell(i, t) * 1024).roundToInt())) }
        }
        return Vehicle(
            bus = Bus.CAN,
            vin = vin,
            pids = emptyMap(),
            answersObd = false,
            battery = BatteryUnit(requestId = "18DADBF1", responseId = "18DAF1DB", answers = lbc),
            otherUnits = listOf(
                BatteryUnit(
                    requestId = "18DADAF1",
                    responseId = "18DAF1DA",
                    answers = mapOf<String, (Double) -> List<Int>>("222006" to { _ -> did(0x2006, listOf(0x00, 0xD4, 0x31)) }), // 54 321 km
                ),
                BatteryUnit(
                    requestId = "745",
                    responseId = "765",
                    answers = mapOf<String, (Double) -> List<Int>>("224060" to { _ -> did(0x4060, vin.map { it.code }) }),
                ),
            ),
        )
    }
}
