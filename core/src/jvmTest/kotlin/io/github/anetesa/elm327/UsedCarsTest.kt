package io.github.anetesa.elm327

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UsedCarsTest {

    private fun Elm327.lines(command: String) = execute(command).removeSuffix(">").trim('\r').split("\r").filter { it.isNotEmpty() }

    private fun elm(car: Vehicle) = Elm327(AdapterProfiles.Genuine, car) { 10.0 }.apply {
        listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATSP6").forEach(::execute)
    }

    private fun Elm327.at(vararg commands: String) = commands.forEach(::execute)

    @Test
    fun `the Octavia's engine, gearbox and cluster disagree on the mileage`() {
        val elm = elm(UsedCars.octaviaRolledBack())
        elm.at("ATSH7E0", "ATCRA7E8")
        assertEquals("62295A02DA78", elm.lines("22295A").single(), "187 000 km")
        elm.at("ATSH7E1", "ATCRA7E9")
        assertEquals("623841001C892B", elm.lines("223841").single(), "187 012.3 km")
        elm.at("ATSH714", "ATCRA77E")
        assertEquals("6222032648", elm.lines("222203").single(), "9 800 × 10 km")
    }

    @Test
    fun `the cluster is silent unless the adapter listens on its id`() {
        val elm = elm(UsedCars.octaviaRolledBack())
        elm.at("ATSH714")
        assertEquals("NO DATA", elm.lines("222203").single())
    }

    @Test
    fun `the Focus agrees everywhere and still answers OBD on 7DF`() {
        val elm = elm(UsedCars.focusHonest())
        elm.at("ATSH726", "ATCRA72E")
        assertEquals("62DD01022C2C", elm.lines("22DD01").single(), "142 380 km")
        elm.at("ATSH7E0", "ATCRA7E8")
        assertEquals("6211C0", elm.lines("2211C0").single().take(6))
        elm.at("ATAR", "ATSH7DF")
        assertTrue(elm.lines("010C").any { it.startsWith("410C") })
    }

    @Test
    fun `the Focus is a full car with live data, its misfire code and the self-tests`() {
        val elm = elm(UsedCars.focusHonest())
        assertTrue(elm.lines("0107").single().startsWith("4107"), "long-term fuel trim")
        assertTrue(elm.lines("03").single().contains("0302"), "P0302 stored")
        assertTrue(elm.lines("06A3").joinToString("").contains("46A30B"), "cylinder 2 misfire counters in Mode 06")
    }
}
