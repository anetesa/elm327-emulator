package io.github.anetesa.elm327

/**
 * Zeekr (Geely SEA platform), as real cars answered. The gateway passes only the VIN of the OBD services and the
 * diagnostic requests to a few units; nothing is broadcast on the OBD connector.
 */
@Suppress("MagicNumber") // raw bytes, as the units send them
object Zeekr {

    private fun did(id: Int, data: List<Int>) = listOf(0x62, id shr 8, id and 0xFF) + data
    private fun ascii(text: String, length: Int) = text.padEnd(length).map { it.code }
    private fun fixed(data: List<Int>): (Double) -> List<Int> = { _ -> data }

    /**
     * Zeekr X 2023, from an AI ELM owner report (charging at 4.2 kW, 73 % on the dashboard). Units 7E0, 7E2 (the
     * battery: software BMUBE1311P), 7E3 and 7E4 answer UDS; 7E0 refuses reading altogether (7F 22 11), the others
     * know only a few identifiers, and D005 of the battery unit is 80 zero bytes. Nobody speaks KWP 21. Whether the
     * units accept the extended session (10 03) and what they say in it is not known yet: here they accept it and
     * answer the same, so a scan that retries in it can be checked.
     */
    fun x(f500: F500 = F500.SILENT, slowBattery: Boolean = false): Vehicle {
        val kwpRefused = setOf(0x21)
        val units = listOf(
            BatteryUnit("7E0", "7E8", emptyMap(), extendedAnswers = emptyMap(), refusedServices = kwpRefused + 0x22 + 0x19),
            BatteryUnit(
                "7E2",
                "7EA",
                mapOf(
                    "22F186" to fixed(did(0xF186, listOf(0x01))),
                    "22F18A" to fixed(did(0xF18A, List(6) { 0 })),
                    "22F193" to fixed(did(0xF193, ascii("VRG1BMS00", 16))),
                    "22F195" to fixed(did(0xF195, ascii("BMUBE1311P", 16))),
                    "22D005" to fixed(did(0xD005, List(80) { 0 })),
                ),
                extendedAnswers = emptyMap(),
                refusedServices = kwpRefused,
            ),
        ) + listOf("7E3" to "7EB", "7E4" to "7EC").map { (request, response) ->
            BatteryUnit(
                request,
                response,
                mapOf("22F186" to fixed(did(0xF186, listOf(0x01))), "22D003" to fixed(did(0xD003, listOf(0x00, 0x00)))),
                extendedAnswers = emptyMap(),
                refusedServices = kwpRefused,
            )
        }
        return Vehicle(
            bus = Bus.CAN,
            vin = "L6T7824E5PN000000",
            pids = emptyMap(),
            obdVinOnly = true,
            otherUnits = units + listOfNotNull(if (slowBattery) slowBecm() else null),
            functionalAnswers = f500.reply?.let { mapOf("22F500" to it) }.orEmpty(),
        )
    }

    /**
     * A guess: the X has the Volvo CMA battery unit too (Car Scanner's Zeekr profile reads 22 4801 and 22 491B
     * there), but behind the gateway it answers in 400 ms — after an adapter with the usual 200 ms has given up,
     * which would be why the owner report got NO DATA. 73 % as on the dashboard; the temperature is made up.
     */
    private fun slowBecm() = BatteryUnit(
        "1DD01635",
        "1EC6AE80",
        mapOf(
            "224801" to fixed(did(0x4801, word(73 * 500))),
            "22491B" to fixed(did(0x491B, word((12 + 50) * 100))),
        ),
        replyDelayMs = 400,
    )

    /**
     * Car Scanner's Zeekr profile starts with 22 F500 to every unit and stops when nobody answers. What the real
     * car says is not known: these are guesses, to see what the profile asks next.
     */
    enum class F500(val reply: List<Int>?) {
        SILENT(null),
        REFUSED(listOf(0x7F, 0x22, 0x31)),
        POSITIVE(listOf(0x62, 0xF5, 0x00, 0x01, 0x00, 0x00, 0x00)),
    }

    /**
     * Zeekr 001: the battery unit answers like the Volvo/Polestar CMA one (29-bit, 1DD01635 → 1EC6AE80), state of
     * charge in 22 4801 over 500. The one known answer, 05 62 48 01 6E F8 = 56.8 % (Car Scanner showed 56.82 %),
     * is from a WiCAN user (meatpiHQ/wican-fw issue 142); everything else here is unknown and left out.
     */
    fun soc001(): Vehicle = Vehicle(
        bus = Bus.CAN,
        vin = "L6T7934E1NN000000",
        pids = emptyMap(),
        obdVinOnly = true,
        otherUnits = listOf(
            BatteryUnit("1DD01635", "1EC6AE80", mapOf("224801" to fixed(did(0x4801, listOf(0x6E, 0xF8))))),
        ),
    )
}
