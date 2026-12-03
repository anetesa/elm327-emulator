package io.github.anetesa.elm327

/**
 * The battery management unit of an electric car: reached on its own CAN ids with manufacturer requests
 * (KWP 21 xx, UDS 22 xxxx), not with the OBD services. [answers] maps a request in hex to the unit's
 * positive reply (service + 0x40, the echoed identifier, then the data) at [t] seconds.
 *
 * Real units are picky the same way the emulator is: the reply comes from [responseId], so an adapter
 * that does not listen on it hears nothing (ATCRA), and a reply longer than one frame needs the flow
 * control frame sent back to [requestId] (ATFCSH/ATFCSM1 when the ids are not "request + 8").
 */
class BatteryUnit(
    /** The id requests go to: three hex digits on 11-bit CAN, eight on 29-bit. */
    val requestId: String,
    val responseId: String,
    private val answers: Map<String, (t: Double) -> List<Int>>,
    /**
     * Replies only in the extended diagnostic session (10 03); a request without one here gets its default-session
     * reply. Empty — the unit does not know sessions and answers 10 xx like any unknown request.
     */
    private val extendedAnswers: Map<String, (t: Double) -> List<Int>>? = null,
    /** Services the unit refuses outright in the default session: "service not supported" (7F xx 11). */
    private val refusedServices: Set<Int> = emptySet(),
    /** How long the unit takes to answer: longer than the adapter waits (ATST) and the adapter hears nothing. */
    val replyDelayMs: Int = 0,
) {
    /** In the extended session since the last 10 03 (10 01 goes back). */
    var extendedSession = false
        private set

    /** 29-bit ids (VW MEB): only reachable on protocol 7 or 9. */
    val extended: Boolean get() = requestId.length == EXTENDED_ID_DIGITS

    /** The positive reply or, for a request the unit does not know, "request out of range" (7F xx 31). */
    fun answer(request: String, t: Double): List<Int> {
        val service = request.take(2).toInt(HEX)
        if (extendedAnswers != null && service == SESSION && request.length == SESSION_REQUEST) {
            val session = request.drop(2).toInt(HEX)
            if (session == DEFAULT || session == EXTENDED) {
                extendedSession = session == EXTENDED
                return listOf(SESSION + POSITIVE, session, 0x00, 0x32, 0x01, 0xF4)
            }
        }
        if (extendedSession) extendedAnswers?.get(request)?.let { return it(t) }
        if (!extendedSession && service in refusedServices) return listOf(NEGATIVE, service, NOT_SUPPORTED)
        return answers[request]?.invoke(t) ?: listOf(NEGATIVE, service, OUT_OF_RANGE)
    }

    private companion object {
        const val EXTENDED_ID_DIGITS = 8
        const val NEGATIVE = 0x7F
        const val OUT_OF_RANGE = 0x31
        const val NOT_SUPPORTED = 0x11
        const val SESSION = 0x10
        const val SESSION_REQUEST = 4
        const val POSITIVE = 0x40
        const val DEFAULT = 0x01
        const val EXTENDED = 0x03
        const val HEX = 16
    }
}
