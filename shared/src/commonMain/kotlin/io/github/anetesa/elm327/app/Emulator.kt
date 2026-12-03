package io.github.anetesa.elm327.app

import io.github.anetesa.elm327.AdapterProfile
import io.github.anetesa.elm327.AdapterProfiles
import io.github.anetesa.elm327.AudiQ5
import io.github.anetesa.elm327.Bus
import io.github.anetesa.elm327.ChineseElectricVehicles
import io.github.anetesa.elm327.DemoVehicles
import io.github.anetesa.elm327.ElectricVehicles
import io.github.anetesa.elm327.ElmSession
import io.github.anetesa.elm327.ObdStandard
import io.github.anetesa.elm327.OwnerReportCars
import io.github.anetesa.elm327.RenaultZoe
import io.github.anetesa.elm327.RequestStats
import io.github.anetesa.elm327.SessionEvent
import io.github.anetesa.elm327.TeslaModel3
import io.github.anetesa.elm327.UsedCars
import io.github.anetesa.elm327.Vehicle
import io.github.anetesa.elm327.Zeekr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A car the emulator can play. */
enum class CarChoice(val title: String, val create: () -> Vehicle) {
    CAN("Petrol car, CAN (ISO 15765-4)", { DemoVehicles.petrol(Bus.CAN) }),
    K_LINE("Petrol car, K-Line (ISO 9141-2)", { DemoVehicles.petrol(Bus.K_LINE) }),
    UDS("OBD on UDS (SAE J1979-2)", { DemoVehicles.petrol(Bus.CAN, ObdStandard.J1979_2) }),
    AUDI_Q5("Audi Q5 2.0 TFSI, cold start misfires", { AudiQ5.coldStart(carVin()) }),
    AUDI_Q5_AFTER_CLEAR("Audi Q5 2.0 TFSI, first start after clearing codes", { AudiQ5.coldStart(carVin(), AudiQ5.Misfires.AFTER_CLEAR) }),
    AUDI_Q5_BUSY_UNIT("Audi Q5 2.0 TFSI, engine unit answers \"wait\" first", { AudiQ5.coldStart(carVin(), udsResponsePending = 2) }),
    LEAF_2016("Nissan Leaf 30 kWh (2016), no OBD, battery unit only", { ElectricVehicles.leaf2016() }),
    LEAF_2019("Nissan Leaf 40 kWh (2019), SOH from the battery unit", { ElectricVehicles.leaf2019() }),
    KONA("Hyundai Kona Electric 64 kWh", { ElectricVehicles.konaElectric() }),
    IONIQ_5("Hyundai Ioniq 5 77 kWh (E-GMP, 192 cells)", { ElectricVehicles.ioniq5() }),
    ID4("VW ID.4 (MEB, 29-bit battery unit)", { ElectricVehicles.id4() }),
    TESLA_MODEL_3("Tesla Model 3 LR (broadcast CAN, new firmware)", { TeslaModel3.longRange() }),
    TESLA_MODEL_3_2020("Tesla Model 3 LR (broadcast CAN, 2020 firmware)", { TeslaModel3.longRange(TeslaModel3.EnergyLayout.BITS_11) }),
    MG5("MG5 Long Range (battery unit 7E5, cells by module)", { ChineseElectricVehicles.mg5() }),
    BYD_ATTO_3("BYD Atto 3 (battery unit 7E7, little-endian)", { ChineseElectricVehicles.atto3() }),
    GEOMETRY_C("Geely Geometry C (broadcast CAN, big-endian)", { ChineseElectricVehicles.geometryC() }),
    XPENG_G6("XPeng G6 (battery unit 704)", { ChineseElectricVehicles.xpengG6() }),
    ZOE("Renault Zoe ZE50 (no OBD, 29-bit battery unit)", { RenaultZoe.ze50() }),
    OCTAVIA_ROLLED_BACK("Skoda Octavia DSG 2011, cluster rolled back (98 000 vs 187 000 km)", { UsedCars.octaviaRolledBack() }),
    FOCUS_HONEST("Ford Focus 2015 automatic, mileage matches in all units", { UsedCars.focusHonest() }),
    ZEEKR_X("Zeekr X 2023 (owner report: VIN only, units 7E0/7E2/7E3/7E4)", { Zeekr.x() }),
    ZEEKR_X_F500_REFUSED("Zeekr X, guess: 22 F500 refused (7F 22 31)", { Zeekr.x(Zeekr.F500.REFUSED) }),
    ZEEKR_X_SLOW_BATTERY("Zeekr X, guess: battery unit like Volvo CMA, answers in 400 ms, 73 %", { Zeekr.x(Zeekr.F500.POSITIVE, slowBattery = true) }),
    ZEEKR_X_F500_POSITIVE("Zeekr X, guess: 22 F500 answered (62 F5 00 01 00 00 00)", { Zeekr.x(Zeekr.F500.POSITIVE) }),
    MONJARO_HIP("Geely Monjaro Hi-P (owner reports: 7E2 D005, 7E6/7E7 refuse)", { OwnerReportCars.monjaroHiP() }),
    VOYAH_FREE("Voyah Free PHEV (blank: units know nothing)", { OwnerReportCars.voyahFree() }),
    E_LAVIDA("VW e-Lavida (blank: units know nothing)", { OwnerReportCars.eLavida() }),
    ZEEKR_001("Zeekr 001 (battery unit like Volvo CMA, charge only)", { Zeekr.soc001() }),
}

