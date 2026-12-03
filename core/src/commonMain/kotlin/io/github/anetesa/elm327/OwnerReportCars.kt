package io.github.anetesa.elm327

/**
 * Cars AI ELM owners asked about, for watching which units and identifiers a scanner app asks them.
 * The Monjaro is as two owner reports answered; the Voyah and the e-Lavida are blanks with the maker's VIN:
 * their units exist but know no identifier, so a scanner goes through its whole list.
 */
@Suppress("MagicNumber") // raw bytes, as the units send them
object OwnerReportCars {

    private fun did(id: Int, data: List<Int>) = listOf(0x62, id shr 8, id and 0xFF) + data
    private fun fixed(data: List<Int>): (Double) -> List<Int> = { _ -> data }
    private fun hex(text: String) = text.chunked(2).map { it.toInt(16) }
    private fun masks(m00: String, m20: String, m40: String) = mapOf(0x00 to hex(m00), 0x20 to hex(m20), 0x40 to hex(m40))

    /** Units that answer but know nothing: 7F 22 31 to every identifier, the extended session accepted. */
    private fun blankUnits(vararg requests: Int) = requests.map { id ->
        val request = id.toString(16).uppercase()
        BatteryUnit(request, (id + 8).toString(16).uppercase(), emptyMap(), extendedAnswers = emptyMap())
    }

    /**
     * Geely Monjaro Hi-P (PHEV, 2022, CATL 39 kWh), from AI ELM owner reports 3 and 4 (64 % and 87 % on the
     * dashboard). OBD answers (here from one unit; the car answers from six); 7E2 gives D005 (the same bytes at both
     * charges, so not the state of charge), F186 and F18A; 7E6 and 7E7 refuse reading (7F 22 11).
     */
    fun monjaroHiP(): Vehicle {
        val d005 = hex(
            "39D5BC7205C8911E031000000101000226C3CD1D03E05F900310000001010002" + "FF".repeat(48),
        )
        return Vehicle(
            bus = Bus.CAN,
            vin = "LB37624S0NX000000",
            pids = mapOf(
                0x0C to { _ -> word(0) },
                0x0D to { _ -> listOf(0) },
                0x42 to { _ -> word(14_687) },
            ),
            // The masks five more units gave in report 4 (headers were off: which id sent which is a guess)
            otherObdUnits = listOf(
                "7E9" to masks("98188001", "00000001", "C4000020"),
                "7EA" to masks("80000011", "00000001", "C0000000"),
                "7EB" to masks("80008011", "00010001", "C0000020"),
                "7EE" to masks("80000011", "00000001", "40000001"),
                "7EF" to masks("98188001", "00000001", "40000001"),
            ),
            otherUnits = listOf(
                BatteryUnit(
                    "7E2",
                    "7EA",
                    mapOf(
                        "22D005" to fixed(did(0xD005, d005)),
                        "22F186" to fixed(did(0xF186, listOf(0x01))),
                        "22F18A" to fixed(did(0xF18A, hex("353933303031"))),
                    ),
                    extendedAnswers = emptyMap(),
                ),
                BatteryUnit("7E6", "7EE", emptyMap(), extendedAnswers = emptyMap(), refusedServices = setOf(0x22)),
                BatteryUnit("7E7", "7EF", emptyMap(), extendedAnswers = emptyMap(), refusedServices = setOf(0x22)),
            ),
        )
    }

    /** Voyah Free PHEV (Dongfeng, 2023): a blank — standard OBD of the engine, units 7E0…7E7 knowing nothing. */
    fun voyahFree(): Vehicle = Vehicle(
        bus = Bus.CAN,
        vin = "LDP95H961PE000000",
        pids = mapOf(0x0C to { _ -> word(0) }, 0x0D to { _ -> listOf(0) }, 0x42 to { _ -> word(14_200) }),
        // 731 answers from 7B1: Car Scanner's Voyah profile reads CF03…CF0F there
        otherUnits = blankUnits(0x7E1, 0x7E2, 0x7E3, 0x7E4, 0x7E5, 0x7E6, 0x7E7) +
            BatteryUnit("731", "7B1", emptyMap(), extendedAnswers = emptyMap()),
    )

    /** VW e-Lavida (SAIC Volkswagen, MQB electric): a blank — no OBD answers, units 7E0…7E7 knowing nothing. */
    fun eLavida(): Vehicle = Vehicle(
        bus = Bus.CAN,
        vin = "LSVAB4BU5KN000000",
        pids = mapOf(0x0D to { _ -> listOf(0) }, 0x42 to { _ -> word(14_100) }),
        otherUnits = blankUnits(0x7E0, 0x7E1, 0x7E2, 0x7E3, 0x7E4, 0x7E5, 0x7E6, 0x7E7, 0x710),
    )
}
