package io.github.anetesa.elm327

/**
 * What a client asked the car, unit by unit: how many requests went to each CAN id, how many got a positive
 * reply, which refusals came back (7F xx NRC) and how many went unanswered. AT commands are not counted.
 */
class RequestStats {
    private class Unit {
        var asked = 0
        var answered = 0
        var silent = 0
        val refusals = mutableMapOf<String, Int>()
        val services = mutableMapOf<String, Int>()
    }

    private val units = mutableMapOf<String, Unit>()

    /** A request [command] to [target] and the adapter's [reply] as it was sent. */
    fun record(target: String, command: String, reply: String) {
        if (command.startsWith("AT") || command.startsWith("ST") || !command.all { it.isLetterOrDigit() } || command.isEmpty()) return
        val unit = units.getOrPut(target) { Unit() }
        unit.asked++
        unit.services.count(command.take(2))
        val lines = reply.split('\r', '\n').map { it.trim().replace(" ", "") }.filter { it.isNotEmpty() && it != ">" && it != command }
        val service = command.take(2).toIntOrNull(HEX) ?: return
        // The reply with its echo: 62 D0 05 … for 22 D0 05, 41 00 … for 01 00; with headers on, after the id
        val positive = (service + POSITIVE).toString(HEX).uppercase().padStart(2, '0') + command.drop(2).take(2)
        val refusal = "7F" + command.take(2)
        val text = lines.map { it.substringAfter(':') }
        val refused = text.firstNotNullOfOrNull { line -> line.indexOf(refusal).takeIf { it >= 0 }?.let { line.substring(it).take(6) } }
        when {
            text.any { it.contains(positive) } -> unit.answered++
            refused != null -> unit.refusals.count(refused.chunked(2).joinToString(" "))
            else -> unit.silent++
        }
    }

    /** One line per unit: «7E2: 1484 asked (22 ×1468, 21 ×15, 19 ×1), 9 answered, 7F 22 31 ×1470, 0 silent». */
    fun summary(): List<String> = units.entries.sortedBy { it.key }.map { (target, u) ->
        val services = u.services.entries.sortedBy { it.key }.joinToString(", ") { "${it.key} ×${it.value}" }
        val refusals = u.refusals.entries.sortedBy { it.key }.joinToString(", ") { "${it.key} ×${it.value}" }.ifEmpty { "no refusals" }
        "$target: ${u.asked} asked ($services), ${u.answered} answered, $refusals, ${u.silent} silent"
    }

    private fun MutableMap<String, Int>.count(key: String) {
        this[key] = (this[key] ?: 0) + 1
    }

    private companion object {
        const val HEX = 16
        const val POSITIVE = 0x40
    }
}
