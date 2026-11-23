package io.github.anetesa.elm327

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ChineseElectricVehiclesTest {

    private fun Elm327.lines(command: String) = execute(command).removeSuffix(">").trim('\r').split("\r").filter { it.isNotEmpty() }

    private fun elm(car: Vehicle) = Elm327(AdapterProfiles.Genuine, car) { 10.0 }.apply {
        listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATSP6").forEach(::execute)
    }

    @Test
    fun `the MG5 battery unit answers on 7ED with the charge and the health`() {
        val elm = elm(ChineseElectricVehicles.mg5()).apply { listOf("ATSH7E5", "ATCRA7ED").forEach(::execute) }
        assertEquals("62B04602A8", elm.lines("22B046").single(), "68.0 % × 10")
        assertEquals("62B061247C", elm.lines("22B061").single(), "93.4 % × 100")
        execute(elm, "ATSH710", "ATCRA718")
        assertEquals("62B921008CA0", elm.lines("22B921").single(), "36 000 km")
    }

    @Test
    fun `the BYD battery unit answers little-endian`() {
        val elm = elm(ChineseElectricVehicles.atto3()).apply { listOf("ATSH7E7", "ATCRA7EF").forEach(::execute) }
        assertEquals("6200054C", elm.lines("220005").single(), "76 %")
        assertEquals("62002F3C", elm.lines("22002F").single(), "20 °C + 40")
    }

    @Test
    fun `the Geometry C broadcasts its state of charge big-endian`() {
        val elm = elm(ChineseElectricVehicles.geometryC()).apply { listOf("ATH1", "ATCAF0", "ATCRA17A").forEach(::execute) }
        val frame = elm.execute("ATMA").split("\r").first { it.startsWith("17A") }.drop(3)
        val data = frame.chunked(2).map { it.toInt(16) }
        // 10 bits from bit 37 down: b4 bits 5..0, then b5 bits 7..4
        val raw = ((data[4] and 0x3F) shl 4) or (data[5] shr 4)
        assertEquals(359, raw, "35.9 %")
        execute(elm, "x", "ATAR", "ATCAF1", "ATH0")
        assertTrue(elm.lines("0100").any { it.startsWith("41") }, "it answers OBD as well")
    }

    @Test
    fun `the XPeng battery unit answers on 784`() {
        val elm = elm(ChineseElectricVehicles.xpengG6()).apply { listOf("ATSH704", "ATCRA784").forEach(::execute) }
        assertEquals("62110A03C4", elm.lines("22110A").single(), "SOH 96.4 % × 10")
    }

    @Test
    fun `the Zoe battery unit needs 29-bit ids`() {
        val elm = elm(RenaultZoe.ze50())
        listOf("ATSP7", "ATCP18", "ATSHDADBF1", "ATCRA18DAF1DB").forEach { elm.execute(it) }
        assertEquals("629003" + "2422", elm.lines("229003").single(), "SOH 92.5 % × 100")
    }

    private fun execute(elm: Elm327, vararg commands: String) = commands.forEach { elm.execute(it) }
}
