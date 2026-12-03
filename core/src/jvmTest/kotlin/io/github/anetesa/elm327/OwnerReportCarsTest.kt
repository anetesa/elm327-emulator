package io.github.anetesa.elm327

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OwnerReportCarsTest {

    private fun Elm327.lines(command: String) = execute(command).removeSuffix(">").trim('\r').split("\r").filter { it.isNotEmpty() }

    private fun elm(car: Vehicle) = Elm327(AdapterProfiles.Genuine, car) { 10.0 }.apply {
        listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATSP6").forEach(::execute)
    }

    @Test
    fun `the Monjaro answers as in the owner reports`() {
        val elm = elm(OwnerReportCars.monjaroHiP())
        assertEquals(6, elm.lines("0100").count { it.startsWith("4100") }, "six units answer, as in the car")
        elm.execute("ATH1")
        assertEquals(listOf("7E8", "7E9", "7EA", "7EB", "7EE", "7EF"), elm.lines("0100").map { it.take(3) })
        elm.execute("ATH0")
        listOf("ATSH7E2", "ATCRA7EA").forEach(elm::execute)
        assertTrue(elm.lines("22D005").joinToString("") { it.substringAfter(":") }.contains("62D00539D5BC72"))
        assertEquals("7F2231", elm.lines("22F187").single())
        listOf("ATSH7E6", "ATCRA7EE").forEach(elm::execute)
        assertEquals("7F2211", elm.lines("22F187").single())
    }

    @Test
    fun `the blanks answer every identifier with out of range`() {
        for (car in listOf(OwnerReportCars.voyahFree(), OwnerReportCars.eLavida())) {
            val elm = elm(car).apply { listOf("ATSH7E3", "ATCRA7EB").forEach(::execute) }
            assertEquals("7F2231", elm.lines("22028C").single())
        }
    }

    @Test
    fun `a request to an id nobody listens on is not answered, as Car Scanner checks`() {
        val elm = elm(OwnerReportCars.voyahFree())
        elm.execute("ATSH686AF1")
        assertEquals(listOf("NO DATA"), elm.lines("0100"), "11-bit CAN: the request goes to 2F1")
        elm.execute("ATSH7DF")
        assertTrue(elm.lines("0100").single().startsWith("4100"))
    }
}
