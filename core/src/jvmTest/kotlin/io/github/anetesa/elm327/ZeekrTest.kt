package io.github.anetesa.elm327

import kotlin.test.Test
import kotlin.test.assertEquals

class ZeekrTest {

    private fun Elm327.lines(command: String) = execute(command).removeSuffix(">").trim('\r').split("\r").filter { it.isNotEmpty() }

    private fun elm(car: Vehicle) = Elm327(AdapterProfiles.Genuine, car) { 10.0 }.apply {
        listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATSP6").forEach(::execute)
    }

    @Test
    fun `the Zeekr X gateway passes the VIN and nothing else of OBD`() {
        val elm = elm(Zeekr.x())
        assertEquals("410000000000", elm.lines("0100").last(), "no PIDs supported")
        assertEquals(listOf("NO DATA"), elm.lines("0101"))
        assertEquals(listOf("NO DATA"), elm.lines("03"))
        val vin = elm.lines("0902").drop(1).joinToString("") { it.substringAfter(':') }.drop(6).chunked(2).map { it.toInt(16).toChar() }
        assertEquals("L6T7824E5PN000000", vin.joinToString(""))
    }

    @Test
    fun `the Zeekr X battery unit answers as in the owner report`() {
        val elm = elm(Zeekr.x()).apply { listOf("ATSH7E2", "ATCRA7EA").forEach(::execute) }
        assertEquals("62F18601", elm.lines("22F186").single())
        assertEquals("7F2231", elm.lines("22F187").single())
        assertEquals("7F2111", elm.lines("2101").single(), "no KWP")
        assertEquals("5003003201F4", elm.lines("1003").single())
        assertEquals("62F18601", elm.lines("22F186").single(), "the same in the extended session")
        assertEquals("5001003201F4", elm.lines("1001").single())
        assertEquals("5003003201F4", elm.lines("10031").single(), "the last digit is how many replies to wait for")
    }

    @Test
    fun `the Zeekr X unit 7E0 refuses reading in the default session`() {
        val elm = elm(Zeekr.x()).apply { listOf("ATSH7E0", "ATCRA7E8").forEach(::execute) }
        assertEquals("7F2211", elm.lines("22F187").single())
        assertEquals("7F1911", elm.lines("1902FF").single())
        elm.lines("1003")
        assertEquals("7F2231", elm.lines("22F187").single(), "in the extended session it reads, but knows nothing")
    }

    @Test
    fun `the Zeekr 001 battery unit gives the charge like the Volvo CMA one`() {
        val elm = elm(Zeekr.soc001()).apply {
            listOf("ATSP7", "ATCP1D", "ATSHD01635", "ATFCSH1DD01635", "ATFCSD300000", "ATFCSM1", "ATCRA1EC6AE80").forEach(::execute)
        }
        assertEquals("6248016EF8", elm.lines("224801").single(), "28408 / 500 = 56.8 %")
    }

    @Test
    fun `a slow battery unit is heard only when the adapter waits long enough`() {
        val elm = elm(Zeekr.x(slowBattery = true)).apply {
            listOf("ATSP7", "ATCP1D", "ATSHD01635", "ATFCSH1DD01635", "ATFCSD300000", "ATFCSM1", "ATCRA1EC6AE80").forEach(::execute)
        }
        assertEquals(listOf("NO DATA"), elm.lines("224801"), "200 ms is not enough")
        elm.execute("ATST96")
        assertEquals("6248018E94", elm.lines("224801").single(), "73 % × 500")
    }
}