/** The real VIN from local.properties when there is one. */
private fun carVin() = BuildInfo.CAR_VIN.ifBlank { "WAUZZZ8R0FA000000" }

data class UiState(
    val profile: AdapterProfile = AdapterProfiles.Genuine,
    val car: CarChoice = CarChoice.CAN,
    val transports: List<TransportKind> = TransportKind.entries,
    val enabled: Set<TransportKind> = transports.toSet(),
    val running: Boolean = false,
    val statuses: Map<TransportKind, ServerStatus> = emptyMap(),
    val bluetoothName: String? = null,
    val canRenameBluetooth: Boolean = false,
    val addresses: List<String> = emptyList(),
    /** Newest first. */
    val log: List<String> = emptyList(),
    /** What the connected app asked, unit by unit (see RequestStats). */
    val asked: List<String> = emptyList(),
)

/**
 * The emulator behind the screen: the chosen adapter and car, the running transports and the log. [scope] runs on
 * the main thread (viewModelScope on Android, MainScope on iOS); the sessions and the log are handled there.
 */
class Emulator(private val platform: Platform, private val scope: CoroutineScope) : ServerHost {
    private val _state = MutableStateFlow(
        UiState(
            transports = platform.transports,
            canRenameBluetooth = platform.canRenameBluetooth,
            addresses = platform.addresses(),
        ),
    )
    val state: StateFlow<UiState> = _state
    private var servers: List<LinkServer> = emptyList()

    /** The whole log of this run, oldest first: the screen shows only the newest lines. */
    private val fullLog = ArrayDeque<String>()

    /** Log lines come from the transports' threads and are added on the main one, in order. */
    private val lines = Channel<String>(Channel.UNLIMITED)

    init {
        scope.launch {
            for (line in lines) {
                fullLog.addLast(line)
                while (fullLog.size > MAX_SHARED) fullLog.removeFirst()
                _state.update { it.copy(log = (listOf(line) + it.log).take(MAX_LOG)) }
            }
        }
    }

    fun select(profile: AdapterProfile) = _state.update { it.copy(profile = profile) }

    fun select(car: CarChoice) = _state.update { it.copy(car = car) }

    fun toggle(kind: TransportKind) = _state.update {
        it.copy(enabled = if (kind in it.enabled) it.enabled - kind else it.enabled + kind)
    }

    /** Re-reads what may have changed while the app was in the background: name, addresses. */
    fun refresh() = _state.update {
        it.copy(bluetoothName = runCatching { platform.bluetoothName() }.getOrNull(), addresses = platform.addresses())
    }

    fun renameBluetooth() {
        runCatching { platform.renameBluetooth(_state.value.profile.bluetoothName) }
        refresh()
    }

    fun start() {
        if (_state.value.running) return
        fullLog.clear()
        _state.update { it.copy(log = emptyList(), asked = emptyList()) }
        val profile = _state.value.profile
        val statuses = mutableMapOf<TransportKind, ServerStatus>()
        servers = _state.value.transports.filter { it in _state.value.enabled }.mapNotNull { kind ->
            platform.server(kind, profile) { reason -> statuses[kind] = ServerStatus.Failed(reason) }
        }
        _state.update { it.copy(running = true, statuses = statuses, addresses = platform.addresses()) }
        servers.forEach { it.start(scope, this) }
    }

    fun stop() {
        servers.forEach { it.stop() }
        servers = emptyList()
        _state.update { it.copy(running = false, statuses = emptyMap()) }
    }

    /** The log and the summary of this run, for the share sheet. */
    fun share() = platform.share(shareText())

    override fun status(kind: TransportKind, status: ServerStatus) {
        _state.update { if (it.running) it.copy(statuses = it.statuses + (kind to status)) else it }
    }

    override fun log(kind: TransportKind, client: String, text: String) {
        // The same line to the computer: `adb logcat -s ElmEmulator` or the Xcode console follows a run
        platform.trace("${kind.name} $client: $text")
        lines.trySend("${platform.clock()} ${kind.name} $client: $text")
    }

    /** The log and the summary as text to share (the newest [MAX_SHARED] lines). */
    private fun shareText(): String =
        (listOf("What the app asked, unit by unit:") + _state.value.asked + "" + fullLog.toList()).joinToString("\n")

    override fun openSession(kind: TransportKind, client: String, send: suspend (ByteArray) -> Unit, drop: () -> Unit): ElmSession {
        val state = _state.value
        val stats = RequestStats()
        return ElmSession(
            scope,
            state.profile,
            state.car.create(),
            send = send,
            onEvent = { event ->
                when (event) {
                    is SessionEvent.Command -> {
                        stats.record(event.target, event.command, event.reply)
                        _state.update { it.copy(asked = stats.summary()) }
                        val to = if (event.command.startsWith("AT")) "" else "[${event.target}] "
                        log(kind, client, "$to${event.command} → ${event.reply.readable(event.command)}")
                    }
                    is SessionEvent.Dropped -> log(kind, client, "link dropped (${event.reason})")
                }
            },
            onDropped = drop,
        )
    }

    /** The reply without the echo and the prompt, lines separated by " | ". */
    private fun String.readable(command: String): String {
        val lines = split('\r', '\n').filter { it.isNotBlank() && it != ">" }
        return (if (lines.firstOrNull() == command) lines.drop(1) else lines).joinToString(" | ")
    }

    private companion object {
        const val MAX_LOG = 300

        /** About 600 KB of text: a whole deep scan fits, and a share sheet still carries it. */
        const val MAX_SHARED = 8000
    }
}
