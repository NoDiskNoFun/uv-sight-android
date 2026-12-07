package de.uvsight.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.TimeZone
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

const val APP_VERSION = "1.0"

/** Everything the screens show. Immutable; replaced on every change. */
data class AppState(
    val conn: ConnState = ConnState.OFF,
    val sightAsleep: Boolean = false,
    val autoReconnect: Boolean = false,
    val hello: HelloInfo? = null,
    val protoWarning: String? = null,
    val status: StatusInfo? = null,
    val bat: BatInfo? = null,
    val cfg: List<CfgItem>? = null,
    val cfgDirty: Boolean = false,
    val introduceSight: Boolean = false,     // a sight met for the first time: ask for its name and bow
    val cfgGaveUp: Boolean = false,
    val session: SessionInfo? = null,
    val level: LevelInfo? = null,
    val range: RangeInfo? = null,
    val setups: SetupsInfo? = null,
    val loginfo: LogInfo? = null,
    // training
    val entries: List<String> = emptyList(),
    val awaitingEnd: Boolean = false,
    val reconnecting: Boolean = false,
    val confirm: ConfirmPrompt? = null,
    val crash: CrashNotice? = null,       // the sight restarted unexpectedly: shown once as a pop-up with the report to share
    val lastEnd: EndMsg? = null,
    val lastAng: String = "",
    val distM: Int = 0,
    val distAuto: Boolean = false,
    // history
    val sessions: List<ArchiveSession> = emptyList(),
    val ends: Map<String, List<EndDetail>> = emptyMap(),
    val showHidden: Boolean = false,
    val autoCopy: Boolean = true,
    val syncLine: String = "",
    val copyProgress: String = "",
    val copyChoice: List<ArchiveSession>? = null,
    val afterClearCount: Int? = null,
    // settings
    val calStep: Int = 0,
    val calBusy: Boolean = false,
    val calError: String = "",
    // console
    val console: List<ConsoleLine> = emptyList(),
    val consoleEnabled: Boolean = false,
    val expert: Boolean = false,         // Settings → App and firmware → Expert settings: shows the settings for fine-tuning and troubleshooting
    val photoOnly: Boolean = false,      // the mode "Without a sight": no Bluetooth; the app keeps the sessions itself (scores typed or from photos)
    val localBow: Int? = null,           // without a sight: the bow type chosen in the app (Bow.*), null = not set
    val sight: SightInfo? = null,        // the sight of the current/last link, once it said hello
    val sights: List<SightInfo> = emptyList(),
    val preferredSightId: String? = null, // connect only to this sight (null = whichever is awake)
    val view: View = View.STATUS,
    // notifications / vibration
    val notif: NotifPrefs = NotifPrefs(),
    val rangeLive: RangeLive = RangeLive(),
    // photo scoring
    val photo: PhotoPrefs = PhotoPrefs(),
    val pendingHits: List<Hit>? = null,   // positions behind the current entries, if they came from a photo
    val pendingMatch: ShotMatch.Result? = null,   // which shot each of those arrows was, as matched on the photo
    val pendingMatchSrc: List<String>? = null,    // per arrow: sure / guess / coin / user
    val endShots: EndShots? = null,       // the sight's shots of the open end (answer to "shot list")
    val shotModel: ShotModelInfo? = null, // the sight's shot matching model (active setup)
    val shotCal: ShotCalInfo? = null,     // the sight's shot threshold calibration (null: firmware before 7.8)
    val suggestShotCal: Boolean = false,  // the shot count kept differing from the scored arrows: offer to calibrate anew
    val chooseSight: Boolean = false,     // Disconnect was tapped with several sights known: the Status tab shows the choice of sight again
    val trace: AimTrace? = null,          // the aim trace asked for with "shot trace"
    val hints: HintPrefs = HintPrefs(),
    val language: String = "",            // "" = the phone's language, else a pack code such as "de"
    val group: GroupPrefs = GroupPrefs(), // single / user / trainer, name, password, this app's id
    val game: GamePrefs = GamePrefs(),    // play mode: bests, streaks, badges, goals
    val badgeDefs: List<BadgeDef> = emptyList(),              // the archer's (or trainer's) own badge rules
    val sightBadges: Map<String, List<BadgeDef>> = emptyMap(), // rules fetched from sights, by sight id
    val earned: List<EarnedBadge> = emptyList(),              // what this archer earned; stays even when a rule goes
    val goals: List<GoalDef> = emptyList(),                   // the archer's own goals, shown on the Training tab
    val role: String = "none",            // this link on the connected sight: none / open / locked / user / trainer
    val rolePending: Boolean = false,     // trainer access requested, waiting for approval
    val primary: Boolean = true,          // false: another archer is connected, this app only reads
    val needsPassword: Boolean = false,   // the sight is locked and the app has no (or a wrong) password
    val groupInfo: GroupInfo? = null,
    val trainers: List<TrainerInfo> = emptyList(),
    val board: List<BoardEntry> = emptyList(),   // trainer: the sights in range, from their advertisements
    val visiting: String = "",            // trainer: progress of "set up all" / "collect all"
    val languages: List<Pair<String, String>> = emptyList(),   // available packs: code to name
) {
    val hasData get() = status != null
    fun cfgValue(k: String): Double? = cfg?.firstOrNull { it.k == k }?.v
    val currentSessionKey: String? get() = session?.key
    /** The connected sight has a UV LED (false for a sight built without it: light options are hidden). */
    val hasLed: Boolean get() = hello?.led != false
    val distNote: String get() = when {
        distAuto -> "detected"
        range?.estimated == true && distM > 0 -> "not learned yet"
        else -> ""
    }
}

/**
 * The application logic of the Nocked app, independent of Android: talks to the sight
 * through [Transport], keeps the archive in [KeyValueStore] and publishes [AppState].
 * All methods must be called on the dispatcher of [scope] (the main thread on Android).
 */
