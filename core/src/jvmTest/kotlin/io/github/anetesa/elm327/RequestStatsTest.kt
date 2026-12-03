package io.github.anetesa.elm327

import kotlin.test.Test
import kotlin.test.assertEquals

class RequestStatsTest {

    @Test
    fun `counts what each unit was asked and how it answered`() {
        val elm = Elm327(AdapterProfiles.Genuine, Zeekr.x()) { 10.0 }
        val stats = RequestStats()
        fun send(command: String) {
            val target = elm.target
            stats.record(target, command, elm.execute(command))
        }
        listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATSP6", "0100", "0902", "ATSH7E2", "ATCRA7EA", "22D005", "22F187", "2101", "ATSH7E0", "ATCRA7E8", "22F187")
            .forEach(::send)
        assertEquals(
            listOf(
                "7DF: 2 asked (01 ×1, 09 ×1), 2 answered, no refusals, 0 silent",
                "7E0: 1 asked (22 ×1), 0 answered, 7F 22 11 ×1, 0 silent",
                "7E2: 3 asked (21 ×1, 22 ×2), 1 answered, 7F 21 11 ×1, 7F 22 31 ×1, 0 silent",
            ),
            stats.summary(),
        )
    }
}