class SightController(
    private val scope: CoroutineScope,
    private val store: KeyValueStore,
    private val transport: Transport,
    private val ui: UiSink,
    private val clock: Clock = SystemClock,
    private val stableId: String? = null,   // this app's id from the phone (16 hex digits); random when the app gives none
) {
    companion object {
        const val STATUS_POLL_MS = 5000L
        const val CONSOLE_MAX = 400
        const val MAX_ARROWS = 40
        const val RECONNECT_TIMEOUT_MS = 10_000L
        const val AUTO_FAST_MS = 5000L
        const val AUTO_SLOW_MS = 20_000L
        const val AUTO_FAST_FOR = 2 * 60 * 1000L
        const val AUTO_GIVE_UP = 30 * 60 * 1000L
        const val DIST_PRESET_MS = 30 * 60 * 1000L
        val DIST_STEPS = listOf(5, 10, 15, 18, 20, 25, 30, 40, 50, 60, 70, 90)
        const val SYNC_MAX_RETRIES = 2
        const val CFG_MAX_RETRIES = 3
        const val DIST_KEY = "uvsight.dist"
        const val DIST_LAST_KEY = "uvsight.distLast"
        const val DIST_SESSION_KEY = "uvsight.distSession"
        const val TRAIN_KEY = "uvsight.training.v1"
        const val SHOW_HIDDEN_KEY = "uvsight.showHidden"
        const val HIDDEN_FETCHED_KEY = "uvsight.hiddenFetched"
        const val AUTOCOPY_KEY = "uvsight.autocopy"
        const val ONSIGHT_INIT_KEY = "uvsight.onsight.init"
        const val ENDS_BACKFILL_KEY = "uvsight.endsBackfill.v1"
        const val CONSOLE_KEY = "uvsight.console"
        const val EXPERT_KEY = "uvsight.expert"
        const val MODE_KEY = "uvsight.mode"
        const val LOCAL_BOW_KEY = "uvsight.localBow"
        const val PREFER_SIGHT_KEY = "uvsight.sight.prefer"
        const val PREFER_ADDRESS_KEY = "uvsight.ble.prefer"   // read by the Bluetooth layer: only this address is accepted
        const val NOTIF_KEY = "uvsight.notif"
        const val HINTS_KEY = "uvsight.hints"
        const val LANG_KEY = "uvsight.lang"
        const val PHOTO_KEY = "uvsight.photo"
        const val GROUP_KEY = "uvsight.group"
        const val SHOTCAL_HINT_ENDS = 5         // look at this many scored ends ...
        const val SHOTCAL_HINT_MISMATCHES = 3   // ... and offer a new calibration when this many differed from the shot count
        const val LOCK_SECRET_KEY = "uvsight.lockSecret"
        const val GAME_KEY = "uvsight.game"
        const val BADGES_KEY = "uvsight.badges.defs"
        const val EARNED_KEY = "uvsight.badges.earned"
        const val BADGES_SEEDED_KEY = "uvsight.badges.seeded"
        const val SIGHT_BADGES_PREFIX = "uvsight.badges.sight."
        const val GOALS_KEY = "uvsight.goals"
        const val GOALS_SEEDED_KEY = "uvsight.goals.seeded"
        const val VISIT_TIMEOUT_MS = 15_000L
        const val LOW_BAT_PCT = 15
    }

    val archive = Archive(store, clock)
    private val _state = MutableStateFlow(AppState())
    val state: StateFlow<AppState> = _state
    private val _events = MutableSharedFlow<CoreEvent>(extraBufferCapacity = 16)
    /** Notification-worthy events (session ended by the sight, low battery, charged). */
    val events: SharedFlow<CoreEvent> = _events
    private var lowBatWarned = false
    private val s get() = _state.value
    private inline fun set(f: AppState.() -> AppState) { _state.update { it.f() } }

    // ---- private state mirroring the web app ----
    private var helloWait: CompletableDeferred<Boolean>? = null
    private var authWait: CompletableDeferred<Boolean>? = null
    private var logEndWait: CompletableDeferred<Boolean>? = null
    private var groupAckWait: CompletableDeferred<Boolean>? = null
    private var trainerBuf: ArrayList<TrainerInfo>? = null
    private var badgeBuf: ArrayList<BadgeDef>? = null
    private val badgeJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    // Declared before the init block below: Kotlin initialises properties in order, and loadBadges() runs in init.
    // (Declared after it, they were still null there, decoding threw, and every restart lost the badges and goals.)
    private val badgeListSer = kotlinx.serialization.builtins.ListSerializer(BadgeDef.serializer())
    private val earnedSer = kotlinx.serialization.builtins.ListSerializer(EarnedBadge.serializer())
    private val goalListSer = kotlinx.serialization.builtins.ListSerializer(GoalDef.serializer())
    private var pollJob: Job? = null
    private var awaitJob: Job? = null
    private var cfgBuf: MutableList<CfgItem>? = null
    private var cfgN = 0
    private var cfgRetries = 0
    private var cfgRetryJob: Job? = null
    private var expectDefaults = false
    private var lastSentScores: List<String>? = null
    private var lastSentHits: List<Hit>? = null
    private var lastSentMatch: ShotMatch.Result? = null
    private val shotGs = HashMap<Pair<Int, Int>, Double>()   // (end, shot index) -> shock in g, from the live shot messages
    private var shotsBuf: EndShots? = null              // shot list being received (shotsStart .. shotsEnd)
    private var traceBuf: AimTrace? = null              // aim trace being received in parts ("trace" lines with k, n)
    private var shotItems: ArrayList<ShotInfo>? = null
    private var lastSentMatchSrc: List<String>? = null
    private var distPresetAt = 0L
    private var levelResyncJob: Job? = null
    private var autoReconnectJob: Job? = null
    private var autoStart = 0L
    private var connectJob: Job? = null
    private var pendingUseNew = false
    private var calBusy = false

    // sync
    private var syncEpoch: Long? = null
    private var inLogAnswer = false
    private var syncCount = 0
    private var syncGot = 0
    private var syncSince = 0L
    private var syncRetries = 0
    private var syncResync = false
    private var syncSeen: MutableSet<String>? = null
    private var endsSeen: MutableSet<String>? = null
    private var fullScan = false
    private var hiddenFetch = false
    private var backfill = ArrayList<ArchiveSession>()
    private var liveSlot: LiveSlot? = null
    private var autoCopyState: AutoCopy? = null
    private var copyState: CopyState? = null
    private var endPut: EndPut? = null
    private var pendingDel: PendingDel? = null

    private class LiveSlot(val epoch: Long?, val id: Long?, val stored: Boolean, val error: String?, val manual: Boolean)
    private class AutoCopy(val queue: List<ArchiveSession>) { var i = 0; var added = 0; var timer: Job? = null; var wait: Job? = null }
    private class CopyState { var phase = "keys"; val keys = HashSet<String>(); var queue: List<ArchiveSession> = emptyList(); var done = 0; var added = 0; var exists = 0; var timer: Job? = null }
    private class EndPut(val r: ArchiveSession, val list: List<EndDetail>, val done: () -> Unit) { var i = 0; var timer: Job? = null; var wait: Job? = null }
    private class PendingDel(val r: ArchiveSession, val timer: Job)

    init {
        // 3.3 repair of the web app: fetch the whole log once
        if (store.get("uvsight.logseq.repair") != "3.3") { archive.logSeq = 0; store.put("uvsight.logseq.repair", "3.3") }
        loadTraining()
        val notif = store.get(NOTIF_KEY)?.let { runCatching { kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(NotifPrefs.serializer(), it) }.getOrNull() } ?: NotifPrefs()
        val photo = store.get(PHOTO_KEY)?.let { runCatching { kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(PhotoPrefs.serializer(), it) }.getOrNull() } ?: PhotoPrefs()
        val hints = store.get(HINTS_KEY)?.let { runCatching { kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(HintPrefs.serializer(), it) }.getOrNull() } ?: HintPrefs()
        var group = store.get(GROUP_KEY)?.let { runCatching { kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(GroupPrefs.serializer(), it) }.getOrNull() } ?: GroupPrefs()
        if (group.id.length != 16) { group = group.copy(id = stableId?.takeIf { it.length == 16 } ?: newAppId()); store.put(GROUP_KEY, kotlinx.serialization.json.Json.encodeToString(GroupPrefs.serializer(), group)) }
        set { copy(group = group) }
        val game = store.get(GAME_KEY)?.let { runCatching { kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(GamePrefs.serializer(), it) }.getOrNull() } ?: GamePrefs()
        set { copy(game = game) }
        loadBadges()
        set { copy(distM = store.get(DIST_KEY)?.toIntOrNull() ?: 0, showHidden = store.get(SHOW_HIDDEN_KEY) == "1",
            autoCopy = store.get(AUTOCOPY_KEY) != "off", consoleEnabled = store.get(CONSOLE_KEY) == "1", expert = store.get(EXPERT_KEY) == "1", notif = notif, photo = photo,
            photoOnly = store.get(MODE_KEY) == "photo", localBow = store.get(LOCAL_BOW_KEY)?.toIntOrNull()?.takeIf { it in 0..3 }, sights = archive.sights(), preferredSightId = store.get(PREFER_SIGHT_KEY)?.takeIf { it.isNotEmpty() }, hints = hints) }
        if (s.photoOnly) set { copy(view = View.TRAINING) }
        // a remembered session belongs to the mode it was kept in
        if (s.session != null && s.session?.local != s.photoOnly) set { copy(session = null) }
        refreshHistory()
    }

    // ------------------------------------------------------------------ console / helpers
    private fun logConsole(text: String, kind: String = "") {
        set { copy(console = (console + ConsoleLine(text, kind)).takeLast(CONSOLE_MAX)) }
    }

    fun send(cmd: String) {
        logConsole("> " + consoleText(cmd), "in")
        rememberSetting(cmd)
        transport.send(cmd)
    }
    // ------------------------------------------------------------------ unexpected restarts of the sight
    private var pendingCrash: CrashInfo? = null
    private fun showCrash() {
        val c = pendingCrash ?: return
        pendingCrash = null
        val h = s.hello ?: return
        set { copy(crash = CrashNotice(c, h.fw, h.sightName, h.id, clock.now(), console.takeLast(CrashReport.CONSOLE_LINES))) }
    }
    /** The pop-up was closed (or the report shared): the sight stops reporting this restart as new. */
    fun crashClosed() {
        if (s.crash == null) return
        set { copy(crash = null) }
        if (s.conn == ConnState.CONNECTED) send("crash ok")
    }

    /** The console shows that a password was sent, never the password itself. */
    private fun consoleText(cmd: String): String {
        val l = cmd.trimStart().lowercase()
        return when {
            l.startsWith("auth ") -> "auth •••••• (" + (cmd.trim().length - 5) + ")"
            l.startsWith("group set ") && cmd.trim() != "group set -" -> "group set •••••• (" + (cmd.trim().length - 10) + ")"
            else -> cmd
        }
    }

    /** A random 16-digit hex id for this app (a signed APK will derive a stable one later). */
    private fun newAppId(): String = (1..16).map { "0123456789ABCDEF"[kotlin.random.Random.nextInt(16)] }.joinToString("")

    // ---- shared sight: the setting commands this app sent are kept per sight and replayed on connect ----
    private fun rememberSetting(cmd: String) {
        if (s.group.role == "single" || s.sight == null || s.conn != ConnState.CONNECTED) return
        val l = cmd.trim().lowercase()
        if (l.contains("cal")) return
        val isSetting = l.startsWith("mode ") || l.startsWith("level ") || l.startsWith("angle ") || l.startsWith("range signal ") || l.startsWith("set ") || l.startsWith("shot on") || l.startsWith("shot off")
        if (!isSetting) return
        val toks = l.split(' ')
        val key = if (toks.size > 1) toks.dropLast(1).joinToString(" ") else l
        updateSight { it.copy(settings = it.settings + (key to cmd.trim())) }
    }
    private fun replaySettings() {
        val si = s.sight ?: return
        if (s.group.role == "single" || !s.primary) return
        for (c in si.settings.values) { logConsole("> $c", "in"); transport.send(c) }
    }

    private fun toast(text: String, error: Boolean = false) = ui.toast(text, error)

    private fun tzOffsetMinutes(): Int = TimeZone.getDefault().getOffset(clock.now()) / 60_000

    // ------------------------------------------------------------------ link lifecycle
    /** The transport is connected and notifications are enabled. */
    fun onLinkUp() {
        leaving = false
        scope.launch {
            set { copy(conn = ConnState.CONNECTING) }
            val wait = CompletableDeferred<Boolean>()
            helloWait = wait
            val g = s.group
            send(if (g.role == "single") "app on" else "app on ${g.id} ${g.name.ifEmpty { "Archer" }.take(12)}")
            withTimeoutOrNull(4000) { wait.await() }
            if (helloWait === wait) helloWait = null
            if (!transport.connected) return@launch
            // a locked sight: give the password; without one the link stays up but only the greeting works
            if (s.hello?.role == "locked") {
                val pw = passwordFor()
                if (pw.isNotEmpty()) {
                    val aw = CompletableDeferred<Boolean>()
                    authWait = aw
                    send("auth $pw")
                    withTimeoutOrNull(4000) { aw.await() }
                    if (authWait === aw) authWait = null
                }
                if (s.role == "locked") { set { copy(needsPassword = true) }; toast(if (g.role == "single") tr("This sight is locked with a password this app does not know. See Settings → Mode.") else tr("This sight has a password. Enter it under Settings → Mode."), true) }
            }
            if (!transport.connected) return@launch
            setConn(ConnState.CONNECTED)
            send("time ${clock.now() / 1000} ${tzOffsetMinutes()}")
            val st = s
            if (st.distM > 0 && !st.distAuto && st.session?.active == true) send("dist ${st.distM}")
            if (st.role != "locked") replaySettings()
            autoLock()
            startPolling()
        }
    }

    fun onLinkDown() {
        cfgBuf = null; cfgRetries = 0; cfgRetryJob?.cancel(); savedCfg = null; shotGs.clear()
        setAwaiting(false)
        set { copy(confirm = null) }
        stopPolling()
        stopAutoCopy()
        fullScan = false; syncSeen = null; syncEpoch = null; inLogAnswer = false; syncRetries = 0
        lowBatWarned = false
        set { copy(rangeLive = RangeLive(), role = "none", rolePending = false, primary = true, groupInfo = null, trainers = emptyList()) }
        val wasConnected = s.conn == ConnState.CONNECTED
        setConn(ConnState.OFF)
        // a link the archer (or the trainer's visit) ended on purpose is not picked up again by itself
        if (wasConnected && !s.sightAsleep && !leaving) startAutoReconnect()
        leaving = false
    }
    /** The link is being ended on purpose: no automatic reconnect when it goes down. */
    private var leaving = false
    /**
     * Disconnect from the sight and stay disconnected until Connect or Reconnect is tapped (or scores are saved).
     * toChooser: the archer tapped Disconnect; with more than one sight known the Status tab then goes back to
     * its start, where the sight to connect to is chosen (with a single sight the last readings stay, with Reconnect).
     */
    fun disconnect(toChooser: Boolean = false) {
        if (toChooser && s.sights.size > 1) set { copy(chooseSight = true) }
        if (s.conn == ConnState.OFF) { stopAutoReconnect(); return }
        leaving = true
        stopAutoReconnect()
        transport.disconnect()
    }

    fun onLinkConnecting() { setConn(ConnState.CONNECTING) }

    private fun setConn(c: ConnState) {
        if (c == ConnState.CONNECTED) { stopAutoReconnect(); set { copy(sightAsleep = false) } }
        if (c != ConnState.OFF) set { copy(chooseSight = false) }     // connecting again: the choice is made
        set { copy(conn = c) }
    }

    /** "Connect" tapped: run the chooser / connect to the remembered device. */
    fun connect() { scope.launch { ensureConnected() } }
    fun reconnect() { stopAutoReconnect(); scope.launch { ensureConnected() } }
    /** Ask the connected sight to greet again, so role and password state are read fresh (e.g. after its lock was removed over USB). */
    fun greetAgain() {
        if (s.conn != ConnState.CONNECTED) { reconnect(); return }
        val g = s.group
        send(if (g.role == "single") "app on" else "app on ${g.id} ${g.name.ifEmpty { "Archer" }.take(12)}")
    }

    private suspend fun ensureConnected(): Boolean {
        if (s.conn == ConnState.CONNECTED) return true
        connectJob?.let { return s.conn == ConnState.CONNECTED }
        val job = scope.launch {
            val ok = try { transport.ensureConnected(RECONNECT_TIMEOUT_MS) } catch (e: Exception) { false }
            if (!ok && s.conn != ConnState.CONNECTED) {
                setConn(ConnState.OFF)
                toast(tr("Sight not reachable. Move the bow to wake it, then try again."), true)
            }
        }
        connectJob = job
        job.join()
        connectJob = null
        return s.conn == ConnState.CONNECTED
    }

    private suspend fun withConnection(action: () -> Unit): Boolean {
        if (s.conn != ConnState.CONNECTED) {
            set { copy(reconnecting = true) }
            val ok = ensureConnected()
            set { copy(reconnecting = false) }
            if (!ok) { toast(tr("Sight not reachable. Your scores are kept, tap again when you are in range."), true); return false }
        }
        action()
        return true
    }

    // ---- automatic reconnect after an unexpected loss (not when the sight sleeps) ----
    private fun startAutoReconnect() {
        set { copy(autoReconnect = true) }
        autoStart = clock.now()
        scheduleAutoReconnect(AUTO_FAST_MS)
    }
    private fun stopAutoReconnect() { autoReconnectJob?.cancel(); autoReconnectJob = null; set { copy(autoReconnect = false) } }
    private fun scheduleAutoReconnect(ms: Long) {
        autoReconnectJob?.cancel()
        autoReconnectJob = scope.launch { delay(ms); autoReconnectTry() }
    }
    private var appVisible = true
    fun onAppVisible(visible: Boolean) { appVisible = visible; if (visible && s.autoReconnect) scheduleAutoReconnect(0) }
    private suspend fun autoReconnectTry() {
        if (!s.autoReconnect || s.conn == ConnState.CONNECTED) return
        val elapsed = clock.now() - autoStart
        if (elapsed > AUTO_GIVE_UP) { stopAutoReconnect(); toast(tr("Could not reach the sight for 30 min. Tap Reconnect when it is near.")); return }
        if (appVisible && !s.reconnecting) {
            val ok = try { transport.ensureConnected(RECONNECT_TIMEOUT_MS) } catch (e: Exception) { false }
            if (ok || s.conn == ConnState.CONNECTED) return
            setConn(ConnState.OFF)
        }
        if (s.autoReconnect) scheduleAutoReconnect(if (elapsed < AUTO_FAST_FOR) AUTO_FAST_MS else AUTO_SLOW_MS)
    }

    // ------------------------------------------------------------------ incoming lines
    fun onLine(line: String) {
        if (!line.startsWith("{")) { logConsole(line, "raw"); return }
        val m = Msg.parse(line) ?: run { logConsole(line, "err"); return }
        logConsole(line, if (m.t == "err") "err" else "")
        when (m.t) {
            "hello" -> {
                val h = m.toHello()
                set { copy(shotCal = null) }
                set { copy(hello = h, protoWarning = when {
                    h.proto == PROTO_EXPECTED -> null
                    h.proto < PROTO_EXPECTED -> "The sight's firmware is older than this app. Please update the firmware on the sight."
                    else -> "This app is older than the sight's firmware. Please update the app."
                }) }
                // Everything onLinkUp reads (the sight, its role) is set before the greeting is reported complete:
                // on the app's Main.immediate dispatcher complete() resumes onLinkUp right here, inline.
                h.id?.let { onSightIdentified(it, h.sightName, h.bow) }
                pendingCrash = h.crash?.takeIf { it.fresh }   // shown once the link is unlocked, so "crash ok" is accepted
                set { copy(role = h.role, rolePending = h.pending, primary = h.primary, needsPassword = h.role == "locked" && passwordFor().isEmpty()) }
                helloWait?.complete(true); helloWait = null
                if (h.role != "locked") afterUnlocked()
            }
            "auth" -> {
                val a = m.toAuth()
                set { copy(role = a.role, rolePending = a.pending, needsPassword = !a.ok) }
                authWait?.complete(a.ok); authWait = null
                if (a.ok) afterUnlocked() else toast(tr("The sight refused the password."), true)
            }
            "group" -> { val gi = m.toGroup(); set { copy(groupInfo = gi, hello = hello?.copy(pw = gi.pw), role = m.str("role") ?: role, rolePending = m.bool("pending") ?: rolePending) } }
            "trainersStart" -> trainerBuf = ArrayList()
            "trainer" -> trainerBuf?.add(m.toTrainer())
            "trainersEnd" -> { trainerBuf?.let { set { copy(trainers = it.toList()) } }; trainerBuf = null }
            "badgesStart" -> badgeBuf = ArrayList()
            "badgeItem" -> badgeBuf?.add(m.toBadgeDef())
            "badgesEnd" -> {
                val list = badgeBuf?.toList(); badgeBuf = null
                val sightId = s.sight?.id
                if (list != null && sightId != null) {
                    store.put(SIGHT_BADGES_PREFIX + sightId, badgeJson.encodeToString(badgeListSer, list))
                    set { copy(sightBadges = sightBadges + (sightId to list)) }
                    if (s.group.role == "trainer" && s.role == "trainer") pushBadgesToSight() else updateEarned(null)
                }
            }
            "status" -> {
                val st = m.toStatus()
                set { copy(status = st) }
                if (!lowBatWarned && st.pct < LOW_BAT_PCT && st.chg == "no USB" && s.conn == ConnState.CONNECTED) { lowBatWarned = true; _events.tryEmit(CoreEvent.LowBattery(st.pct)) }
            }
            "bat" -> set { copy(bat = m.toBat()) }
            "cfgStart" -> { cfgBuf = ArrayList(); cfgN = m.int("n") ?: 0 }
            "cfgItem" -> cfgBuf?.add(m.toCfgItem())
            "cfgEnd" -> {
                val buf = cfgBuf
                if (buf != null && buf.size == cfgN) {
                    set { copy(cfg = buf.toList(), cfgGaveUp = false) }
                    cfgRetries = 0; cfgRetryJob?.cancel()
                    if (expectDefaults) { expectDefaults = false; set { copy(cfgDirty = cfgDiffers(buf)) } }
                    else if (!s.cfgDirty) savedCfg = buf.associate { it.k to it.v }
                } else if (s.cfg == null) requestCfg()
                cfgBuf = null
            }
            "session" -> {
                val ses = m.toSession()
                set { copy(session = ses) }
                archive.rememberStart(ses)
                if (!checkNewSession(ses)) adoptSightDistance(ses)
                saveTraining()
            }
            "level" -> set { copy(level = m.toLevel()) }
            "shot" -> {
                val ang = m.dbl("ang"); val cant = m.dbl("cant")
                // the shock of this shot, kept until the end's shot list arrives (the list itself carries none)
                val g = m.dbl("g"); val endNo = m.int("end"); val k = m.int("endShots")
                if (g != null && endNo != null && k != null && k > 0) shotGs[endNo to k - 1] = g
                val txt = listOfNotNull(ang?.let { "angle ${fmt(it, 2)}°" }, cant?.let { "cant ${fmt(it, 1)}°" }).joinToString(", ")
                set {
                    val st = status?.let { if (m.dbl("g") != null) it.copy(lastShotG = m.dbl("g"), lastShotClip = m.bool("clip") ?: false) else it }
                    val se = session?.copy(active = true, end = m.int("end") ?: session.end, endShots = m.int("endShots") ?: session.endShots, shots = m.int("total") ?: session.shots)
                    copy(lastAng = txt, status = st, session = se, endShots = null)
                }
                saveTraining()
            }
            "end" -> {
                val e = m.toEnd()
                set { copy(lastEnd = e, endShots = null) }
                noteEndForShotCal(e.valid)
                val teach = if (e.valid && lastSentHits != null && lastSentMatch != null && lastSentMatchSrc != null) ShotMatch.teachLine(e.n, lastSentHits!!, lastSentMatch!!.shotOf, lastSentMatchSrc!!) else null
                recordEnd(e)
                if (teach != null) send(teach)
                if (s.awaitingEnd) { set { copy(entries = emptyList(), pendingHits = null, pendingMatch = null, pendingMatchSrc = null) }; setAwaiting(false) }
                if (e.valid) toast(tr("End {n} saved: {sum} points", "n" to e.n, "sum" to e.sum)) else toast(tr("End {n} marked invalid", "n" to e.n))
                saveTraining()
            }
            "confirm" -> { endMismatch = true; setAwaiting(false); val c = m.toConfirm(); set { copy(confirm = ConfirmPrompt(c.end, c.counted, c.entered, c.split || c.entered < c.counted)) } }
            "discarded" -> { setAwaiting(false); toast(tr("Not saved. Correct the scores and save again.")) }
            "sessionEnd" -> {
                set { copy(entries = emptyList(), lastEnd = null, pendingHits = null) }
                setAwaiting(false)
                if (!m.has("epoch")) { liveSlot = null; toast(tr("Empty session, nothing saved.")) }
                else liveSlot = LiveSlot(m.long("epoch"), m.long("id"), m.bool("stored") ?: false, m.str("error"), m.bool("manual") ?: true)
                send("shots")
                saveTraining()
            }
            "logStart" -> {
                syncEpoch = m.long("epoch"); inLogAnswer = true
                syncEpoch?.let { e -> s.sight?.let { si -> if (e !in si.epochs) updateSight { it.copy(epochs = it.epochs + e) }; archive.tagSight(e, si.id) } }
                syncCount = 0; syncGot = 0
                syncSince = m.long("since") ?: archive.logSeq
                syncSeen = HashSet(); endsSeen = HashSet()
                syncResync = (m.long("last") ?: Long.MAX_VALUE) < archive.logSeq
            }
            "slot" -> {
                val sl = m.toSlot()
                val ls = liveSlot
                if (!inLogAnswer && ls != null && sl.epoch == ls.epoch && sl.id == ls.id) { handleLiveSlot(sl); return finish() }
                copyState?.let { if (it.phase == "keys") it.keys.add("${sl.epoch}-${sl.id}") }
                if (!inLogAnswer) { archive.archiveSlot(sl.epoch, sl, false, s.sight?.id, bow()); refreshHistory(); return finish() }
                syncGot++
                syncSeen?.add("${sl.epoch ?: syncEpoch}-${sl.id}")
                if (archive.archiveSlot(sl.epoch ?: syncEpoch, sl, hiddenFetch, s.sight?.id, bow())) syncCount++
                refreshHistory()
            }
            "endrec" -> { val e = m.toEndRec(); if (inLogAnswer) syncGot++; endsSeen?.add("${e.epoch}-${e.id}"); archive.mergeEndRec(e); refreshHistory() }
            "logEnd" -> { onLogEnd(m); logEndWait?.complete(true); logEndWait = null }
            "loginfo" -> set { copy(loginfo = m.toLogInfo()) }
            "range" -> set { copy(range = m.toRange()) }
            "shotsStart" -> { shotsBuf = m.toShotsStart(); shotItems = ArrayList() }
            "shotItem" -> shotItems?.add(m.toShotInfo())
            "shotsEnd" -> {
                val frame = shotsBuf; val items = shotItems ?: emptyList<ShotInfo>()
                shotsBuf = null; shotItems = null
                if (frame != null) {
                    val withG = items.mapIndexed { i, sh -> if (sh.g == null) sh.copy(g = shotGs[frame.end to i]) else sh }
                    val list = frame.copy(shots = withG)
                    val open = s.session?.takeIf { it.active }?.end
                    if (open != null && frame.end == open) set { copy(endShots = list) }
                    else s.currentSessionKey?.let { key -> archive.setEndShots(key, frame.end, withG); refreshHistory() }
                }
            }
            "shotModel" -> set { copy(shotModel = m.toShotModel()) }
            // answer to "crash" (typed in the console): a restart not shown yet gets its pop-up as well
            "crashinfo" -> m.obj("crash")?.toCrash()?.takeIf { it.fresh && s.crash == null }?.let { pendingCrash = it; showCrash() }
            "shotcal" -> {
                val c = m.toShotCal(); val before = s.shotCal
                set { copy(shotCal = c) }
                // a new state (a calibration started or ended) starts the watch for mismatching ends afresh: what differed before says nothing about the new threshold
                if (before != null && before.state != c.state) { recentMismatch.clear(); endMismatch = false }
                // the calibration just ended (after enough shots, or failed): say so and read the settings anew, the threshold changed
                if (before?.state == "running" && c.state == "done") { toast(tr("Shot threshold calibrated: {thr} g", "thr" to fmt(c.thr ?: c.cur ?: 0.0, 1))); requestCfg() }
                else if (before?.state == "running" && c.state == "failed") toast(tr("The shot threshold could not be calibrated: shots and other impacts were not clearly apart. See Settings → Shot detection."), true)
            }
            "trace" -> {
                // the sight sends a trace as lines of a few samples each: k = index of the first, n = the whole trace
                val part = m.toTrace(); val k = m.int("k") ?: 0; val n = m.int("n") ?: part.ms.size
                val prev = traceBuf
                val buf = if (k == 0 || prev == null || prev.end != part.end || prev.i != part.i || prev.ms.size != k) part
                          else prev.copy(ms = prev.ms + part.ms, pitch = prev.pitch + part.pitch, cant = prev.cant + part.cant)
                traceBuf = buf
                if (buf.ms.size >= n) { traceBuf = null; set { copy(trace = buf) } }
            }
            "setupsStart" -> setupBuf = SetupsInfo(m.int("active") ?: 0, emptyList())
            "setupItem" -> setupBuf?.let { setupBuf = it.copy(list = it.list + m.toSetupItem()) }
            "setupsEnd" -> setupBuf?.let { b ->
                set { copy(setups = b) }
                val names = archive.setupNames().toMutableMap()
                for (it in b.list) names[it.id.toString()] = it.name
                archive.saveSetupNames(names)
                setupBuf = null
            }
            "ack" -> onAck(m)
            "cal" -> onCal(m.toCal())
            "event" -> when (m.str("e")) {
                "idle" -> { set { copy(sightAsleep = true) }; toast(tr("Bow at rest. The sight went to sleep.")) }
                "lowbat" -> { toast(tr("Battery empty. LED is off until you charge."), true); lowBatWarned = true; _events.tryEmit(CoreEvent.LowBattery(s.status?.pct ?: 0)) }
                "charge" -> { val st = m.str("state") ?: ""; toast(chargeLabel(st)); if (st == "full") _events.tryEmit(CoreEvent.ChargeFull) }
                "range" -> set { copy(rangeLive = RangeLive(m.str("warn") ?: "", m.bool("ok") ?: false)) }
            }
            "err" -> {
                if (copyState?.phase == "put") copyOnAck("error", null, null)
                if (s.awaitingEnd) setAwaiting(false)
                if (m.str("code") == "auth") set { copy(needsPassword = true, role = "locked") }
                groupAckWait?.complete(false); groupAckWait = null
                pendingAutoPw = null
                if (m.str("code") != "auth") toast(m.str("text") ?: tr("Error"), true)
            }
        }
    }
    private fun finish() {}

    /** The link may talk now (no password, or it was accepted): sync, the sight's badges, and a trainer-to-be asks for access. */
    private fun afterUnlocked() {
        showCrash()
        scope.launch { delay(1500); autoSync() }
        if (s.group.role != "single" && (s.game.enabled || s.group.role == "trainer")) send("badge list")
        val g = s.group
        if (g.role == "trainer" && s.role == "user" && !s.rolePending) send("group request")
    }
    /**
     * The lock of an own sight, checked once the link is up (and again after the introduction). On by default:
     * an introduced sight that is not locked gets the app's password, unless the archer removed the lock from it
     * on purpose; a sight still locked with a password the archer typed in an earlier version of the app gets it
     * replaced by one the app makes up, so no password of the archer's own travels over the air again.
     */
    private fun autoLock() {
        val si = s.sight ?: return
        val g = s.group
        if (g.role != "single" || s.conn != ConnState.CONNECTED || s.role == "locked" || pendingAutoPw != null) return
        // locked with a password this app does not derive (typed in an earlier version, or just accepted): move it to the derived one
        if (s.hello?.pw == true && si.autoPw == null && g.password.isNotEmpty()) lockSight(quiet = true)
        // not locked yet and set up: lock by default, unless the lock was removed on purpose
        else if (s.hello?.pw == false && si.introduced && !si.lockOff) lockSight(quiet = true)
    }

    // ------------------------------------------------------------------ shot threshold calibration
    private var endMismatch = false                    // the sight asked about the open end: counted shots and scored arrows differ
    private val recentMismatch = ArrayList<Boolean>()  // the last scored ends of this session: did they differ?
    private var mismatchSession: String? = null
    private var suggestedSession: String? = null
    /** An end was closed. When 3 of the last 5 scored ends differed from the shot count, the threshold no longer fits: offer to calibrate (once per session). */
    private fun noteEndForShotCal(valid: Boolean) {
        val key = s.currentSessionKey
        if (key != mismatchSession) { recentMismatch.clear(); mismatchSession = key }
        val differed = endMismatch; endMismatch = false
        if (!valid) return
        recentMismatch.add(differed)
        while (recentMismatch.size > SHOTCAL_HINT_ENDS) recentMismatch.removeAt(0)
        val cal = s.shotCal ?: return
        if (cal.state == "running" || cal.state == "none" || key == null || key == suggestedSession) return
        if (recentMismatch.count { it } >= SHOTCAL_HINT_MISMATCHES) { suggestedSession = key; set { copy(suggestShotCal = true) } }
    }
    /** Calibrate the shot threshold anew: the sight collects from now on and sets the threshold when the session ends. */
    fun shotCalStart() { set { copy(suggestShotCal = false) }; send("shot cal start") }
    fun shotCalCancel() { send("shot cal cancel") }
    fun dismissShotCalHint() { set { copy(suggestShotCal = false) } }

    // ------------------------------------------------------------------ own sight: the lock
    //
    // In single mode the sight is locked with a password the app derives from a secret kept once on this phone
    // and the sight's own id. The app never stores the password itself: it recomputes it whenever it needs it, so
    // a sight the app locked can always be opened again, even if a write was lost. (Sights locked by an earlier
    // version with a random, stored password still open through that stored value, and are moved to the derived
    // one the next time they are locked.) A sight locked by another phone, or whose derived password no longer
    // fits, asks for the old password once, or is cleared over USB with "group clear".
    private val lockAlphabet = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
    /** This phone's lock secret (32 bytes, hex), made once and kept; a reinstall makes a new one. */
    private fun lockSecret(): ByteArray {
        val hex = store.get(LOCK_SECRET_KEY) ?: run {
            val b = ByteArray(32); java.security.SecureRandom().nextBytes(b)
            val h = b.joinToString("") { "%02x".format(it) }; store.put(LOCK_SECRET_KEY, h); h
        }
        return ByteArray(hex.length / 2) { ((Character.digit(hex[it * 2], 16) shl 4) + Character.digit(hex[it * 2 + 1], 16)).toByte() }
    }
    /** The lock password for a sight: the same every time for this phone and this sight, never sent or stored. */
    private fun deriveLockPw(sightId: String): String {
        val mac = javax.crypto.Mac.getInstance("HmacSHA256")
        mac.init(javax.crypto.spec.SecretKeySpec(lockSecret(), "HmacSHA256"))
        val d = mac.doFinal(sightId.toByteArray(Charsets.UTF_8))
        return (0 until 20).map { lockAlphabet[(d[it].toInt() and 0xFF) % lockAlphabet.length] }.joinToString("")
    }
    /** The password to give the connected sight: in single mode the one for it (an old stored one, else the derived one), else the group's. */
    private fun passwordFor(): String {
        if (s.group.role != "single") return s.group.password
        // the sight that greeted on this link (s.sight may still be the one of an earlier link)
        val id = s.hello?.id ?: s.sight?.id ?: return ""
        val si = s.sight?.takeIf { it.id == id } ?: archive.sights().firstOrNull { it.id == id }
        // a stored password (an old random one per sight, or a typed one from before the lock) is tried first; else the derived one
        return si?.autoPw ?: s.group.password.ifEmpty { deriveLockPw(id) }
    }
    /** The password being set on the sight ("-" = being removed), until the sight confirms it. */
    private var pendingAutoPw: String? = null
    /** The lock is being set by the app itself (first setup, replacing an old password): no notice when it is done. */
    private var pendingQuiet = false
    /**
     * Lock the connected sight so that it answers only to this phone, with the derived password. On a sight
     * already locked with a password this phone knows (an old stored one, or a typed one just accepted) this
     * replaces it with the derived one.
     */
    fun lockSight(quiet: Boolean = false) {
        if (s.conn != ConnState.CONNECTED) { if (!quiet) toast(tr("Connect to the sight first."), true); return }
        val si = s.sight ?: return
        pendingQuiet = quiet
        pendingAutoPw = deriveLockPw(si.id)
        updateSight { it.copy(lockOff = false) }
        send("group set ${pendingAutoPw}")
    }
    /** Remove the lock from the connected sight; the sight stays unlocked until you lock it again. */
    fun unlockSight() {
        if (s.conn != ConnState.CONNECTED) { toast(tr("Connect to the sight first."), true); return }
        pendingQuiet = false
        pendingAutoPw = "-"
        updateSight { it.copy(lockOff = true) }
        send("group set -")
    }
    /** A sight locked with a password this app does not derive (an earlier version, or another phone): give it once; the app then replaces it with its own. */
    fun unlockWith(pw: String) {
        val p = pw.trim()
        if (p.isEmpty()) return
        setGroup(s.group.copy(password = p))
        if (s.conn == ConnState.CONNECTED && s.role == "locked") send("auth $p")
    }

    // ------------------------------------------------------------------ shared sight
    fun setGroup(p: GroupPrefs) {
        val g = p.copy(id = if (p.id.length == 16) p.id else s.group.id, name = p.name.trim().take(12), password = p.password.trim())
        store.put(GROUP_KEY, kotlinx.serialization.json.Json.encodeToString(GroupPrefs.serializer(), g))
        set { copy(group = g) }
    }
    /** Set (or with "-" remove) the password on the connected sight; the first password makes this app its trainer. */
    fun groupSetPassword(pw: String) { if (s.conn != ConnState.CONNECTED) { toast(tr("Connect to the sight first."), true); return }; send("group set ${pw.trim().ifEmpty { "-" }}") }
    fun groupRequest() { send("group request") }
    fun groupApprove(id: String) { send("group approve $id") }
    fun groupRemove(id: String) { send("group remove $id") }
    fun requestTrainers() { send("group trainers") }
    fun requestGroup() { send("group") }
    fun endSessionOnSight() { send("shots stop") }
    fun setBoard(list: List<BoardEntry>) = set { copy(board = list) }
    /** Leave the sight a trainer visited; no automatic reconnect afterwards. */
    fun leaveSight() = disconnect()

    /** A trainer's short visit of one sight: connect, do the thing once the role is known, disconnect. */
    suspend fun visit(address: String, action: suspend () -> Unit): Boolean {
        stopAutoReconnect()
        if (s.conn != ConnState.OFF) { transport.disconnect(); delay(500) }
        val ok = try { transport.connectTo(address, VISIT_TIMEOUT_MS) } catch (e: Exception) { false }
        if (!ok) return false
        val t0 = clock.now()
        while (s.conn != ConnState.CONNECTED && clock.now() - t0 < VISIT_TIMEOUT_MS) delay(100)
        if (s.conn != ConnState.CONNECTED) { transport.disconnect(); return false }
        try { action() } finally { delay(300); transport.disconnect() }
        return true
    }
    /** Trainer: visit this sight and stay (the board's detail view); the caller disconnects with leaveSight(). */
    fun connectBoardEntry(address: String) {
        scope.launch {
            stopAutoReconnect()
            if (s.conn != ConnState.OFF) { transport.disconnect(); delay(500) }
            val ok = try { transport.connectTo(address, VISIT_TIMEOUT_MS) } catch (e: Exception) { false }
            if (!ok) toast(tr("Sight not reachable. Move the bow to wake it, then try again."), true)
        }
    }
    /** Trainer: give every sight in range the group's password (new sights only) and become its trainer. */
    fun setupAllSights(entries: List<BoardEntry>) {
        val pw = s.group.password
        if (pw.length < 4) { toast(tr("Set a password of at least 4 characters under Settings → Mode first."), true); return }
        scope.launch {
            var done = 0; var skipped = 0; var failed = 0
            for ((i, e) in entries.withIndex()) {
                set { copy(visiting = tr("Setting up {i} of {n}: {name}", "i" to i + 1, "n" to entries.size, "name" to e.label)) }
                val ok = visit(e.address) {
                    if (s.hello?.pw == true) { if (s.role == "trainer") skipped++ else { if (s.role == "user" && !s.rolePending) send("group request"); skipped++ } }
                    else {
                        val w = CompletableDeferred<Boolean>(); groupAckWait = w
                        send("group set $pw")
                        if (withTimeoutOrNull(4000) { w.await() } == true) done++ else failed++
                    }
                    // the badge set follows once the sight listed its own (badgesEnd pushes the differences)
                    if (s.role == "trainer" && s.badgeDefs.isNotEmpty()) { send("badge list"); delay(2500) }
                }
                if (!ok) failed++
            }
            set { copy(visiting = "") }
            toast(tr("Set up {done}, already done {skipped}, not reachable {failed}", "done" to done, "skipped" to skipped, "failed" to failed))
        }
    }
    /** Trainer: fetch the sessions of every sight in range. */
    fun collectAllSights(entries: List<BoardEntry>) {
        scope.launch {
            var got = 0; var failed = 0
            for ((i, e) in entries.withIndex()) {
                set { copy(visiting = tr("Collecting {i} of {n}: {name}", "i" to i + 1, "n" to entries.size, "name" to e.label)) }
                val before = archive.sessions().size
                val ok = visit(e.address) {
                    if (s.role == "locked") return@visit
                    val w = CompletableDeferred<Boolean>(); logEndWait = w
                    fullScan = false; send("log since 0")
                    withTimeoutOrNull(20_000) { w.await() }
                }
                if (ok) got += archive.sessions().size - before else failed++
            }
            set { copy(visiting = "") }
            refreshHistory()
            toast(tr("{got} new sessions collected, {failed} sights not reachable", "got" to got, "failed" to failed))
        }
    }
    private var setupBuf: SetupsInfo? = null

    fun chargeLabel(c: String) = when (c) { "charging" -> "Charging"; "full" -> "Charged, cable connected"; "no USB" -> "On battery"; else -> c }

    private fun onAck(m: Msg) {
        when (m.str("cmd")) {
            "set" -> { val k = m.str("k"); val v = m.dbl("v"); set { val c = cfg?.map { if (it.k == k && v != null) it.copy(v = v) else it }; copy(cfg = c, cfgDirty = c == null || cfgDiffers(c)) } }
            "save" -> { savedCfg = s.cfg?.associate { it.k to it.v }; set { copy(cfgDirty = false) }; toast(tr("Settings saved on the sight")) }
            "mode" -> set { copy(status = status?.copy(mode = m.str("mode") ?: "auto")) }
            "setup" -> if (m.bool("ok") == true && m.has("id") && pendingUseNew) { pendingUseNew = false; send("setup use ${m.int("id")}") }
            "put" -> if (!autoCopyOnAck(m)) copyOnAck(m.str("result"), m.long("epoch"), m.long("id"))
            "putend" -> endPutOnAck()
            "del" -> delOnAck(m)
            "clear" -> { send("log info"); if (m.bool("ok") != true) toast(tr("Could not delete the sessions on the sight."), true) else afterClear(m.int("count") ?: 0) }
            "dfu" -> toast(tr("The sight now shows up as a drive on your computer. Copy the new firmware onto it."))
            "factory" -> if (m.bool("ok") == true) afterFactory()
            "name" -> { val n = m.str("name") ?: ""; if (s.sight != null) { updateSight { it.copy(name = n) }; toast(if (n.isEmpty()) tr("Name removed from the sight") else tr("Sight named {n}", "n" to n)) } }
            "group" -> {
                groupAckWait?.complete(true); groupAckWait = null
                when (m.str("what")) {
                    "set" -> {
                        val pending = pendingAutoPw; pendingAutoPw = null
                        val locked = m.bool("pw") == true
                        set { copy(hello = hello?.copy(pw = locked)) }
                        if (pending != null && s.sight != null) {
                            // the lock password is derived from now on, so nothing is kept here; an old stored one is dropped
                            updateSight { it.copy(autoPw = null) }
                            if (s.group.role == "single" && s.group.password.isNotEmpty()) setGroup(s.group.copy(password = ""))
                            // what the app did by itself needs no notice; a tap on Lock or Remove the lock gets its answer
                            if (!pendingQuiet) toast(if (locked) tr("The sight is locked to this phone. The app can open it again by itself.") else tr("The lock is removed from the sight."))
                            pendingQuiet = false
                        } else toast(if (locked) tr("Password set on the sight.") else tr("Password removed from the sight."))
                    }
                    "request" -> toast(if (m.bool("pending") == true) tr("Trainer access requested. A trainer has to approve it.") else tr("You are a trainer on this sight."))
                    "approve" -> toast(tr("Trainer approved."))
                    "remove" -> toast(tr("Removed."))
                }
                send("group")
            }
            "badge" -> {}                                          // the sight sends its list after every change
        }
    }

    // ------------------------------------------------------------------ status polling
    private fun startPolling() {
        stopPolling()
        pollJob = scope.launch {
            while (true) {
                delay(STATUS_POLL_MS)
                val st = s
                if (st.conn == ConnState.CONNECTED && (st.view == View.STATUS || st.view == View.SETTINGS) && st.confirm == null && appVisible) send("status")
            }
        }
    }
    private fun stopPolling() { pollJob?.cancel(); pollJob = null }

    /** A tab was opened: same requests as the web app makes on a tab switch. */
    fun setView(v: View) {
        set { copy(view = v) }
        val st = s
        val idle = st.conn == ConnState.CONNECTED && st.confirm == null && !st.awaitingEnd
        when (v) {
            View.STATUS -> if (st.conn == ConnState.CONNECTED && st.confirm == null) send("status")
            View.TRAINING -> if (idle) send("shots")
            View.HISTORY -> if (idle) { requestLog(); fetchHiddenOnce() }
            View.SETTINGS -> if (idle) { send("level"); send("log info"); if (st.cfg != null) send("get") else { cfgRetries = 0; requestCfg() } }
            View.CONSOLE -> {}
        }
    }

    // ------------------------------------------------------------------ training
    private fun saveTraining() {
        val st = s
        val json = kotlinx.serialization.json.Json { encodeDefaults = true }
        val ses = st.session?.takeIf { it.active }
        store.put(TRAIN_KEY, json.encodeToString(TrainingSave.serializer(), TrainingSave(st.entries, ses)))
    }
    private fun loadTraining() {
        val t = store.get(TRAIN_KEY)?.let { runCatching { kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(TrainingSave.serializer(), it) }.getOrNull() } ?: return
        set { copy(entries = t.entries, session = t.session?.takeIf { it.active }) }
    }
    @kotlinx.serialization.Serializable
    private class TrainingSave(val entries: List<String> = emptyList(), val session: SessionInfo? = null)

    fun pushEntry(v: String) {
        if (s.entries.size >= MAX_ARROWS || s.awaitingEnd || s.reconnecting) return
        set { copy(entries = entries + v, pendingHits = null, pendingMatch = null, pendingMatchSrc = null) }     // edited by hand: positions no longer match
        saveTraining()
    }
    fun undoEntry() { set { copy(entries = entries.dropLast(1), pendingHits = null, pendingMatch = null, pendingMatchSrc = null) }; saveTraining() }

    /** Scores from a photo: rings as entries plus the positions behind them. */
    fun applyPhotoScores(rings: List<Int>, hits: List<Hit>?, match: ShotMatch.Result? = null, matchSrc: List<String>? = null) {
        if (s.awaitingEnd || s.reconnecting) return
        val ok = hits != null && hits.size <= MAX_ARROWS && match != null && matchSrc != null && match.shotOf.size == hits.size
        set { copy(entries = rings.take(MAX_ARROWS).map { Scoring.entry(it) }, pendingHits = hits?.take(MAX_ARROWS), pendingMatch = if (ok) match else null, pendingMatchSrc = if (ok) matchSrc else null) }
        saveTraining()
    }
    fun setPhotoPrefs(p: PhotoPrefs) {
        store.put(PHOTO_KEY, kotlinx.serialization.json.Json.encodeToString(PhotoPrefs.serializer(), p))
        set { copy(photo = p) }
        if (s.conn == ConnState.CONNECTED) updateSight { it.copy(face = p.face, arrowMm = p.arrowMm) }
    }

    // ------------------------------------------------------------------ sights
    /** Bluetooth address of the current link, set by the transport before the sight says hello. */
    var linkAddress: String? = null
    /** The addresses of the sights this app has met: with any known, "whichever is awake" connects to those only. */
    fun knownAddresses(): Set<String> = s.sights.mapNotNull { it.address }.toSet()
    /** The sight chosen in the pairing dialog: connect to it now and, once it has introduced itself, prefer it. */
    private var pairAddress: String? = null
    fun pairSight(address: String) { pairAddress = address; connectBoardEntry(address) }

    /** The sight introduced itself: register it, and switch to its own preferences. */
    private fun onSightIdentified(id: String, name: String?, bow: Int? = null) {
        val list = archive.sights().toMutableList()
        val i = list.indexOfFirst { it.id == id }
        val now = clock.now()
        val si = if (i >= 0) list[i].copy(name = name ?: list[i].name, address = linkAddress ?: list[i].address, lastSeen = now, bow = bow ?: list[i].bow)
                 else SightInfo(id, name ?: "", color = list.size, address = linkAddress, lastSeen = now, bow = bow)
        if (i >= 0) list[i] = si else list.add(si)
        archive.saveSights(list)
        set { copy(sight = si, sights = list) }
        // met for the first time (and the sight knows bow types): the app asks for name and bow once, in single mode
        if (!si.introduced && bow != null && s.group.role == "single") set { copy(introduceSight = true) }
        if (pairAddress != null && pairAddress == si.address) { pairAddress = null; preferSight(si.id) }
        si.distM?.let { d -> if (d != s.distM) { set { copy(distM = d, distAuto = false) }; store.put(DIST_KEY, d.toString()) } }
        val ph = s.photo
        if ((si.face != null && si.face != ph.face) || (si.arrowMm != null && si.arrowMm != ph.arrowMm))
            setPhotoPrefs(ph.copy(face = si.face ?: ph.face, arrowMm = si.arrowMm ?: ph.arrowMm))
    }
    private fun updateSight(f: (SightInfo) -> SightInfo) {
        val cur = s.sight ?: return
        val list = archive.sights().map { if (it.id == cur.id) f(it) else it }
        archive.saveSights(list)
        set { copy(sight = list.firstOrNull { it.id == cur.id }, sights = list) }
    }
    /** Does this session belong to the connected sight, or at least to no other known sight? Only these are synced. */
    private fun ownedByCurrent(r: ArchiveSession): Boolean {
        val cur = s.sight ?: return true
        if (r.sightId != null) return r.sightId == cur.id
        val e = r.epoch ?: return true
        return s.sights.none { it.id != cur.id && e in it.epochs }
    }
    fun sightNameOf(id: String?): String = id?.let { x -> s.sights.firstOrNull { it.id == x }?.label } ?: ""
    /** Give the connected sight a name (empty removes it); the sight stores and announces it. */
    fun renameSight(name: String) {
        if (s.conn != ConnState.CONNECTED || s.sight == null) { toast(tr("Connect to the sight first."), true); return }
        send("name " + name.trim().ifEmpty { "-" })
    }
    fun forgetSight(id: String) {
        val list = archive.sights().filter { it.id != id }
        archive.saveSights(list)
        set { copy(sights = list, sight = if (sight?.id == id) null else sight) }
        if (s.preferredSightId == id) preferSight(null)
    }
    /** Connect only to this sight from now on (null: whichever sight is awake). */
    fun preferSight(id: String?) {
        val si = id?.let { x -> s.sights.firstOrNull { it.id == x } }
        store.put(PREFER_SIGHT_KEY, si?.id ?: "")
        store.put(PREFER_ADDRESS_KEY, si?.address ?: "")
        set { copy(preferredSightId = si?.id) }
    }

    private fun setAwaiting(on: Boolean) {
        set { copy(awaitingEnd = on) }
        awaitJob?.cancel()
        if (on) awaitJob = scope.launch { delay(6000); set { copy(awaitingEnd = false) }; toast(tr("No answer from the sight. Scores kept, try again."), true) }
    }

    fun sendEnd() {
        val st = s
        if (st.entries.isEmpty() || st.awaitingEnd || st.reconnecting) return
        if (st.photoOnly) { saveLocalEnd(); return }
        scope.launch {
            withConnection {
                val tokens = s.entries.map { when (it) { "X" -> "x"; "M" -> "0"; else -> it } }
                lastSentScores = s.entries.toList()
                lastSentHits = s.pendingHits
                lastSentMatch = s.pendingMatch; lastSentMatchSrc = s.pendingMatchSrc
                setAwaiting(true)
                send("score " + tokens.joinToString(" ") + distSuffix())
            }
        }
    }
    private fun distSuffix() = if (s.distM > 0 && !s.distAuto) " @${s.distM}" else ""

    /** Answer to the mismatch question: "yes", "no" or "split". */
    fun answerConfirm(choice: String) {
        set { copy(confirm = null) }
        if (choice != "no") setAwaiting(true)
        send(choice)
    }

    /** Skip the open end (after the UI asked). */
    fun skipEnd() { scope.launch { withConnection { set { copy(entries = emptyList()) }; saveTraining(); send("score skip" + distSuffix()) } } }
    fun endSession() {
        if (s.photoOnly) {
            // as with a sight: scores typed but not saved go with the session
            closeLocalSession(true)
            set { copy(entries = emptyList(), pendingHits = null, pendingMatch = null, pendingMatchSrc = null) }; saveTraining()
            return
        }
        scope.launch { withConnection { send("shots stop") } }
    }

    // ---- without a sight: the app keeps the session ----
    /**
     * Saves the entries as the next end of the app's own session, which Start session opened and which runs
     * until End session (no sight is there to close it after a pause). The session is written to the archive
     * after every end, so History, the hints and the play mode have it at once.
     */
    private fun saveLocalEnd() {
        val entries = s.entries
        val now = clock.now()
        if (s.session?.local != true) startSession()
        val ses = s.session?.takeIf { it.active && it.local } ?: return
        val key = ses.localKey!!; val start = ses.startedAt ?: now
        val sum = entries.sumOf { points(it) }; val x = entries.count { it == "X" }
        val dist = s.distM.takeIf { it > 0 }
        val e = EndMsg(n = ses.end, valid = true, arrows = entries.size, sum = sum, x = x, avg = sum.toDouble() / entries.size, reason = null,
            dist = dist, distSrc = if (dist != null) "user" else null, setup = null, ang = null, angSd = null, angN = null,
            cant = null, cantMax = null, canted = null, cantN = null, stored = true)
        val before = gameSnapshot()
        archive.recordEnd(key, e, entries, s.pendingHits)
        val scored = ses.scored + entries.size; val total = ses.sum + sum
        val next = ses.copy(end = ses.end + 1, ends = ses.ends + 1, shots = scored, scored = scored, sum = total, x = ses.x + x,
            avg = total.toDouble() / scored, min = ((now - start) / 60_000L).toInt(), lastEndAt = now, dist = dist)
        archive.putLocal(ArchiveSession(key = key, endedAt = now, importedAt = start, ends = next.ends, shots = scored, scored = scored,
            avg = next.avg, x = next.x, min = next.min, manual = true, bow = s.localBow, local = true))
        set { copy(session = next, lastEnd = e, entries = emptyList(), pendingHits = null, pendingMatch = null, pendingMatchSrc = null) }
        saveTraining()
        refreshHistory()
        celebrate(before)
        toast(tr("End {n} saved: {sum} points", "n" to e.n, "sum" to sum))
    }
    /** Ends the app's own session; it stays in History. */
    private fun closeLocalSession(tell: Boolean) {
        val ses = s.session?.takeIf { it.local } ?: return
        set { copy(session = null, lastEnd = null) }
        saveTraining()
        if (tell) toast(if (ses.ends > 0) tr("Session ended: {ends} {endsWord}, average {avg}.", "ends" to ses.ends, "endsWord" to (if (ses.ends == 1) tr("end") else tr("ends")), "avg" to fmt(ses.avg, 2)) else tr("Empty session, nothing saved."))
    }
    /** Without a sight the bow type is set in the app: it words the hints and decides the compound rule on spot faces. */
    fun setLocalBow(bow: Int?) {
        if (bow == null) store.remove(LOCAL_BOW_KEY) else store.put(LOCAL_BOW_KEY, bow.toString())
        set { copy(localBow = bow) }
        // the running session was shot with this bow
        s.session?.takeIf { it.local }?.localKey?.let { k -> archive.update(k) { it.copy(bow = bow) }; refreshHistory() }
    }
    /** A session kept without a sight exists only on this phone: deleting it removes it and its ends for good. */
    fun deleteLocalSession(r: ArchiveSession) {
        if (!r.local) return
        if (s.session?.localKey == r.key) closeLocalSession(false)
        archive.removeSession(r.key)
        refreshHistory()
        toast(tr("Session deleted."))
    }
    fun counterOn() = send("shots on")
    fun counterOff() = send("shots off")
    fun startSession() {
        if (!s.photoOnly) { send("shots start"); return }
        // without a sight the app keeps the session: it starts now and runs until End session
        if (s.session?.local == true) return
        set { copy(session = SessionInfo(counter = true, active = true, localKey = "local-${clock.now()}", startedAt = clock.now()), lastEnd = null) }
        saveTraining()
    }

    private fun recordEnd(m: EndMsg) {
        val key = s.currentSessionKey ?: run { lastSentScores = null; lastSentHits = null; lastSentMatch = null; lastSentMatchSrc = null; return }
        val before = gameSnapshot()
        archive.recordEnd(key, m, lastSentScores, lastSentHits, lastSentMatch, lastSentMatchSrc)
        lastSentScores = null; lastSentHits = null; lastSentMatch = null; lastSentMatchSrc = null
        refreshHistory()
        celebrate(before)
    }

    // ---- play mode ----
    fun setGamePrefs(p: GamePrefs) {
        store.put(GAME_KEY, kotlinx.serialization.json.Json.encodeToString(GamePrefs.serializer(), p)); set { copy(game = p) }
        if (p.enabled) { seedBadges(); seedGoals(); updateEarned(null) }
    }
    private fun tzOffsetMs(): Long = tzOffsetMinutes() * 60_000L
    private fun gameSnapshot(): GameSnapshot? = if (s.game.enabled) Game.snapshot(allBadgeDefs(), archive.sessions(), archive.ends(), tzOffsetMs(), clock.now()) else null
    /** A new personal best or badge level since the snapshot: tell the UI (confetti) and record what was earned. */
    private fun celebrate(before: GameSnapshot?) {
        if (!s.game.enabled) return
        updateEarned(before)
    }

    // ---- badges: own rules, rules from sights, what was earned ----
    private fun loadBadges() {
        val defs = store.get(BADGES_KEY)?.let { runCatching { badgeJson.decodeFromString(badgeListSer, it) }.getOrNull() } ?: emptyList()
        val earned = store.get(EARNED_KEY)?.let { runCatching { badgeJson.decodeFromString(earnedSer, it) }.getOrNull() } ?: emptyList()
        val sightDefs = archive.sights().associate { si -> si.id to (store.get(SIGHT_BADGES_PREFIX + si.id)?.let { runCatching { badgeJson.decodeFromString(badgeListSer, it) }.getOrNull() } ?: emptyList()) }.filterValues { it.isNotEmpty() }
        set { copy(badgeDefs = defs, earned = earned, sightBadges = sightDefs) }
        val goals = store.get(GOALS_KEY)?.let { runCatching { badgeJson.decodeFromString(goalListSer, it) }.getOrNull() } ?: emptyList()
        set { copy(goals = goals) }
        if (s.game.enabled) { seedBadges(); seedGoals() }
    }
    /** The first time play mode is on in single mode, the archer starts with the templates as own badges; users get theirs from the sight, trainers pick. */
    private fun seedBadges() {
        if (store.get(BADGES_SEEDED_KEY) == "1") return
        if (s.group.role == "single" && s.badgeDefs.isEmpty()) saveBadgeDefs(Badges.templates())
        store.put(BADGES_SEEDED_KEY, "1")
    }
    private fun seedGoals() {
        if (store.get(GOALS_SEEDED_KEY) == "1") return
        if (s.goals.isEmpty()) saveGoals(listOf(Goals.defaultGoal().copy(target = s.game.dailyGoal.toDouble())))
        store.put(GOALS_SEEDED_KEY, "1")
    }
    private fun saveGoals(list: List<GoalDef>) { store.put(GOALS_KEY, badgeJson.encodeToString(goalListSer, list)); set { copy(goals = list) } }
    fun saveGoal(g: GoalDef) { val l = s.goals.toMutableList(); val i = l.indexOfFirst { it.id == g.id }; if (i >= 0) l[i] = g else l.add(g); saveGoals(l) }
    fun deleteGoal(id: String) = saveGoals(s.goals.filter { it.id != id })
    private fun saveBadgeDefs(defs: List<BadgeDef>) { store.put(BADGES_KEY, badgeJson.encodeToString(badgeListSer, defs)); set { copy(badgeDefs = defs) } }
    private fun saveEarned(list: List<EarnedBadge>) { store.put(EARNED_KEY, badgeJson.encodeToString(earnedSer, list)); set { copy(earned = list) } }
    /**
     * Every rule in force for this archer. Single mode: the app's own set, the sight plays no part.
     * User: what the sights handed out (kept on the phone, replaced by the sight's list on connecting: the sight
     * is the truth). Trainer: the trainer's own set, which goes to the sights.
     */
    fun allBadgeDefs(): List<BadgeDef> {
        if (s.group.role != "user") return s.badgeDefs
        val out = LinkedHashMap<String, BadgeDef>()
        for (l in s.sightBadges.values) for (d in l) out[d.id] = d
        return out.values.toList()
    }
    /** Re-check every rule; a higher level is recorded (and celebrated when a snapshot says it is new); rules gone are kept as retired. */
    private fun updateEarned(before: GameSnapshot?) {
        val defs = allBadgeDefs()
        val sessions = archive.sessions(); val ends = archive.ends(); val now = clock.now()
        val after = Game.snapshot(defs, sessions, ends, tzOffsetMs(), now)
        val list = s.earned.toMutableList()
        var changed = false
        for (d in defs) {
            val lvl = after.levels[d.id] ?: 0
            val i = list.indexOfFirst { it.id == d.id }
            if (lvl == 0) { if (i >= 0 && list[i].retired) { list[i] = list[i].copy(retired = false); changed = true }; continue }
            if (i < 0) { list.add(EarnedBadge(d.id, lvl, now, d)); changed = true }
            else if (lvl > list[i].level || list[i].retired) { list[i] = list[i].copy(level = max(lvl, list[i].level), at = if (lvl > list[i].level) now else list[i].at, def = d, retired = false); changed = true }
        }
        val ids = defs.map { it.id }.toSet()
        for (i in list.indices) if (list[i].id !in ids && !list[i].retired) { list[i] = list[i].copy(retired = true); changed = true }
        if (changed) saveEarned(list)
        if (before != null) for ((title, value) in Game.celebrations(before, after, defs)) _events.tryEmit(CoreEvent.Celebrate(title, value))
    }
    fun saveBadge(d: BadgeDef) {
        val defs = s.badgeDefs.toMutableList()
        val i = defs.indexOfFirst { it.id == d.id }
        if (i >= 0) defs[i] = d else defs.add(d)
        saveBadgeDefs(defs); updateEarned(null); pushBadgesToSight()
    }
    fun deleteBadge(id: String) { saveBadgeDefs(s.badgeDefs.filter { it.id != id }); updateEarned(null); pushBadgesToSight() }
    fun exportBadges(): String = Badges.encode(s.badgeDefs)
    /** Rules from a shared file: new ones are added, a rule already present (same measure and thresholds) is skipped. */
    fun importBadges(text: String): Int? {
        val list = Badges.decode(text) ?: return null
        val defs = s.badgeDefs.toMutableList()
        var added = 0
        for (d in list) if (defs.none { it.id == d.id || it.sameRule(d) }) { defs.add(d.copy(template = false)); added++ }
        if (added > 0) { saveBadgeDefs(defs); updateEarned(null); pushBadgesToSight() }
        return added
    }
    /** Trainer: the connected sight gets exactly the trainer's set (after its list arrived, so only differences are sent). */
    private fun pushBadgesToSight() {
        if (s.group.role != "trainer" || s.role != "trainer" || s.conn != ConnState.CONNECTED) return
        val sightId = s.sight?.id ?: return
        val onSight = s.sightBadges[sightId] ?: emptyList()
        for (d in s.badgeDefs) if (onSight.none { it.id == d.id && it.sameRule(d) && it.title == d.title.take(18) && it.emoji == d.emoji }) send(Badges.sightCommand(d))
        for (d in onSight) if (s.badgeDefs.none { it.id == d.id }) send("badge del ${d.id}")
    }

    // ---- shot matching ----
    /** Ask the sight for the shots of the open end (with its predictions for the given distance). */
    /** Asks the sight for its status now (light reading, battery), e.g. when a photo is opened for scoring. */
    fun requestStatus() { if (s.conn == ConnState.CONNECTED && s.confirm == null) send("status") }
    fun requestShots() { if (s.conn == ConnState.CONNECTED && s.session?.active == true) send("shot list" + (if (s.distM > 0) " ${s.distM}" else "")) }
    fun shotMatching(on: Boolean) { if (s.conn != ConnState.CONNECTED) { toast(tr("Connect to the sight first."), true); return }; send(if (on) "shot on" else "shot off") }
    fun shotReset(setupId: Int) { if (s.conn != ConnState.CONNECTED) { toast(tr("Connect to the sight first."), true); return }; send("shot reset $setupId") }
    /** The aim trace of one shot of the open end (last = of the last closed end). */
    fun requestTrace(i: Int, last: Boolean = false) { if (s.conn == ConnState.CONNECTED) send("shot trace " + (if (last) "last " else "") + i) }
    fun clearTrace() { set { copy(trace = null) } }
    /** The language setting; the app layer loads the pack and sets Lang before calling this. */
    fun setLanguage(code: String) { store.put(LANG_KEY, code); set { copy(language = code) } }
    fun storedLanguage(): String = store.get(LANG_KEY) ?: ""
    fun setLanguages(list: List<Pair<String, String>>) { set { copy(languages = list) } }
    fun setHintPrefs(p: HintPrefs) { store.put(HINTS_KEY, kotlinx.serialization.json.Json.encodeToString(HintPrefs.serializer(), p)); set { copy(hints = p) } }
    /** Hints for one end against this archer's history (same setup); the cant tolerance comes from the sight's settings. */
    fun endHints(e: EndDetail): List<String> {
        if (!s.hints.enabled) return emptyList()
        val all = archive.ends().values.flatten()
        val tol = s.cfg?.firstOrNull { it.k == "level_tol" }?.v ?: 2.0
        return Insights.endHints(e, Insights.baseline(all, e.setup, exclude = all.firstOrNull { it === e } ?: e), tol, s.hints.clickMmAt18.takeIf { it > 0 }, bowOfEnd(e))
    }
    fun sessionHints(key: String): List<String> = if (!s.hints.enabled) emptyList() else Insights.sessionHints(archive.ends()[key] ?: emptyList(), archive.sessions().firstOrNull { it.key == key }?.bow ?: bow())
    /** The bow an end was shot with: its session's, else the current one. */
    private fun bowOfEnd(e: EndDetail): Int = archive.ends().entries.firstOrNull { (_, l) -> l.any { it === e } }?.key?.let { k -> archive.sessions().firstOrNull { it.key == k }?.bow } ?: bow()
    /** Mean confidence of the matches over the last ends of a setup, or null without data. */
    fun matchAccuracy(setupId: Int?): Double? = ShotMatch.accuracy(archive.ends().values.flatten(), setupId)

    // ---- distance ----
    fun setDist(d0: Int, fromSight: Boolean = false) {
        val d = max(0, min(150, d0))
        set { copy(distM = d, distAuto = fromSight) }
        if (!fromSight) {
            if (s.conn == ConnState.CONNECTED && s.session?.active == true) send("dist $d") else distPresetAt = clock.now()
        }
        store.put(DIST_KEY, d.toString())
        if (d > 0) store.put(DIST_LAST_KEY, d.toString())
        if (!fromSight) updateSight { it.copy(distM = d) }
    }
    /** The distances the − and + buttons walk: the usual indoor and outdoor distances, then tens. Any other value can be typed. */
    fun distMinus() = setDist(DIST_STEPS.lastOrNull { it < s.distM } ?: 0)
    fun distPlus() = setDist(if (s.distM == 0) (s.sight?.distM?.takeIf { it > 0 } ?: store.get(DIST_LAST_KEY)?.toIntOrNull() ?: 18) else DIST_STEPS.firstOrNull { it > s.distM } ?: (s.distM + 10))

    private fun checkNewSession(m: SessionInfo): Boolean {
        val key = m.key ?: return false
        if (store.get(DIST_SESSION_KEY) == key) return false
        store.put(DIST_SESSION_KEY, key)
        if ((m.dist ?: 0) > 0) { distPresetAt = 0; return false }
        if (distPresetAt != 0L && clock.now() - distPresetAt < DIST_PRESET_MS && s.distM > 0) { distPresetAt = 0; send("dist ${s.distM}"); return true }
        distPresetAt = 0
        // the sight's usual distance (the last one set with it) is the likely one: a hunting bow's sight at 18 m,
        // a compound's at 50 m; the session starts with it, and − / + or a typed value change it as always
        val usual = s.sight?.distM?.takeIf { it > 0 }
        if (usual != null) { setDist(usual); return true }
        setDist(0, true)
        set { copy(distAuto = false) }
        return true
    }
    private fun adoptSightDistance(m: SessionInfo) {
        if (!m.active || m.dist == null) return
        val auto = m.distSrc == "auto"
        if (m.dist != s.distM && (auto || m.dist > 0)) setDist(m.dist, true)
        if (m.dist == s.distM) set { copy(distAuto = auto) }
    }

    // ------------------------------------------------------------------ history / sync
    fun refreshHistory() {
        archive.resolveDates()
        set { copy(sessions = archive.sessions(), ends = archive.ends()) }
    }

    private fun scoringBusy() = s.awaitingEnd || s.confirm != null || s.reconnecting || calBusy || s.session?.pending == true || s.conn != ConnState.CONNECTED
    private fun syncBlocked() = scoringBusy() || copyState != null || pendingDel != null

    private fun requestLog() = send("log since ${archive.logSeq}")

    private fun autoSync() {
        if (!s.autoCopy || s.conn != ConnState.CONNECTED || copyState != null) return
        if (syncBlocked()) { scope.launch { delay(2000); autoSync() }; return }
        if (store.get(ONSIGHT_INIT_KEY) != "1" || store.get(ENDS_BACKFILL_KEY) != "1") { fullScan = true; send("log since 0") } else requestLog()
    }

    private fun handleLiveSlot(sl: SlotMsg) {
        val ls = liveSlot
        val stored = ls == null || ls.stored
        val before = gameSnapshot()
        archive.archiveSlot(sl.epoch, sl, false, s.sight?.id, bow())
        archive.markOnSight(setOf("${sl.epoch}-${sl.id}"), stored)
        if (stored) toast(tr("Session saved: {scored} arrows, average {avg}, {x} X", "scored" to sl.scored, "avg" to (fmt(sl.avg, 2)), "x" to sl.x))
        else toast(tr("The sight could not store this session") + (ls?.error?.let { " ($it)" } ?: "") + tr(". It is kept on this phone."), true)
        if (stored && sl.seq != null && sl.seq == archive.logSeq + 1) archive.logSeq = sl.seq
        if (ls != null && !ls.manual) _events.tryEmit(CoreEvent.SessionAutoEnded(sl.ends, sl.scored, sl.avg, sl.x, sl.min))
        liveSlot = null
        refreshHistory()
        celebrate(before)
    }

    private fun onLogEnd(m: Msg) {
        val n = m.int("n")
        val complete = n == null || n == syncGot
        if (!complete && syncRetries < SYNC_MAX_RETRIES && s.conn == ConnState.CONNECTED) {
            syncRetries++
            logConsole("log answer incomplete ($syncGot of $n records), asking again", "err")
            syncEpoch = null; inLogAnswer = false; syncSeen = null; endsSeen = null
            send("log since $syncSince")
            return
        }
        if (!complete) toast(tr("Some lines from the sight were lost. Move closer and sync again."), true)
        syncRetries = 0
        syncEpoch = null; inLogAnswer = false
        syncSeen?.let { archive.markOnSight(it, true) }
        if (fullScan && store.get(ENDS_BACKFILL_KEY) != "1") {
            val store2 = archive.ends()
            val seen = syncSeen ?: emptySet()
            backfill = ArrayList(archive.sessions().filter { r -> seen.contains(r.key) && !store2[r.key].isNullOrEmpty() && endsSeen?.contains(r.key) != true })
            store.put(ENDS_BACKFILL_KEY, "1")
        }
        endsSeen = null
        if (fullScan && complete) {
            val all = archive.sessions().filter { ownedByCurrent(it) }.map { it.key }.toMutableSet()
            syncSeen?.let { all.removeAll(it) }
            archive.markOnSight(all, false)
            store.put(ONSIGHT_INIT_KEY, "1")
        }
        fullScan = false
        syncSeen = null
        if (hiddenFetch) { hiddenFetch = false; store.put(HIDDEN_FETCHED_KEY, "1") }
        copyState?.let { if (it.phase == "keys") { copyOnLogEnd(); refreshHistory(); return } }
        if (syncResync) { syncResync = false; archive.logSeq = 0; fullScan = true; send("log since 0"); return }
        val last = m.long("last")
        if (complete && last != null && last >= archive.logSeq) archive.logSeq = last
        if (syncCount > 0) toast(tr("{syncCount} new {syncCount2} from the sight", "syncCount" to syncCount, "syncCount2" to (if (syncCount == 1) tr("session") else tr("sessions"))))
        else if (!s.autoCopy && complete) toast(tr("Everything is already on this phone"))
        refreshHistory()
        startAutoCopy()
        if (autoCopyState == null) runBackfill()
    }

    fun requestLogNow() { if (s.conn != ConnState.CONNECTED) { toast(tr("Connect to the sight first."), true); return }; requestLog() }

    private fun setSyncLine(t: String) = set { copy(syncLine = t) }

    private fun runBackfill() {
        if (backfill.isEmpty() || autoCopyState != null || copyState != null || endPut != null) return
        if (syncBlocked()) { scope.launch { delay(3000); runBackfill() }; return }
        val r = backfill.removeAt(0)
        setSyncLine("Adding end details to the sight: ${backfill.size + 1} left")
        putEndsThen(r) { if (backfill.isNotEmpty()) runBackfill() else { setSyncLine(""); send("log info") } }
    }

    // ---- copy missing sessions back to the sight, automatically ----
    private fun startAutoCopy() {
        if (!s.autoCopy || autoCopyState != null || copyState != null) return
        val queue = archive.sessions().filter { it.hasSightKey && it.onSight != true && ownedByCurrent(it) }
        if (queue.isEmpty()) return
        autoCopyState = AutoCopy(queue)
        autoCopyNext()
    }
    private fun autoCopyNext() {
        val c = autoCopyState ?: return
        c.wait?.cancel()
        if (s.conn != ConnState.CONNECTED) { stopAutoCopy(); return }
        if (syncBlocked()) { c.wait = scope.launch { delay(3000); autoCopyNext() }; return }
        if (c.i >= c.queue.size) {
            if (c.added > 0) toast(tr("{added} {added2} copied to the sight", "added" to c.added, "added2" to (if (c.added == 1) tr("session") else tr("sessions"))))
            stopAutoCopy(); send("log info"); runBackfill(); return
        }
        val r = c.queue[c.i]
        setSyncLine("Copying to the sight: ${c.i + 1} of ${c.queue.size}")
        send(putLine(r))
        c.timer?.cancel()
        c.timer = scope.launch { delay(8000); stopAutoCopy() }
    }
    private fun putLine(r: ArchiveSession): String {
        val start = r.startedAt?.let { (it / 1000.0).roundToInt() } ?: 0
        val flags = (if (r.mismatch) 2 else 0) or (if (r.manual) 4 else 0)
        val owner = r.owner?.takeIf { it.length == 16 }?.let { " $it ${(r.ownerName ?: "").take(12)}" } ?: ""
        return "log put ${r.epoch} ${r.id} $start ${r.ends} ${r.shots} ${r.scored} ${(r.avg * 100).roundToInt()} ${r.x} ${r.min} ${r.invalidEnds} ${r.invalidArrows} $flags$owner"
    }
    private fun autoCopyOnAck(m: Msg): Boolean {
        val c = autoCopyState ?: return false
        val r = c.queue.getOrNull(c.i) ?: return false
        if (m.long("epoch") != r.epoch || m.long("id") != r.id) return false
        c.timer?.cancel()
        val res = m.str("result")
        if (res == "added" || res == "exists") {
            archive.markOnSight(setOf(r.key), true)
            val next = { if (autoCopyState === c) { c.i++; autoCopyNext() } }
            if (res == "added") { c.added++; putEndsThen(r, next) } else next()
        } else stopAutoCopy()
        return true
    }
    private fun stopAutoCopy() { autoCopyState?.let { it.timer?.cancel(); it.wait?.cancel() }; autoCopyState = null; setSyncLine("") }

    // ---- end details to the sight ----
    private fun putEndsThen(r: ArchiveSession, done: () -> Unit) {
        val list = archive.ends()[r.key] ?: emptyList()
        if (list.isEmpty()) { done(); return }
        endPut = EndPut(r, list, done)
        putEndNext()
    }
    private fun putEndNext() {
        val p = endPut ?: return
        p.wait?.cancel()
        if (p.i >= p.list.size) { endPut = null; p.done(); return }
        if (s.conn != ConnState.CONNECTED) { endPut = null; return }
        if (scoringBusy()) { p.wait = scope.launch { delay(3000); putEndNext() }; return }
        val e = p.list[p.i]
        val flags = (if (e.valid) 1 else 0) or (if (e.reason == "skipped") 2 else 0) or (if ((e.dist ?: 0) > 0) (if (e.distAuto) 8 else 4) else 0)
        val hex = (e.scores ?: emptyList()).joinToString("") { when (it) { "X" -> "B"; "10" -> "A"; "M" -> "0"; else -> it } }.ifEmpty { "-" }
        val angC = e.ang?.let { (it * 100).roundToInt() } ?: -32768
        val sdC = e.angSd?.let { (it * 100).roundToInt() } ?: 0
        val cant = if (e.cant != null) "${(e.cant * 100).roundToInt()} ${((e.cantMax ?: 0.0) * 100).roundToInt()} ${e.cantN ?: 0} ${e.canted ?: 0}" else "0 0 0 0"
        send("log putend ${p.r.epoch} ${p.r.id} ${e.n} ${e.arrows} $flags ${e.sum ?: 0} ${e.x ?: 0} ${e.dist ?: 0} $angC $sdC ${e.angN ?: 0} $cant ${e.setup ?: 0} $hex")
        p.timer?.cancel()
        p.timer = scope.launch { delay(8000); val q = endPut; endPut = null; q?.done?.invoke() }
    }
    private fun endPutOnAck() { val p = endPut ?: return; p.timer?.cancel(); p.i++; putEndNext() }

    // ---- copy by hand ("Copy to sight" with a choice) ----
    fun copyToSight() {
        if (copyState != null) return
        scope.launch {
            if (!withConnection {}) return@launch
            copyState = CopyState()
            set { copy(copyProgress = "Checking which sessions the sight has…") }
            send("awake 300")
            send("log since 0")
        }
    }
    private fun copyOnLogEnd() {
        val c = copyState ?: return
        if (c.phase != "keys") return
        c.queue = archive.sessions().filter { it.hasSightKey && !c.keys.contains("${it.epoch}-${it.id}") && ownedByCurrent(it) }
        c.phase = "choose"
        if (c.queue.isEmpty()) { finishCopy("The sight already has every session from this phone.", false); return }
        set { copy(copyProgress = "", copyChoice = c.queue.sortedByDescending { it.sortTime }) }
    }
    /** The user picked which sessions to copy (empty = cancel). */
    fun chooseCopies(keys: Set<String>) {
        val c = copyState
        set { copy(copyChoice = null) }
        if (c == null) return
        if (keys.isEmpty()) { finishCopy("Nothing copied.", false); return }
        c.queue = c.queue.filter { keys.contains(it.key) }
        c.phase = "put"
        copyNext()
    }
    private fun copyNext() {
        val c = copyState ?: return
        if (c.done >= c.queue.size) {
            finishCopy("Copied ${c.added} ${if (c.added == 1) "session" else "sessions"} to the sight" + (if (c.exists > 0) ", ${c.exists} were already there." else "."), false)
            return
        }
        val r = c.queue[c.done]
        set { copy(copyProgress = "Copying to sight: ${c.done + 1} of ${c.queue.size}") }
        send(putLine(r))
        c.timer?.cancel()
        c.timer = scope.launch { delay(8000); finishCopy("The sight stopped answering. Tap Copy to sight to continue.", true) }
    }
    private fun copyOnAck(result: String?, epoch: Long?, id: Long?) {
        val c = copyState ?: return
        if (c.phase != "put") return
        c.timer?.cancel()
        if (result == "added") c.added++ else if (result == "exists") c.exists++
        if (result == "added" || result == "exists") {
            val r = c.queue.getOrNull(c.done)
            if (r != null) archive.markOnSight(setOf(r.key), true)
            val next = { if (copyState === c) { c.done++; copyNext() } }
            if (result == "added" && r != null) putEndsThen(r, next) else next()
            return
        }
        finishCopy("The sight could not store a session. Copying stopped.", true)
    }
    private fun finishCopy(text: String, err: Boolean) {
        copyState?.timer?.cancel()
        if (copyState != null && s.conn == ConnState.CONNECTED) send("awake 0")
        copyState = null
        set { copy(copyProgress = "", copyChoice = null) }
        toast(text, err)
        if (s.conn == ConnState.CONNECTED) send("log info")
        refreshHistory()
    }

    // ---- removing sessions ----
    fun removeFromPhone(r: ArchiveSession) {
        archive.markDeleted(r.key)
        archive.update(r.key) { it.copy(hidden = true) }
        refreshHistory()
        toast(tr("Removed from this phone. The sight keeps its copy."))
    }
    fun removeCompletely(r: ArchiveSession) {
        scope.launch {
            if (!withConnection {}) return@launch
            pendingDel = PendingDel(r, scope.launch { delay(8000); pendingDel = null; toast(tr("The sight did not answer. Nothing was removed."), true) })
            send("log del ${r.epoch} ${r.id}")
        }
    }
    private fun delOnAck(m: Msg) {
        val p = pendingDel ?: return
        if (m.long("epoch") != p.r.epoch || m.long("id") != p.r.id) return
        p.timer.cancel(); pendingDel = null
        val res = m.str("result")
        if (res == "deleted" || res == "notfound") {
            archive.markDeleted(p.r.key); archive.removeSession(p.r.key); refreshHistory()
            toast(if (res == "deleted") tr("Removed from this phone and the sight.") else tr("Removed from this phone. The sight did not have it anymore."))
        } else toast(tr("The sight could not delete the session. Nothing was removed."), true)
    }
    fun unhideSession(r: ArchiveSession) {
        archive.unmarkDeleted(r.key)
        archive.update(r.key) { it.copy(hidden = false) }
        refreshHistory()
        toast(tr("Shown in History again."))
    }
    fun setShowHidden(on: Boolean) {
        store.put(SHOW_HIDDEN_KEY, if (on) "1" else "0")
        set { copy(showHidden = on) }
        if (on) { if (s.conn == ConnState.CONNECTED) fetchHiddenOnce(); toast(tr("Removed sessions are now shown greyed out in History.")) }
    }
    private fun fetchHiddenOnce() {
        if (!s.showHidden || store.get(HIDDEN_FETCHED_KEY) == "1") return
        if (s.conn != ConnState.CONNECTED || archive.deleted().isEmpty()) return
        hiddenFetch = true
        send("log since 0")
    }
    fun setAutoCopy(on: Boolean) {
        store.put(AUTOCOPY_KEY, if (on) "on" else "off")
        set { copy(autoCopy = on) }
        if (on) autoSync() else stopAutoCopy()
    }

    // ---- clear the log on the sight ----
    fun clearSightLog() { scope.launch { if (withConnection {}) send("log clear confirm") } }
    private fun afterClear(count: Int) {
        archive.markOnSight(archive.sessions().filter { ownedByCurrent(it) }.map { it.key }.toSet(), false)
        set { copy(afterClearCount = count) }
    }
    /** Answer to "copy the sessions back?" after clearing. */
    fun afterClearAnswer(copyBack: Boolean) {
        set { copy(afterClearCount = null) }
        store.put(AUTOCOPY_KEY, if (copyBack) "on" else "off")
        set { copy(autoCopy = copyBack) }
        if (copyBack) startAutoCopy() else toast(tr("Automatic sync is off. You can turn it on again in Settings."))
    }

    // ---- export / import ----
    fun exportCsv(): String = Csv.export(archive.sessions(), archive.ends(), { sightNameOf(it) }) { archive.setupNameOf(it) }
    fun exportBackup(): String = BackupFormat.encode(Backup(app = APP_VERSION, exported = java.time.Instant.ofEpochMilli(clock.now()).toString(),
        sessions = archive.sessions(), ends = archive.ends(), deleted = archive.deleted().toList(), sights = archive.sights()))
    /** Sights named in an import that this phone has not met yet get an entry, so their badge shows a name. */
    private fun registerSights(found: Map<String, String>) {
        if (found.isEmpty()) return
        val list = archive.sights().toMutableList()
        var changed = false
        for ((id, name) in found) {
            val i = list.indexOfFirst { it.id == id }
            if (i < 0) { list.add(SightInfo(id, name, color = list.size)); changed = true }
            else if (list[i].name.isEmpty() && name.isNotEmpty()) { list[i] = list[i].copy(name = name); changed = true }
        }
        if (changed) { archive.saveSights(list); set { copy(sights = list) } }
    }
    fun importText(name: String, text: String): ImportResult? {
        if (text.contains("uv-sight-badges")) { val n = importBadges(text); if (n != null) { toast(tr("{n} badges added", "n" to n)); return ImportResult(n, 0, 0, "badges") } }
        val result = try {
            if (name.lowercase().endsWith(".json") || text.trim().startsWith("{")) {
                val b = BackupFormat.decode(text) ?: throw IllegalArgumentException("not a Nocked backup")
                registerSights(b.sights.associate { it.id to it.name })
                archive.importSessions(b.sessions, b.ends, "backup")
            } else {
                val rows = Csv.parse(text)
                if (rows.isNotEmpty() && rows[0].containsKey("session") && rows[0].containsKey("end")) {
                    val (ss, ee) = Csv.importEndsCsv(rows, archive.setupNames(), clock.now())
                    registerSights(Csv.sightsIn(rows))
                    archive.importSessions(ss, ee, "CSV")
                } else archive.importSessions(Csv.importSessionsCsv(rows, clock.now()), null, "CSV")
            }
        } catch (e: Exception) { toast(tr("Import failed: {message}", "message" to e.message), true); return null }
        refreshHistory()
        val parts = ArrayList<String>(); parts.add("${result.added} new")
        if (result.filled > 0) parts.add("${result.filled} dates added")
        if (result.skipped > 0) parts.add("${result.skipped} skipped (removed before)")
        toast(tr("Imported from {what}: {parts}", "what" to result.what, "parts" to (parts.joinToString(", "))) + if (result.added > 0 && s.autoCopy) tr(". They are copied to the sight when it is connected.") else "")
        if (result.added > 0) startAutoCopy()
        return result
    }

    // ------------------------------------------------------------------ settings
    private fun requestCfg() {
        cfgRetryJob?.cancel()
        if (cfgRetries >= CFG_MAX_RETRIES) { set { copy(cfgGaveUp = true) }; return }
        if (s.conn != ConnState.CONNECTED || s.confirm != null || s.awaitingEnd) return
        cfgRetries++
        send("get")
        cfgRetryJob = scope.launch { delay(3000); if (s.cfg == null) requestCfg() }
    }
    fun retryCfg() { cfgRetries = 0; set { copy(cfgGaveUp = false) }; requestCfg() }

    fun sendSet(k: String, v: Double) {
        if (s.confirm != null || s.awaitingEnd) { toast(tr("Finish the open end first."), true); return }
        send("set $k ${fmtSetting(k, v)}")
    }
    private fun fmtSetting(k: String, v: Double): String {
        val dec = s.cfg?.firstOrNull { it.k == k }?.dec ?: 0
        return if (dec == 0) v.roundToInt().toString() else fmt(v, dec)
    }
    fun saveSettings() = send("save")

    // ---- the bow the sight is on (Bow.*): from the sight's settings when loaded, else its hello, else what the app remembers ----
    fun bow(): Int = bowKnown() ?: Bow.COMPOUND
    /** The bow type as the sight says it, or without a sight as chosen in the app; null when neither is known (also a sight from before firmware 7.7). */
    fun bowKnown(): Int? = if (s.photoOnly) s.localBow else s.cfgValue("bow")?.toInt() ?: s.hello?.bow ?: s.sight?.bow
    private fun fmtPlain(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else fmt(v, 1)
    /** Change the bow type on the sight (kept with Save, like every setting); the app remembers it per sight right away. */
    fun setBow(i: Int) { send("set bow $i"); updateSight { it.copy(bow = i) } }
    /** What the sight has now for a suggestion's key, or null when unknown (1/0 for the switches). */
    fun currentOf(key: String): Double? = when (key) {
        "cant_signal" -> s.level?.let { if (it.cantSignal) 1.0 else 0.0 }
        "range_signal" -> s.level?.let { if (it.rangeSignal) 1.0 else 0.0 }
        "led_mode" -> s.status?.let { if (it.mode == "off") 0.0 else 1.0 }
        else -> s.cfgValue(key)
    }
    /** Apply the chosen suggestions of a bow: settings-table keys by "set", the switches by their commands. */
    fun applyBowSuggestions(bow: Int, keys: Set<String>) {
        for (sg in Bow.suggestions(bow)) {
            if (sg.key !in keys) continue
            when (sg.key) {
                "cant_signal" -> setCantSignal(sg.value == 1.0)
                "range_signal" -> setRangeSignal(sg.value == 1.0)
                "led_mode" -> setLedMode(if (sg.value == 0.0) "off" else "auto")
                else -> send("set ${sg.key} ${fmtPlain(sg.value)}")
            }
        }
    }
    /** The first-connect dialog's answer: name and bow go to the sight, the bow's suggestions are applied and saved. */
    fun introduceSight(name: String, bow: Int) {
        set { copy(introduceSight = false) }
        updateSight { it.copy(introduced = true, bow = bow) }
        val n = name.trim()
        if (n != (s.sight?.name ?: "")) send("name " + n.ifEmpty { "-" })
        send("set bow $bow")
        applyBowSuggestions(bow, Bow.suggestions(bow).map { it.key }.toSet())
        if (s.conn == ConnState.CONNECTED) autoLock()
        send("save")
    }
    /** The first-connect dialog dismissed: not asked again for this sight. */
    fun skipIntroduction() { set { copy(introduceSight = false) }; updateSight { it.copy(introduced = true) }; autoLock() }
    fun restoreDefaults() { expectDefaults = true; send("defaults") }

    /** The settings as last saved on the sight (k -> v), taken from the first read after connecting and after every save. */
    private var savedCfg: Map<String, Double>? = null
    private fun cfgDiffers(c: List<CfgItem>): Boolean = savedCfg?.let { sv -> c.any { sv[it.k]?.let { v -> v != it.v } ?: false } } ?: true
    /** Discard the unsaved changes: every setting goes back to its saved value, on the sight as well. */
    fun discardSettings() {
        if (s.confirm != null || s.awaitingEnd) { toast(tr("Finish the open end first."), true); return }
        val saved = savedCfg ?: return
        for (item in s.cfg ?: return) { val v = saved[item.k]; if (v != null && v != item.v) send("set ${item.k} ${fmtSetting(item.k, v)}") }
    }

    /** Change a cant / aiming-range setting: show it at once, then ask the sight again. */
    fun setLevel(cmd: String, patch: (LevelInfo) -> LevelInfo) {
        set {
            var lv = patch(level ?: LevelInfo("off", "normal", false, "auto", true, true))
            if (lv.mode == "on" && lv.angle == "on" && cmd.startsWith("level ")) lv = lv.copy(angle = "off")
            if (lv.angle == "on" && lv.mode == "on" && cmd.startsWith("angle ")) lv = lv.copy(mode = "off")
            copy(level = lv)
        }
        send(cmd)
        levelResyncJob?.cancel()
        levelResyncJob = scope.launch {
            delay(800)
            while (s.confirm != null || s.awaitingEnd || s.session?.pending == true) delay(3000)
            if (s.conn == ConnState.CONNECTED) send("level")
        }
    }
    fun setCantMode(m: String) = setLevel("level $m") { it.copy(mode = m) }
    fun setAngleMode(m: String) = setLevel("angle $m") { it.copy(angle = m) }
    fun setCantSignal(on: Boolean) = setLevel(if (on) "level signal on" else "level signal off") { it.copy(cantSignal = on) }
    fun setStyle(st: String) = setLevel("level style $st") { it.copy(style = st) }
    fun setRangeSignal(on: Boolean) = setLevel(if (on) "range signal on" else "range signal off") { it.copy(rangeSignal = on) }
    fun setLedMode(m: String) { set { copy(status = status?.copy(mode = m)) }; send("mode $m") }
    fun setCheckDist(v0: Int) { val v = max(0, min(150, v0)); set { copy(range = range?.copy(dist = v)) }; send("dist $v") }
    fun shotsSwitch(on: Boolean) {
        if (!on && s.session?.active == true) { toast(tr("End the running session first."), true); return }
        send(if (on) "shots on" else "shots off")
    }

    // ---- calibration wizard ----
    fun calStart() = set { copy(calStep = 1, calError = "") }
    fun calCancel() = set { copy(calStep = 0, calError = "", calBusy = false) }.also { calBusy = false }
    fun calMeasure() {
        if (s.confirm != null || s.awaitingEnd) { toast(tr("Finish the open end first."), true); return }
        calBusy = true
        set { copy(calBusy = true, calError = "") }
        send(if (s.calStep == 1) "level cal" else "level cal2")
    }
    private fun onCal(m: CalMsg) {
        if (m.state == "countdown") { calBusy = true; set { copy(calBusy = true) }; return }
        calBusy = false
        if (m.state == "error") { set { copy(calBusy = false, calError = m.text) }; return }
        set { copy(calBusy = false, calError = "", calStep = when (m.step) { 1 -> 2; 2 -> 3; else -> calStep }) }
    }

    // ---- setups ----
    fun setupUse(id: Int) = send("setup use $id")
    fun setupNew(name: String) { send("setup new $name"); pendingUseNew = true }
    fun setupRename(id: Int, name: String) = send("setup name $id $name")
    fun setupDelete(id: Int) = send("setup del $id")

    fun dfu() = send("dfu")

    /** Factory reset of the sight: it erases everything it stored and restarts (the firmware asks for the confirm). */
    fun factoryReset() { scope.launch { if (withConnection {}) { send("factory"); send("factory confirm") } } }
    /** The sight is empty and comes back with a new id (firmware 7.5): a new sight to this app, so nothing of the old one
     *  flows back. The old entry keeps its sessions in the history; a preference for it is dropped so the new one connects. */
    private fun afterFactory() {
        s.sight?.let { si -> store.remove(SIGHT_BADGES_PREFIX + si.id); updateSight { it.copy(settings = emptyMap()) }; if (s.preferredSightId == si.id) preferSight(null) }
        toast(tr("Everything on the sight is erased. It restarts as a new sight, without name, password and settings."))
    }

    fun setNotifPrefs(p: NotifPrefs) {
        store.put(NOTIF_KEY, kotlinx.serialization.json.Json.encodeToString(NotifPrefs.serializer(), p))
        set { copy(notif = p) }
    }
    /**
     * Without a sight: the app never touches Bluetooth and keeps the sessions itself; Status and Console are hidden.
     * The value stored for this mode is still "photo", from when the mode only scored photos.
     */
    fun setPhotoOnly(on: Boolean) {
        if (on == s.photoOnly) return
        store.put(MODE_KEY, if (on) "photo" else "sight")
        if (on) {
            stopAutoReconnect()
            if (s.conn != ConnState.OFF) transport.disconnect()
            // what the sight said about its session no longer applies
            set { copy(photoOnly = true, session = null, lastEnd = null, endShots = null, view = if (view == View.STATUS || view == View.CONSOLE) View.TRAINING else view) }
        } else {
            closeLocalSession(false)
            set { copy(photoOnly = false) }
        }
        saveTraining()
    }
    /**
     * Expert settings on or off. Off hides the settings for fine-tuning and troubleshooting; they keep their values.
     * The console's tab goes with its switch, so a console switched on earlier cannot stay as a tab nobody can remove.
     */
    fun setExpert(on: Boolean) {
        store.put(EXPERT_KEY, if (on) "1" else "0")
        set { copy(expert = on, view = if (!on && view == View.CONSOLE) (if (photoOnly) View.TRAINING else View.STATUS) else view) }
    }
    fun setConsoleEnabled(on: Boolean) { store.put(CONSOLE_KEY, if (on) "1" else "0"); set { copy(consoleEnabled = on, view = if (!on && view == View.CONSOLE) View.STATUS else view) } }
    fun sendRaw(cmd: String) { if (s.conn != ConnState.CONNECTED) { toast(tr("Not connected."), true); return }; send(cmd) }
}

fun fmt(v: Double, dec: Int): String = String.format(java.util.Locale.ROOT, "%.${dec}f", v)

/** "about 3 h", "about 5 days" ... from hours. */
fun fmtDuration(hours: Double): String = when {
    !hours.isFinite() || hours <= 0 -> "–"
    hours < 1 -> "about ${max(1, (hours * 60).roundToInt())} min"
    hours < 48 -> "about ${hours.roundToInt()} h"
    hours < 24 * 21 -> "about ${(hours / 24).roundToInt()} days"
    else -> "about ${(hours / 24 / 7).roundToInt()} weeks"
}

fun points(v: String): Int = when (v) { "X" -> 10; "M" -> 0; else -> v.toIntOrNull() ?: 0 }
