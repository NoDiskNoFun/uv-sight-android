package de.uvsight.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.produceState
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.uvsight.app.SightViewModel
import de.uvsight.core.AppState
import de.uvsight.core.CfgItem
import de.uvsight.core.ConnState
import de.uvsight.core.LevelInfo
import de.uvsight.core.SightController
import de.uvsight.core.fmt
import kotlin.math.pow
import kotlin.math.roundToInt
import de.uvsight.core.tr

/** Keys of the choices and face names, which the dropdowns and the photo screen translate on display. */
@Suppress("unused")
private val SEG_KEYS = listOf(tr("off"), tr("auto"), tr("on"), tr("normal"), tr("inverted"), tr("fixed"), tr("light"), tr("medium"), tr("strong"),
    tr("Camera"), tr("Gallery"), tr("With sight"), tr("Without sight"), tr("Spot 40 cm"), tr("end"), tr("ends"), tr("shot"), tr("shots"), tr("arrow"), tr("arrows"),
    tr("Single"), tr("User"), tr("Trainer"))

/** Every sight setting that has a place in a card below; the rest lands under Other in Advanced settings. */
private val PLACED_KEYS = setOf("dark_on", "dark_off", "confirm", "bright_mode", "bright", "bright_min", "fade", "vf", "tilt_offset", "tilt_full", "blink_min", "blink_max",
    "level_tol", "tilt_smooth", "tap_ths", "shot_g", "lockout", "session_end", "cutoff", "bat_mah", "ths", "timeout", "report", "tx_power")
private val DESCS = mapOf(
    "dark_on" to tr("Fixed: the light turns on below this reading. Auto: full brightness from here down."),
    "dark_off" to tr("Fixed: the light turns off above this reading. Auto: the light starts dimly here. Keep it higher than Dark below."),
    "confirm" to tr("Readings in a row (one every 2 s) before switching. Higher is calmer, lower reacts faster."),
    "bright" to tr("Fixed: brightness of the light. Auto: brightness at Dark below and darker. More drains the battery faster."),
    "bright_min" to tr("Auto: brightness at Bright above, where the light starts. It rises to Brightness as it gets darker."),
    "tilt_offset" to tr("How much darker the cant blinking is than the normal light. 0: same brightness."),
    "fade" to tr("Auto: how long the light takes to follow a change in darkness. 0: instantly."),
    "tilt_full" to tr("From this cant on the blinking no longer changes. A smaller angle makes small differences easier to see."),
    "blink_min" to tr("Blinks per second at the slow end of the range."),
    "blink_max" to tr("Blinks per second at the fast end of the range. Above about 10 it looks like a steady light."),
    "tilt_smooth" to tr("Higher is calmer against hand tremor, lower reacts faster."),
    "session_end" to tr("A session ends automatically after this long without a shot."),
    "vf" to tr("Only change this if you fit a different LED."),
    "level_tol" to tr("A cant up to this angle counts as level."),
    "tap_ths" to tr("How hard an impact has to hit to count as a shot. Lower it if shots are missed, raise it if carrying the bow counts as a shot. The Status tab shows how strong your last shot was, in the same measure."),
    "shot_g" to tr("How strong an impact has to be to count as a shot. The sight can find the value itself, see below. By hand: lower it if shots are missed, raise it if carrying the bow counts as a shot; the Status tab shows how strong your last shot was."),
    "lockout" to tr("After a shot, further impacts are ignored and the cant indicator pauses."),
    "cutoff" to tr("Below this voltage the light switches off to protect the battery. This is 0 %."),
    "ths" to tr("Lower wakes the sight with smaller movements."),
    "timeout" to tr("The sight sleeps after this time without movement."),
    "report" to tr("How often the sight sends its readings to the app while connected. Off saves a little power."),
    "tx_power" to tr("Higher reaches farther but uses a little more battery."),
    "bat_mah" to tr("The capacity printed on the battery. Used for the remaining runtime."),
)
private val LABELS = mapOf(
    "dark_on" to tr("Dark below"), "dark_off" to tr("Bright above"), "confirm" to tr("Readings before switching"),
    "bright" to tr("Brightness"), "bright_min" to tr("Start brightness"), "tilt_offset" to tr("Blinking: dimming"), "vf" to tr("LED voltage"),
    "fade" to tr("Fade time"), "tilt_full" to tr("Blinking: fastest from"), "blink_min" to tr("Blinking: slowest"), "blink_max" to tr("Blinking: fastest"),
    "tilt_smooth" to tr("Smoothing"), "session_end" to tr("End session after"),
    "level_tol" to tr("Tolerance"), "tap_ths" to tr("Shot threshold"), "shot_g" to tr("Shot threshold"), "lockout" to tr("Pause after a shot"),
    "cutoff" to tr("Cutoff voltage"), "ths" to tr("Wake-up sensitivity"), "timeout" to tr("Sleep after"), "report" to tr("Update the app every"),
    "tx_power" to tr("Bluetooth range"), "bat_mah" to tr("Battery capacity"),
)

private fun shownValue(it: CfgItem, v: Double): String {
    if (it.k == "tap_ths") return fmt(v * 0.25, 2) + " g"
    if (it.k == "ths") return "${(v * 125).roundToInt()} mg"
    if (it.zero && v == 0.0) return "off"
    val u = when (it.unit) { "deg" -> "°"; "Hz" -> tr(" per s"); "" -> ""; else -> " " + it.unit }
    return fmt(v, it.dec) + u
}

@Composable
fun SettingsScreen(state: AppState, ctl: SightController, vm: SightViewModel, onPair: () -> Unit = {}) {
    val uv = LocalUv.current
    val context = LocalContext.current
    val connected = state.conn == ConnState.CONNECTED
    var askDefaults by remember { mutableStateOf(false) }
    var askFactory by remember { mutableStateOf(false) }
    var askClear by remember { mutableStateOf(false) }
    var newSetup by remember { mutableStateOf(false) }
    var setupMenu by remember { mutableStateOf<de.uvsight.core.SetupItem?>(null) }
    var rename by remember { mutableStateOf<de.uvsight.core.SetupItem?>(null) }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
            val cfg = state.cfg
            val expert = state.expert       // off: the settings for fine-tuning and troubleshooting are hidden (they keep their values)
            // How this app meets a sight: alone, one archer of several, or the trainer; name and the group's password
            if (!state.photoOnly) {
                val g0 = state.group
                Collapsible(tr("Mode"), when (g0.role) { "user" -> tr("Archer") + (if (g0.name.isNotEmpty()) ": ${g0.name}" else ""); "trainer" -> tr("Trainer") + (if (g0.name.isNotEmpty()) ": ${g0.name}" else ""); else -> tr("Single") } +
                    (if (connected && state.role == "locked") " · " + tr("locked") else "")) {
                    val g = state.group
                    SegRow(tr("Use the sight as"), when (g.role) {
                        "user" -> tr("One archer of several: your sessions carry your name, a shared sight shows you only yours, and your settings go to the sight when you connect.")
                        "trainer" -> tr("Trainer: the Training tab becomes the board of all sights in range, you see every session and approve other trainers.")
                        else -> tr("Your own sight, just you: no name needed. The app locks the sight so that only this phone reads it, with a password it works out itself.")
                    }, when (g.role) { "user" -> "User"; "trainer" -> "Trainer"; else -> "Single" }, listOf("Single", "User", "Trainer"), first = true) {
                        ctl.setGroup(g.copy(role = when (it) { "User" -> "user"; "Trainer" -> "trainer"; else -> "single" }))
                    }
                    run {
                        var nameText by remember(g.name) { mutableStateOf(g.name) }
                        var pwText by remember(g.password) { mutableStateOf(g.password) }
                        val save = { ctl.setGroup(g.copy(name = nameText, password = pwText)) }
                        if (g.role != "single") Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(tr("Your name"), color = uv.ink)
                                Text(tr("On your sessions and on the trainer's board. Up to 12 characters, chosen by you."), color = uv.muted, fontSize = 13.sp)
                            }
                            Spacer(Modifier.width(8.dp))
                            OutlinedTextField(value = nameText, onValueChange = { nameText = it.take(12) }, singleLine = true, modifier = Modifier.width(130.dp),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { save() }))
                        }
                        // the group's password is typed (the trainer hands it out); in single mode the app makes one up, see "On this sight"
                        if (g.role != "single") Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(tr("Group password"), color = uv.ink)
                                Text(tr("The trainer hands it out; it unlocks every sight of the group."), color = uv.muted, fontSize = 13.sp)
                            }
                            Spacer(Modifier.width(8.dp))
                            OutlinedTextField(value = pwText, onValueChange = { pwText = it.take(32) }, singleLine = true, modifier = Modifier.width(130.dp), visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { save() }))
                        }
                        if (g.role != "single" && (nameText.trim() != g.name || pwText.trim() != g.password)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { SecondaryButton(tr("Save")) { save() } }
                        if (g.role != "single" && g.name.isEmpty()) Text(tr("Enter your name; without it the sight calls you Archer."), color = uv.red, fontSize = 12.sp)
                        if (g.role != "single") Text(tr("This app's id: {id}", "id" to g.id), color = uv.muted, fontSize = 12.sp)
                        val h = state.hello
                        if (connected && h != null) {
                            HorizontalDivider(color = uv.line)
                            Text(tr("On this sight"), color = uv.ink, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                            Text((if (h.pw) (if (g.role == "single") tr("Locked.") else tr("Password set.")) else (if (g.role == "single") tr("Not locked.") else tr("No password yet."))) + " " + when (state.role) {
                                "trainer" -> tr("You are a trainer here.")
                                "locked" -> if (g.role == "single") tr("This phone cannot read it.") else tr("Locked: your password does not fit.")
                                "user" -> if (state.rolePending) tr("You are an archer here; trainer access requested.") else tr("You are an archer here.")
                                "open" -> tr("You are an archer here.")
                                else -> ""
                            }, color = uv.muted, fontSize = 13.sp)
                            if (g.role == "single") {
                                // the lock of your own sight: a password the app makes up and keeps, never typed, never shown
                                // locked by this app (derived, or an old random one); a typed password from an earlier version is the other case
                                val own = g.password.isEmpty()
                                var legacyPw by remember(state.sight?.id) { mutableStateOf("") }
                                when {
                                    state.role == "locked" -> {
                                        Text(tr("This sight is locked with a password this app cannot work out: one you typed in an earlier version of the app, or set from another phone. Enter it once; the app then replaces it with one it can work out itself. If you do not have it any more, connect the sight to a computer by USB and send \"group clear\" in a serial terminal (115200 baud) to remove the lock; the sight keeps its settings and sessions."), color = uv.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                                        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            OutlinedTextField(value = legacyPw, onValueChange = { legacyPw = it.take(32) }, singleLine = true, modifier = Modifier.weight(1f), visualTransformation = PasswordVisualTransformation(), label = { Text(tr("Password of this sight")) },
                                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { ctl.unlockWith(legacyPw) }))
                                            Spacer(Modifier.width(8.dp))
                                            SecondaryButton(tr("Unlock"), enabled = legacyPw.trim().isNotEmpty()) { ctl.unlockWith(legacyPw) }
                                        }
                                        UsbUnlockButton(ctl, { t, e -> vm.toast(t, e) }, Modifier.fillMaxWidth().padding(top = 6.dp))
                                    }
                                    !h.pw -> {
                                        Text(tr("Not locked: any phone with the app can read this sight. Normally the app locks an own sight by itself; it works the password out from this phone and the sight, so nobody has to remember or type one, and it is worth nothing anywhere else. This sight stays unlocked because the lock was removed; lock it again here."), color = uv.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                                        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) { SecondaryButton(tr("Lock this sight"), Modifier.weight(1f)) { ctl.lockSight() } }
                                    }
                                    own -> {
                                        Text(tr("Locked: the sight answers only to this phone. The app works the password out itself whenever it connects. A factory reset of the sight removes the lock as well."), color = uv.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                                        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) { SecondaryButton(tr("Remove the lock"), Modifier.weight(1f), danger = true) { ctl.unlockSight() } }
                                    }
                                    else -> {
                                        Text(tr("Locked with a password you typed in an earlier version of the app. The app replaces it with one it works out itself as soon as it may; if that did not happen, tap below."), color = uv.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                                        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            SecondaryButton(tr("Replace with the app's own password"), Modifier.weight(1f)) { ctl.lockSight() }
                                            SecondaryButton(tr("Remove the lock"), Modifier.weight(1f), danger = true) { ctl.unlockSight() }
                                        }
                                    }
                                }
                            } else {
                                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (!h.pw) SecondaryButton(tr("Set password on this sight"), Modifier.weight(1f), enabled = g.password.length >= 4) { ctl.groupSetPassword(g.password) }
                                    if (h.pw && state.role == "trainer") {
                                        SecondaryButton(tr("Change password"), Modifier.weight(1f), enabled = g.password.length >= 4) { ctl.groupSetPassword(g.password) }
                                        SecondaryButton(tr("Remove password"), Modifier.weight(1f), danger = true) { ctl.groupSetPassword("-") }
                                    }
                                    if (g.role == "trainer" && state.role == "user" && !state.rolePending) SecondaryButton(tr("Request trainer access"), Modifier.weight(1f)) { ctl.groupRequest() }
                                }
                                if (!h.pw) Text(tr("Setting the first password makes this app the sight's trainer."), color = uv.muted, fontSize = 12.sp)
                            }
                            if (state.role == "trainer") {
                                LaunchedEffect(state.sight?.id) { ctl.requestTrainers() }
                                Text(tr("Trainers of this sight"), color = uv.ink, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                                for (t in state.trainers) {
                                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(t.name.ifEmpty { "?" } + (if (t.pending) tr(" (waiting for approval)") else "") + (if (t.id == g.id) tr(" (you)") else ""), color = uv.ink)
                                            Text(t.id, color = uv.muted, fontSize = 11.sp)
                                        }
                                        if (t.pending) SecondaryButton(tr("Approve")) { ctl.groupApprove(t.id) }
                                        if (t.id != g.id) { Spacer(Modifier.width(6.dp)); SecondaryButton(tr("Remove"), danger = true) { ctl.groupRemove(t.id) } }
                                    }
                                }
                                Text(tr("The last trainer can only be removed over the USB console (group clear)."), color = uv.muted, fontSize = 12.sp)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
            // The sights this phone knows: name the connected one, pick which to connect to, forget old ones
            if (!state.photoOnly && (connected && state.sight != null || state.sights.isNotEmpty())) {
                Collapsible(tr("Sights"), (if (connected) state.sight?.label else null) ?: tr("{n} known", "n" to state.sights.size)) {
                    val cur = state.sight
                    if (connected && cur != null) {
                        var nameText by remember(cur.id, cur.name) { mutableStateOf(cur.name) }
                        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(tr("Name of this sight"), color = uv.ink)
                                Text(tr("Shown in the app and behind \"Anchored\" in the Bluetooth name. Id {id}.", "id" to cur.id), color = uv.muted, fontSize = 13.sp)
                            }
                            Spacer(Modifier.width(8.dp))
                            OutlinedTextField(value = nameText, onValueChange = { nameText = it.take(16) }, singleLine = true, modifier = Modifier.width(130.dp), placeholder = { Text(tr("e.g. Hoyt")) },
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { ctl.renameSight(nameText) }))
                        }
                        if (nameText.trim() != cur.name) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { SecondaryButton(tr("Save name")) { ctl.renameSight(nameText) } }
                        // the bow this sight is on: the hints follow it; a change offers the bow's suggested values, each with a tick
                        if (state.hello?.bow != null) {
                            val bow = ctl.bow()
                            var suggestFor by remember { mutableStateOf<Int?>(null) }
                            val labels = (0..3).map { de.uvsight.core.Bow.label(it) }
                            DropRow(tr("Bow"), de.uvsight.core.Bow.describe(bow), de.uvsight.core.Bow.label(bow), labels) { picked ->
                                val i = labels.indexOf(picked).coerceAtLeast(0); if (i != bow) { ctl.setBow(i); suggestFor = i }
                            }
                            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.End) { SecondaryButton(tr("Suggested values for this bow")) { suggestFor = bow } }
                            suggestFor?.let { b -> BowSuggestDialog(b, ctl, onClose = { suggestFor = null }) }
                        }
                    }
                    if (state.sights.size > 1 || (state.sights.size == 1 && (cur == null || !connected))) {
                        HorizontalDivider(color = uv.line)
                        Text(tr("Known sights"), color = uv.ink, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                        Text(tr("Sessions, sync and the distance, face and arrow diameter are kept per sight. Pick one to connect only to it."), color = uv.muted, fontSize = 13.sp)
                        for (si in state.sights) {
                            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(12.dp).background(sightColor(si), CircleShape))
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(si.label + (if (connected && si.id == cur?.id) tr(" (connected)") else ""), color = uv.ink)
                                    Text((if (si.lastSeen > 0) tr("last seen ") + fmtStamp(si.lastSeen) else tr("from an import")) + (si.distM?.let { ", $it m" } ?: ""), color = uv.muted, fontSize = 12.sp)
                                }
                                FilterChip(selected = state.preferredSightId == si.id, onClick = { ctl.preferSight(if (state.preferredSightId == si.id) null else si.id) }, label = { Text(if (state.preferredSightId == si.id) tr("Preferred") else tr("Prefer")) })
                                if (!(connected && si.id == cur?.id)) { Spacer(Modifier.width(6.dp)); SecondaryButton(tr("Forget"), danger = true) { ctl.forgetSight(si.id) } }
                            }
                        }
                    }
                    HorizontalDivider(color = uv.line)
                    Text(tr("Without a preferred sight the app connects to any of the known ones, never to a stranger's."), color = uv.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp, bottom = 8.dp))
                    SecondaryButton(tr("Connect a new sight"), Modifier.fillMaxWidth()) { onPair() }
                }
                Spacer(Modifier.height(14.dp))
            }
            if (state.photoOnly) {
                // Without a sight nothing of the sight's settings applies; the bow, which the sight would know, is chosen here
                UvCard {
                    val labels = (0..3).map { de.uvsight.core.Bow.label(it) }
                    val bow = state.localBow
                    DropRow(tr("Bow"), tr("Without a sight the app cannot know the bow. It words the hints and, on spot faces, decides the compound rule (only the inner ring scores 10)."),
                        bow?.let { de.uvsight.core.Bow.label(it) } ?: tr("Not set"), labels, first = true) { picked -> ctl.setLocalBow(labels.indexOf(picked).takeIf { it >= 0 }) }
                }
                Spacer(Modifier.height(14.dp))
            }
            else if (!connected) { /* the sight's settings appear once it is connected */ }
            else if (cfg == null) EmptyBox(if (state.cfgGaveUp) tr("The settings didn't arrive completely. Move closer to the sight and try again.") else tr("Loading settings…")) {
                if (state.cfgGaveUp) SecondaryButton(tr("Try again")) { ctl.retryCfg() }
            }
            else {
                val ses = state.session
                val lv = state.level ?: LevelInfo("off", "normal", false, "auto", true, true)
                val byKey = cfg.associateBy { it.k }
                val autoMode = byKey["bright_mode"]?.v == 1.0
                val row: @Composable (String, Boolean, Boolean) -> Unit = { k, enabled, first -> byKey[k]?.let { SettingRow(it, first = first, enabled = enabled) { v -> ctl.sendSet(k, v) } } }
                val ledMode = state.status?.mode ?: "auto"
                val rg = state.range

                // LED: its mode and brightness, the light sensor that switches it, and the cant blinking it shows
                if (state.hasLed) {
                    Collapsible(tr("LED"), tr(ledMode) + (byKey["bright"]?.let { ", ${it.v.roundToInt()} %" } ?: "") + if (lv.cantSignal && lv.mode != "off") ", " + tr("blinks when canted") else "") {
                        SegRow(tr("LED"), (when (ledMode) { "auto" -> tr("Auto: on when it is dark and a session is running. A session starts with the first shot, or earlier with Start session now."); "on" -> tr("On: always lit."); else -> tr("Off: stays dark.") }) +
                            tr(" Cant blinking works in every mode. Kept after a restart."), ledMode, listOf("off", "auto", "on"), first = true) { ctl.setLedMode(it) }
                        if (byKey["bright_mode"] != null) SegRow(tr("Brightness mode"), if (autoMode) tr("Auto: fades in from Bright above and reaches full brightness at Dark below.") else tr("Fixed: one brightness, switched at Dark below / Bright above."),
                            if (autoMode) "auto" else "fixed", listOf("fixed", "auto")) { ctl.sendSet("bright_mode", if (it == "auto") 1.0 else 0.0) }
                        row("bright", true, false); if (autoMode) { row("bright_min", true, false); row("fade", true, false) }; row("vf", true, false)
                        if (expert) {
                            GroupTitle(tr("Light sensor"))
                            state.status?.let { Note(tr("Current reading: {light} ({dark}). Lower means darker.", "light" to it.light, "dark" to (if (it.dark) tr("dark") else tr("bright")))) }
                            row("dark_on", true, true); row("dark_off", true, false); row("confirm", true, false)
                        }
                        GroupTitle(tr("Show cant"))
                        val blinkOn = lv.cal && lv.mode != "off"
                        if (!blinkOn) Note(if (!lv.cal) tr("Needs the calibration under Cant and aiming range.") else tr("Needs the cant measuring under Cant and aiming range."))
                        SwitchRow(tr("Blinking on"), tr("The LED blinks while the bow is canted. Off: the cant is still measured and stored, the LED just stays calm."), lv.cantSignal, enabled = blinkOn, first = true) { ctl.setCantSignal(it) }
                        SegRow(tr("Blinking: mode"), if (lv.style == "inverted") tr("Faster the closer you get to level.") else tr("Faster the more the bow is canted."), lv.style, listOf("normal", "inverted"), enabled = blinkOn) { ctl.setStyle(it) }
                        if (expert) { row("tilt_offset", blinkOn, false); row("tilt_full", blinkOn, false); row("blink_min", blinkOn, false); row("blink_max", blinkOn, false) }
                    }
                    Spacer(Modifier.height(14.dp))
                }

                // Cant and aiming range: what is measured, the distance check, the tolerance and the calibration
                Collapsible(tr("Cant and aiming range"), tr("cant {m}, angle {a}", "m" to tr(lv.mode), "a" to tr(lv.angle)) + if (lv.cal) "" else ", " + tr("not calibrated")) {
                    SegRow(tr("Cant"), (when (lv.mode) { "auto" -> tr("Measured during a session."); "on" -> tr("Measured whenever the bow is in use. Switches the aiming angle's On off."); else -> tr("Not measured.") }) +
                        tr(" Each end stores how canted you were.") + if (lv.cal) "" else tr(" Needs the calibration."), lv.mode, listOf("off", "auto", "on"), first = true) { ctl.setCantMode(it) }
                    SegRow(tr("Aiming angle"), (when (lv.angle) { "auto" -> tr("Measured at every shot during a session."); "on" -> tr("Measured at every shot, also outside a session (for setting up a sight). Switches the cant's On off."); else -> tr("Not measured.") }) +
                        if (lv.cal) "" else tr(" Needs the calibration."), lv.angle, listOf("off", "auto", "on")) { ctl.setAngleMode(it) }
                    if (lv.angle == "on" && state.hasLed) {
                        val ready = rg?.state == "ready"
                        val d = rg?.dist ?: 0
                        HorizontalDivider(color = uv.line)
                        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(tr("Distance to check"), color = uv.ink)
                                Text(when {
                                    !ready -> tr("Works once the sight has learned your distances.")
                                    d == 0 -> tr("Choose the distance of the target you aim at.")
                                    rg?.estimated == true -> tr("Not learned yet at this distance: no warning here.")
                                    else -> tr("Aim at it. Pulsing: right. Double blink: sight set too low. Triple blink: too high. Calm: almost (2–3 m off).")
                                }, color = uv.muted, fontSize = 13.sp)
                            }
                            RoundButton("−", enabled = ready) { ctl.setCheckDist(d - 10) }
                            Text("$d m", Modifier.padding(horizontal = 8.dp), fontWeight = FontWeight.Bold)
                            RoundButton("+", enabled = ready) { ctl.setCheckDist(if (d == 0) 10 else d + 10) }
                        }
                    }
                    if (lv.angle != "off" && state.hasLed) {
                        val ready = rg?.state == "ready"
                        SwitchRow(tr("Warn if the distance doesn't fit"), when {
                            ready -> tr("While aiming: double blink means aiming too low (arrow short), triple blink too high (arrow long). Comes before the cant blinking.")
                            rg?.state == "anchor" -> tr("After a new calibration: shoot one end with the distance set, then this works again.")
                            else -> tr("Still learning: shoot a few ends at two or more distances with the distance set ({ends} ends so far).", "ends" to (rg?.ends ?: 0))
                        }, lv.rangeSignal && ready, enabled = lv.cal && ready) { ctl.setRangeSignal(it) }
                    }
                    if (expert) { row("level_tol", lv.cal, false); row("tilt_smooth", lv.cal, false) }
                    CalCard(state, ctl)
                }
                Spacer(Modifier.height(14.dp))

                // Shot detection and sessions
                Collapsible(tr("Shot detection and sessions"), if (ses?.counter == true) tr("counter on") else tr("counter off")) {
                    SwitchRow(tr("Shot counter"), tr("Counts shots and records sessions."), ses?.counter == true, first = true) { ctl.shotsSwitch(it) }
                    // the IMU's per-axis tap_ths (firmware 7.11 and newer with its calibration, and up to 7.7); 7.8 to 7.10: shot_g, the threshold on the total strength
                    row("shot_g", true, false); row("tap_ths", true, false)
                    state.shotCal?.let { ShotCalRow(it, ctl) }
                    row("lockout", true, false); row("session_end", true, false)
                }
                Spacer(Modifier.height(14.dp))

                // Advanced: battery, power, Bluetooth, whatever else the firmware offers, and the defaults
                if (expert) Collapsible(tr("Advanced settings"), tr("battery, power, Bluetooth")) {
                    GroupTitle(tr("Battery"))
                    row("cutoff", true, true); row("bat_mah", true, false)
                    GroupTitle(tr("Power and Bluetooth"))
                    row("ths", true, true); row("timeout", true, false); row("report", true, false); row("tx_power", true, false)
                    val rest = cfg.filter { it.k !in PLACED_KEYS }
                    if (rest.isNotEmpty()) { GroupTitle(tr("Other")); rest.forEachIndexed { i, it -> SettingRow(it, first = i == 0) { v -> ctl.sendSet(it.k, v) } } }
                }
                if (expert) Spacer(Modifier.height(14.dp))
            }

            // Setups
            val st = state.setups
            if (connected && st != null) {
                Collapsible(tr("Setups"), (st.list.firstOrNull { it.id == st.active }?.name ?: "") + (st.list.count { !it.deleted } - 1).let { if (it > 0) ", " + tr("{n} more", "n" to it) else "" }) {
                    Note(tr("One per arrow set or bow setting. Each learns its own arrow speed, so switching back needs no new learning."))
                    st.list.filter { !it.deleted }.forEachIndexed { i, it ->
                        val active = it.id == st.active
                        if (i > 0) HorizontalDivider(color = uv.line)
                        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(it.name + if (active) "  ✓" else "", color = uv.ink)
                                Text((if (it.kmh != null) tr("about {kmh} km/h", "kmh" to it.kmh) else "learning") + ", ${it.ends} ${if (it.ends == 1) "end" else "ends"}" + if (active) tr(", in use") else "", color = uv.muted, fontSize = 13.sp)
                                val acc = remember(it.id, state.ends.size) { ctl.matchAccuracy(it.id) }
                                if (state.shotModel?.on != false) Text(tr("Shot matching accuracy ") + (acc?.let { a -> "${(a * 100).roundToInt()} %" } ?: "–") +
                                    (if (active && state.shotModel != null) tr(", {n} {n2} learned", "n" to state.shotModel!!.n, "n2" to (if (state.shotModel!!.n == 1) tr("example") else tr("examples"))) else ""), color = uv.muted, fontSize = 13.sp)
                            }
                            SecondaryButton("…") { setupMenu = it }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    SecondaryButton(tr("New setup")) { newSetup = true }
                    state.shotModel?.let { sm ->
                        SwitchRow(tr("Shot matching"), tr("The sight learns which arrow was which shot and tells the photo scoring. Off also stops the gyro."), sm.on) { ctl.shotMatching(it) }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }

            // Sessions
            if (!state.photoOnly && expert) Collapsible(tr("Sessions"), (state.loginfo?.let { tr("{n} on the sight", "n" to it.count) + ", " } ?: "") + (if (state.autoCopy) tr("sync on") else tr("sync off"))) {
                SwitchRow(tr("Sync automatically"), if (state.autoCopy) tr("Keeps the sessions on this phone and on the sight up to date whenever they are connected.") else tr("Off: use Get from sight and Copy to sight in History."), state.autoCopy, first = true) { ctl.setAutoCopy(it) }
                SwitchRow(tr("Show removed sessions"), tr("Sessions you removed from this phone appear greyed out in History, so you can bring them back."), state.showHidden) { ctl.setShowHidden(it) }
                if (connected) {
                    HorizontalDivider(color = uv.line)
                    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(tr("Delete sessions on the sight"), color = uv.ink)
                            Text(tr("Deletes all sessions stored on the sight, for example before you give it away. The sessions on this phone are kept."), color = uv.muted, fontSize = 13.sp)
                        }
                        Spacer(Modifier.width(8.dp))
                        SecondaryButton(tr("Delete"), danger = true) { askClear = true }
                    }
                }
            }
            if (!state.photoOnly && expert) Spacer(Modifier.height(14.dp))

            // Photo scoring and training data (phone-side settings)
            Collapsible(tr("Photo scoring"), tr(runCatching { de.uvsight.core.FaceType.valueOf(state.photo.face) }.getOrDefault(de.uvsight.core.FaceType.WA40).label) + ", " + (if (state.photo.source == "gallery") tr("Gallery") else tr("Camera"))) {
                val ph = state.photo
                val store = remember { de.uvsight.app.TrainingStore(context) }
                var dataVersion by remember { mutableIntStateOf(0) }
                val count = remember(dataVersion) { store.count() }
                val sizeMb = remember(dataVersion) { store.sizeBytes() / 1_048_576.0 }
                val scope = rememberCoroutineScope()
                val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
                    uri?.let { u -> scope.launch { withContext(Dispatchers.IO) { runCatching { context.contentResolver.openOutputStream(u)?.use { store.exportZip(it) } } }.onFailure { vm.toast(tr("Export failed: {message}", "message" to it.message), true) }.onSuccess { vm.toast(tr("Training data exported.")) } } }
                }
                var askDelete by remember { mutableStateOf(false) }
                SegRow(tr("Face"), tr("Preselected on the photo screen; change it there per session."), runCatching { de.uvsight.core.FaceType.valueOf(ph.face) }.getOrDefault(de.uvsight.core.FaceType.WA40).label,
                    de.uvsight.core.FaceType.values().map { it.label }, first = true) { l -> de.uvsight.core.FaceType.values().firstOrNull { it.label == l }?.let { ctl.setPhotoPrefs(ph.copy(face = it.name)) } }
                SegRow(tr("Photo source"), tr("Camera opens the camera app for Score from photo. Gallery lets you pick a picture you took before, for phones whose camera app fails on the request."),
                    if (ph.source == "gallery") "Gallery" else "Camera", listOf("Camera", "Gallery")) { ctl.setPhotoPrefs(ph.copy(source = if (it == "Gallery") "gallery" else "camera")) }
                if (ph.source == "gallery") {
                    // Deleting the picked picture once the end is done. Android asks for every deletion unless the app
                    // holds Media management (Android 12+), which the user grants once in the system settings.
                    val readPerm = if (android.os.Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_IMAGES else android.Manifest.permission.READ_EXTERNAL_STORAGE
                    var manageTick by remember { mutableIntStateOf(0) }
                    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
                    androidx.compose.runtime.DisposableEffect(lifecycle) {
                        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) manageTick++ }
                        lifecycle.addObserver(obs); onDispose { lifecycle.removeObserver(obs) }
                    }
                    val canManage = remember(manageTick) { de.uvsight.app.GalleryDelete.canManage(context) }
                    val askManage = {
                        if (android.os.Build.VERSION.SDK_INT >= 31) runCatching {
                            context.startActivity(android.content.Intent(android.provider.Settings.ACTION_REQUEST_MANAGE_MEDIA, android.net.Uri.parse("package:${context.packageName}")))
                        }.onFailure { vm.toast(tr("Could not open the Media management setting."), true) }
                    }
                    val readLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (!de.uvsight.app.GalleryDelete.canManage(context)) askManage() }
                    if (expert) SwitchRow(tr("Delete the gallery photo after scoring"), tr("The picked picture is removed from the gallery when the end is done (Done, or Save end). The copy kept as training data stays."), ph.deleteGallery) { on ->
                        ctl.setPhotoPrefs(ph.copy(deleteGallery = on))
                        if (on && android.os.Build.VERSION.SDK_INT >= 30) {
                            if (androidx.core.content.ContextCompat.checkSelfPermission(context, readPerm) != android.content.pm.PackageManager.PERMISSION_GRANTED) readLauncher.launch(readPerm)
                            else if (!de.uvsight.app.GalleryDelete.canManage(context)) askManage()
                        }
                    }
                    if (expert && ph.deleteGallery && android.os.Build.VERSION.SDK_INT >= 31) {
                        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (canManage) tr("Media management granted: deletes without asking.") else tr("Without Media management Android asks before every deletion."), color = uv.muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            if (!canManage) { Spacer(Modifier.width(8.dp)); SecondaryButton(tr("Grant")) { askManage() } }
                        }
                    }
                } else {
                    // Which camera app gets the request. Android 11+ hands the plain request to the system camera only,
                    // so a third-party camera (e.g. Open Camera) has to be named here.
                    // Android 11+ answers the plain capture query with system cameras only, so every installed
                    // package is asked whether it takes an explicit capture request (needs QUERY_ALL_PACKAGES).
                    val pm = context.packageManager
                    val cameraApps by produceState(initialValue = emptyList<Pair<String, String>>()) {
                        value = withContext(Dispatchers.IO) {
                            runCatching {
                                pm.getInstalledApplications(0).mapNotNull { ai ->
                                    val probe = android.content.Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).setPackage(ai.packageName)
                                    if (pm.resolveActivity(probe, 0) != null) ai.packageName to pm.getApplicationLabel(ai).toString() else null
                                }.distinctBy { it.first }.sortedBy { it.second.lowercase() }
                            }.getOrDefault(emptyList())
                        }
                    }
                    // The app Android picks for the plain request; the hint only talks about a choice when another one exists.
                    val systemPkg = remember { runCatching { pm.resolveActivity(android.content.Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE), 0)?.activityInfo?.packageName }.getOrNull() }
                    // as a dropdown: "System" or one of the installed camera apps (an app no longer installed still shows by its package name)
                    val system = tr("System")
                    val camLabels = listOf(system) + cameraApps.map { it.second }
                    val camCurrent = if (ph.cameraApp.isEmpty()) system else cameraApps.firstOrNull { it.first == ph.cameraApp }?.second ?: ph.cameraApp
                    DropRow(tr("Camera app"), if (cameraApps.all { it.first == systemPkg }) tr("Only the built-in camera was found.") else tr("System lets Android choose (usually the built-in camera). Pick another app if the built-in one fails."),
                        camCurrent, camLabels) { picked -> ctl.setPhotoPrefs(ph.copy(cameraApp = if (picked == system) "" else cameraApps.firstOrNull { it.second == picked }?.first ?: ph.cameraApp)) }
                }
                if (expert) HorizontalDivider(color = uv.line)
                if (expert) Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("Arrow diameter"), color = uv.ink)
                        Text(tr("Shaft diameter for the line-cutter rule: a shaft touching a line counts the higher ring."), color = uv.muted, fontSize = 13.sp)
                    }
                    var t by remember(ph.arrowMm) { mutableStateOf(fmt(ph.arrowMm, 1)) }
                    OutlinedTextField(value = t, onValueChange = { t = it }, singleLine = true, modifier = Modifier.width(96.dp), suffix = { Text("mm") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { t.replace(',', '.').toDoubleOrNull()?.let { v -> ctl.setPhotoPrefs(ph.copy(arrowMm = v.coerceIn(3.0, 12.0))) } }))
                }
                // Detection model
                val modelStore = remember { de.uvsight.app.ModelStore(context) }
                var modelVersion by remember { mutableIntStateOf(0) }
                val modelInfo = remember(modelVersion) { modelStore.info() }
                var testing by remember { mutableStateOf<Pair<String, Float>?>(null) }      // the test run's stage and progress
                val measure: suspend () -> de.uvsight.app.ModelInfo? = {
                    withContext(Dispatchers.IO) { runCatching { modelStore.measure { stage, done, total ->
                        val (kind, which) = stage.split(':').let { it[0] to it.getOrElse(1) { "" } }
                        val model = if (which == "face") tr("the AI face finder") else tr("the arrow detector")
                        val text = when (kind) {
                            "cpu" -> tr("Testing {model} on the CPU", "model" to model)
                            "compile" -> tr("Compiling the GPU shader cache for {model}", "model" to model)
                            "gpu" -> tr("Testing {model} on the GPU", "model" to model)
                            else -> tr("Done")
                        }
                        testing = text to (if (total > 0) done.toFloat() / total else 1f)
                    } }.getOrNull() }.also { testing = null }
                }
                val modelLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    uri?.let { u -> scope.launch {
                        val name = u.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':') ?: "model.zip"
                        val res = withContext(Dispatchers.IO) { runCatching {
                            // the picked file streams into a temporary copy; nothing of it is held in memory
                            val tmp = java.io.File(context.cacheDir, "model-import.tmp")
                            try {
                                context.contentResolver.openInputStream(u)?.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } } ?: throw IllegalArgumentException("could not read the file")
                                modelStore.import(tmp, name)
                            } finally { tmp.delete() }
                        } }
                        res.onSuccess { vm.toast(tr("Model imported: {name}", "name" to it.name) + (if (it.face != null) "" else " · " + tr("no face model"))); modelVersion++ }.onFailure { vm.toast(it.message ?: tr("Import failed"), true) }
                        if (res.isSuccess) {
                            // the test run: where does each model run on this phone, and how fast
                            val m = measure()
                            modelVersion++
                            if (m != null) vm.toast(runLine(m) ?: tr("Could not run the models."))
                        }
                    } }
                }
                // models imported by an earlier version of the app: measure them once
                LaunchedEffect(modelInfo?.imported) { if (modelInfo != null && !modelInfo.measured) { measure(); modelVersion++ } }
                HorizontalDivider(color = uv.line)
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("Detection models"), color = uv.ink)
                        Text(modelInfo?.let { mi ->
                            listOfNotNull(
                                if (expert) tr("{name}, input {inputSize} px.", "name" to mi.name, "inputSize" to mi.inputSize) else null,
                                if (mi.arrows != null) tr("Arrows: found and marked for you; check and correct them.") else tr("Arrows: no model, mark them by hand."),
                                if (mi.face != null) tr("Face: found and marked for you; check it with Face on the arrow step.") else tr("Face: no AI model; the classical face finder looks for it, or you mark it by hand."),
                            ).joinToString(" ")
                        } ?: (if (expert) tr("None. The classical face finder still looks for the face; the arrows you mark by hand. Download a model below, or import the ZIP of a training of your own.")
                              else tr("None. The classical face finder still looks for the face; the arrows you mark by hand. Download a model below.")), color = uv.muted, fontSize = 13.sp)
                    }
                    Spacer(Modifier.width(8.dp))
                    if (expert) SecondaryButton(tr("Import"), enabled = testing == null) { modelLauncher.launch(arrayOf("*/*")) }
                    if (modelInfo != null) { if (expert) Spacer(Modifier.width(8.dp)); SecondaryButton(tr("Remove"), danger = true, enabled = testing == null) { modelStore.remove(); modelVersion++ } }
                }
                testing?.let { (text, frac) ->
                    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                        Text(text + "… " + (frac * 100).roundToInt() + " %", color = uv.ink, fontSize = 13.sp)
                        LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp), color = uv.gold, trackColor = uv.line)
                    }
                }
                // what the installed model achieves, under its row; without expert settings one number for both models instead of the trainer's full evaluation
                if (!expert) modelInfo?.eval?.let { ev -> de.uvsight.core.ModelAccuracy.percent(ev.arrows, ev.found, ev.falseAlarms, ev.ringAccuracy, ev.facePhotos, ev.faceFound, ev.faceRingAccuracy) }?.let { acc ->
                    Text(tr("Current accuracy: {pct} %", "pct" to acc), color = uv.muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
                }
                if (expert) modelInfo?.eval?.let { ev ->
                    // what the trainer measured on its validation photos, the same numbers as in its results table
                    val pct = { v: Double? -> v?.let { "${(it * 100).roundToInt()} %" } ?: "–" }
                    val lines = listOfNotNull(
                        if (ev.trainPhotos != null) tr("Trained on {train} photos, checked on {val} others.", "train" to ev.trainPhotos, "val" to (ev.valPhotos ?: 0)) else null,
                        if (ev.arrows != null) tr("Arrows found: {found} of {arrows} ({recall}), {false} false alarms, entry point {mm} mm off, rings right {rings}.",
                            "found" to (ev.found ?: 0), "arrows" to ev.arrows, "recall" to pct(ev.recall), "false" to (ev.falseAlarms ?: 0), "mm" to (ev.mmErrorMedian?.let { fmt(it, 1) } ?: "–"), "rings" to pct(ev.ringAccuracy)) else null,
                        if (ev.facePhotos != null && ev.facePhotos > 0) tr("Face found: {found} of {photos}, centre {mm} mm off, {rings} of the arrows keep their ring with it.",
                            "found" to (ev.faceFound ?: 0), "photos" to ev.facePhotos, "mm" to (ev.faceCenterMm?.let { fmt(it, 1) } ?: "–"), "rings" to pct(ev.faceRingAccuracy)) else null,
                    )
                    if (lines.isNotEmpty()) Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                        Text(tr("Trainer's evaluation"), color = uv.ink, fontSize = 13.sp)
                        for (l in lines) Text(l, color = uv.muted, fontSize = 13.sp)
                        if ((ev.valPhotos ?: 0) < 5) Text(tr("Few validation photos: these numbers say little yet."), color = uv.muted, fontSize = 12.sp)
                    }
                }
                if (expert) modelInfo?.let { mi -> runLine(mi)?.let { Text(it, color = uv.muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp)) } }
                // the models the project publishes: download, update, and back to the one installed before
                val previousModel = remember(modelVersion) { modelStore.previousInfo() }
                ModelDownloadRows(vm.updates, modelInfo, previousModel, enabled = testing == null, expert = expert, toast = { t, err -> vm.toast(t, err) },
                    install = { file, m ->
                        // the downloaded ZIP goes the way of an imported one: checked, installed, then timed on this phone
                        val res = withContext(Dispatchers.IO) { runCatching { try { modelStore.import(file, m.file, m.sha256) } finally { file.delete() } } }
                        res.onSuccess { vm.toast(tr("Model installed: {name}", "name" to it.name)); modelVersion++ }.onFailure { vm.toast(it.message ?: tr("Import failed"), true) }
                        if (res.isSuccess) {
                            val timed = measure()
                            modelVersion++
                            if (timed != null && expert) vm.toast(runLine(timed) ?: tr("Could not run the models."))
                        }
                    },
                    usePrevious = { scope.launch { withContext(Dispatchers.IO) { modelStore.restorePrevious() }; modelVersion++; vm.toast(tr("The previous model is in use again.")) } })
                // Each model can be switched off on its own: that part is then marked by hand and counts as training data
                // each model has its switch and, right under it, its confidence threshold
                if (modelInfo?.arrows != null) {
                    SwitchRow(tr("Use the arrow detector"), tr("Off: you tap the arrows yourself and the photo trains the arrow detector."), ph.useArrowModel) { ctl.setPhotoPrefs(ph.copy(useArrowModel = it)) }
                    if (ph.useArrowModel && expert) Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                        Text(tr("Arrow confidence: {modelConf} %", "modelConf" to ((ph.modelConf * 100).roundToInt())), color = uv.muted, fontSize = 13.sp)
                        Text(tr("How sure the arrow detector has to be before an arrow is proposed. Lower finds more, with more false alarms. While the sight counts the shots of the end, their number decides and this is only a floor."), color = uv.muted, fontSize = 12.sp)
                        Slider(value = ph.modelConf.toFloat(), onValueChange = { ctl.setPhotoPrefs(ph.copy(modelConf = (it * 20).roundToInt() / 20.0)) }, valueRange = 0.1f..0.9f,
                            colors = SliderDefaults.colors(thumbColor = uv.gold, activeTrackColor = uv.gold))
                    }
                }
                // The classical face finder needs no model: its switch and threshold are always there
                SwitchRow(tr("Classical face finder"), tr("Finds the face by its colours, without a model. Off: the AI face finder decides alone, or you mark the face yourself."), ph.useClassicFace) { ctl.setPhotoPrefs(ph.copy(useClassicFace = it)) }
                if (ph.useClassicFace && expert) Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    Text(tr("Face quality: {classicMin} %", "classicMin" to ((ph.classicMin * 100).roundToInt())), color = uv.muted, fontSize = 13.sp)
                    Text(tr("How clearly the classical finder has to see the blue ring and the colours inside it before its face is proposed. Below this you mark the face by hand. Clear photos reach 80 % and more."), color = uv.muted, fontSize = 12.sp)
                    Slider(value = ph.classicMin.toFloat(), onValueChange = { ctl.setPhotoPrefs(ph.copy(classicMin = (it * 20).roundToInt() / 20.0)) }, valueRange = 0.3f..0.95f,
                        colors = SliderDefaults.colors(thumbColor = uv.gold, activeTrackColor = uv.gold))
                }
                if (modelInfo?.face != null) {
                    SwitchRow(tr("AI face finder"), tr("Finds the face with the loaded model. With the classical finder also on, the two check each other: when they agree, the face is taken; when they don't, the app asks you to look."), ph.useFaceModel) { ctl.setPhotoPrefs(ph.copy(useFaceModel = it)) }
                    if (ph.useFaceModel && expert) Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                        Text(tr("Face confidence: {faceConf} %", "faceConf" to ((ph.faceConf * 100).roundToInt())), color = uv.muted, fontSize = 13.sp)
                        Text(tr("How sure the AI face finder has to be before its face counts. Lower accepts its face on more photos, higher on fewer."), color = uv.muted, fontSize = 12.sp)
                        Slider(value = ph.faceConf.toFloat(), onValueChange = { ctl.setPhotoPrefs(ph.copy(faceConf = (it * 20).roundToInt() / 20.0)) }, valueRange = 0.1f..0.9f,
                            colors = SliderDefaults.colors(thumbColor = uv.gold, activeTrackColor = uv.gold))
                    }
                }
                if (expert) SwitchRow(tr("Collect training data"), tr("Keeps every scored photo with its marks on this phone, so the recognition models can be trained (again) later. What you marked or corrected by hand is used; a proposal of a model that you accepted untouched trains nothing. A face the classical finder found also trains the AI face finder, unless the app had to ask you to check it. Photos never leave the phone unless you export them."), ph.collect) { ctl.setPhotoPrefs(ph.copy(collect = it)) }
                if (expert && (ph.collect || count > 0)) {
                    HorizontalDivider(color = uv.line)
                    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("$count ${if (count == 1) "photo" else "photos"}, ${fmt(sizeMb, 1)} MB", color = uv.muted, modifier = Modifier.weight(1f))
                        SecondaryButton(tr("Export"), enabled = count > 0) { exportLauncher.launch("nocked-training-${java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date())}.zip") }
                        Spacer(Modifier.width(8.dp))
                        SecondaryButton(tr("Delete"), enabled = count > 0, danger = true) { askDelete = true }
                    }
                }
                if (askDelete) AlertDialog(onDismissRequest = { askDelete = false }, title = { Text(tr("Delete the training data?")) },
                    text = { Text(tr("All {v} photos and their marks on this phone are deleted. Export them first if you want to keep them.", "v" to count)) },
                    confirmButton = { TextButton(onClick = { askDelete = false; store.deleteAll(); dataVersion++ }) { Text(tr("Delete"), color = uv.red) } },
                    dismissButton = { TextButton(onClick = { askDelete = false }) { Text(tr("Cancel")) } })
            }
            Spacer(Modifier.height(14.dp))

            // Play mode (phone-side)
            Collapsible(tr("Play mode"), if (state.game.enabled) tr("on") + ", " + tr("{n} goals", "n" to state.goals.size) + ", " + tr("{n} badges", "n" to ctl.allBadgeDefs().size) else tr("off")) {
                val gp = state.game
                SwitchRow(tr("Play mode"), tr("Personal bests with confetti, training streaks, the steady-hand score, badges and a daily goal. All against your own earlier results, never against others."), gp.enabled, first = true) { ctl.setGamePrefs(gp.copy(enabled = it)) }
                if (gp.enabled) {
                    HorizontalDivider(color = uv.line)
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(state.group.name.ifEmpty { tr("You") }, sightColors[Math.floorMod(gp.color, sightColors.size)], gp.emoji)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(tr("Avatar"), color = uv.ink)
                            Text(tr("A colour and, if you like, an emoji; your initial otherwise."), color = uv.muted, fontSize = 13.sp)
                        }
                        EmojiField(gp.emoji, onChange = { ctl.setGamePrefs(gp.copy(emoji = it)) })
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 8.dp)) {
                        sightColors.forEachIndexed { i, c ->
                            Box(Modifier.padding(end = 8.dp).size(if (gp.color == i) 32.dp else 26.dp).background(c, CircleShape).clickable { ctl.setGamePrefs(gp.copy(color = i)) })
                        }
                    }
                    HorizontalDivider(color = uv.line)
                    // goals: what to reach today, this week, this session or ever; shown one at a time on the play card
                    var editGoal by remember { mutableStateOf<de.uvsight.core.GoalDef?>(null) }
                    Text(tr("Goals"), color = uv.ink, modifier = Modifier.padding(top = 12.dp, bottom = 2.dp))
                    Text(tr("Each goal shows its progress on the play card of the Training tab; swipe sideways there to see the next one."), color = uv.muted, fontSize = 13.sp)
                    for (goal in state.goals) {
                        Row(Modifier.fillMaxWidth().clickable { editGoal = goal }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(goal.emoji.ifEmpty { "🎯" }, fontSize = 22.sp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(goal.title, color = uv.ink)
                                Text(de.uvsight.core.Goals.describe(goal), color = uv.muted, fontSize = 12.sp)
                            }
                            SecondaryButton(tr("Edit")) { editGoal = goal }
                        }
                    }
                    Row(Modifier.padding(top = 4.dp, bottom = 8.dp)) { SecondaryButton(tr("New goal")) { editGoal = de.uvsight.core.GoalDef(de.uvsight.core.Goals.newId(), "🎯", "", "endsAboveAvg", "total", "min", 2.0, "day") } }
                    editGoal?.let { gd -> GoalEditor(gd, state, ctl, onClose = { editGoal = null }) }
                    HorizontalDivider(color = uv.line)
                    // the badges: make, change, share; the history only shows them
                    Spacer(Modifier.height(8.dp))
                    BadgesCard(state, ctl, vm, manage = true)
                    if (state.group.role == "trainer") {
                        HorizontalDivider(color = uv.line)
                        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(tr("Group goal"), color = uv.ink)
                                Text(tr("Points of all sights on the board together, per evening."), color = uv.muted, fontSize = 13.sp)
                            }
                            SecondaryButton("−", enabled = gp.groupGoal > 50) { ctl.setGamePrefs(gp.copy(groupGoal = gp.groupGoal - 50)) }
                            Text("${gp.groupGoal}", fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp))
                            SecondaryButton("+", enabled = gp.groupGoal < 5000) { ctl.setGamePrefs(gp.copy(groupGoal = gp.groupGoal + 50)) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            // Hints after an end and the notifications (phone-side settings). Without a sight there is nothing to notify about.
            Collapsible(if (state.photoOnly) tr("Hints") else tr("Hints and notifications"), (if (state.hints.enabled) tr("hints on") else tr("hints off")) + (if (state.photoOnly) "" else ", " +
                tr("{n} of {total} notifications", "n" to listOf(state.notif.session, state.notif.rangeVibe, state.notif.autoEnd, state.notif.lowBat, state.notif.chargeFull).count { it }, "total" to 5))) {
                val hp = state.hints
                GroupTitle(tr("Hints"))
                SwitchRow(tr("Hints after each end"), if (state.photoOnly) tr("Under the last end and in the session details: where the group sits and how it spreads, from the ends you scored from a photo. Always compared with your own earlier ends. Hold, cant and release need a sight.")
                    else tr("Under the last end and in the session details: where the group sits, how steady the hold was, cant, release, rhythm. Always compared with your own earlier ends."), hp.enabled, first = true) { ctl.setHintPrefs(hp.copy(enabled = it)) }
                HorizontalDivider(color = uv.line)
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("Sight clicks"), color = uv.ink)
                        Text(tr("How far one click of your sight moves the group at 18 m. With it, a shifted group is given in clicks; 0: unknown."), color = uv.muted, fontSize = 13.sp)
                    }
                    var t by remember(hp.clickMmAt18) { mutableStateOf(if (hp.clickMmAt18 > 0) fmt(hp.clickMmAt18, 1) else "") }
                    OutlinedTextField(value = t, onValueChange = { t = it }, singleLine = true, modifier = Modifier.width(110.dp), suffix = { Text("mm") }, placeholder = { Text("0") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { ctl.setHintPrefs(hp.copy(clickMmAt18 = (t.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceIn(0.0, 100.0))) }))
                }
                if (!state.photoOnly) {
                GroupTitle(tr("Notifications and vibration"))
                val n = state.notif
                SwitchRow(tr("Session notification"), tr("Shows the running session (end, arrow, average) and keeps the connection alive while the phone is in your pocket. Off: the connection only lasts while the app is open."), n.session, first = true) { ctl.setNotifPrefs(n.copy(session = it)) }
                SwitchRow(tr("Vibrate while setting up a sight"), tr("Only with the aiming angle set to On: 2 pulses mean aiming too low, 3 too high, one long pulse the aim fits."), n.rangeVibe) { ctl.setNotifPrefs(n.copy(rangeVibe = it)) }
                if (n.rangeVibe) SegRow(tr("Vibration strength"), "", n.vibeStrength, listOf("light", "medium", "strong")) { ctl.setNotifPrefs(n.copy(vibeStrength = it)) }
                SwitchRow(tr("Session ended by the sight"), tr("Tells you when the sight closed a session on its own after a long pause."), n.autoEnd) { ctl.setNotifPrefs(n.copy(autoEnd = it)) }
                SwitchRow(tr("Sight battery low"), tr("Warns below {LOWBATPCT} % and when the sight locks the light.", "LOWBATPCT" to SightController.LOW_BAT_PCT), n.lowBat) { ctl.setNotifPrefs(n.copy(lowBat = it)) }
                SwitchRow(tr("Charging finished"), tr("Tells you when the sight is full while it is connected over USB."), n.chargeFull) { ctl.setNotifPrefs(n.copy(chargeFull = it)) }
                Note(tr("If the notification disappears when the screen is off, exclude Nocked from your phone's battery optimisation."))
                }
            }
            Spacer(Modifier.height(14.dp))

            // App and firmware
            UvCard {
                Text(tr("App and firmware"), fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                if (expert) {
                    val phoneLang = tr("Phone language")
                    DropRow(tr("Language"), tr("Phone language when a pack for it exists, else English. Language packs are plain text files in the app's source, new ones arrive with app updates."),
                        if (state.language.isEmpty()) phoneLang else state.languages.firstOrNull { it.first == state.language }?.second ?: state.language,
                        listOf(phoneLang) + state.languages.map { it.second }, first = true) { picked ->
                        vm.setLanguage(if (picked == phoneLang) "" else state.languages.firstOrNull { it.second == picked }?.first ?: state.language)
                    }
                }
                if (expert) {
                    HorizontalDivider(color = uv.line)
                    if (!state.photoOnly) SwitchRow(tr("Show console"), tr("A tab with the raw messages of the sight, for troubleshooting."), state.consoleEnabled, first = true) { ctl.setConsoleEnabled(it) }
                    if (!state.photoOnly) HorizontalDivider(color = uv.line)
                    var launcher by remember { mutableStateOf(de.uvsight.app.Launcher.enabled(context)) }
                    SwitchRow(tr("Use as the home screen"), tr("For a phone that only serves the sight. On: the phone asks whether Nocked becomes its home app; choose Always. Off: the phone's choice of home app opens, so you can pick your old one again."), launcher, first = true) {
                        launcher = it; de.uvsight.app.Launcher.set(context, it)
                    }
                    HorizontalDivider(color = uv.line)
                }
                UpdateRows(vm.updates, ctl, connected, expert) { t, err -> vm.toast(t, err) }
                HorizontalDivider(color = uv.line)
                SegRow(tr("Use the app"), if (state.photoOnly) tr("Without a sight: no Bluetooth. You type the scores or score from photos; sessions, history, hints from the arrow positions, play mode and training data work, what only a sight measures does not.")
                    else tr("With the Anchored sight: connection, sessions, settings and history."), if (state.photoOnly) "Without sight" else "With sight", listOf("With sight", "Without sight"), first = true) { ctl.setPhotoOnly(it == "Without sight") }
                // the two resets are here, not among the expert settings: they are what helps when nothing else does.
                // They act on the connected sight, so they show while one is connected.
                if (!state.photoOnly && connected) {
                    HorizontalDivider(color = uv.line)
                    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(tr("Restore defaults"), color = uv.ink)
                            Text(tr("Loads the default settings into the connected sight. Tap Save afterwards to keep them, or Discard to go back."), color = uv.muted, fontSize = 13.sp)
                        }
                        Spacer(Modifier.width(8.dp))
                        SecondaryButton(tr("Restore")) { askDefaults = true }
                    }
                    HorizontalDivider(color = uv.line)
                    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(tr("Factory reset"), color = uv.ink)
                            Text(tr("Erases everything the connected sight stored and starts it as a new sight. Everything on this phone is kept."), color = uv.muted, fontSize = 13.sp)
                        }
                        Spacer(Modifier.width(8.dp))
                        SecondaryButton(tr("Reset"), danger = true) { askFactory = true }
                    }
                }
                SwitchRow(tr("Expert settings"), "", expert) { ctl.setExpert(it) }
                val li = state.loginfo
                Note(tr("App {APPVERSION}", "APPVERSION" to de.uvsight.app.BuildConfig.VERSION_NAME) + (state.hello?.let { ", firmware ${it.fw}" } ?: "") +
                    (li?.let { if (it.ok) tr(". The sight stores {v} {v2} (room for about {capacity}).", "v" to it.count, "v2" to (if (it.count == 1) tr("session") else tr("sessions")), "capacity" to (it.capacity / 1000 * 1000)) else tr(". The sight's session memory is not working.") } ?: ""))
            }
            Spacer(Modifier.height(if (state.cfgDirty) 90.dp else 24.dp))
        }

        if (connected && state.cfg != null && state.cfgDirty) {
            Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), shape = CardShape, color = uv.ink) {
                Row(Modifier.padding(start = 16.dp, end = 10.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Changes apply right away. Save them to keep them after the sight restarts."), color = uv.paper, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(6.dp))
                    TextButton(onClick = { ctl.discardSettings() }) { Text(tr("Discard"), color = uv.paper, fontWeight = FontWeight.SemiBold) }
                    PrimaryButton(tr("Save"), gold = true) { ctl.saveSettings() }
                }
            }
        }
    }

    if (askDefaults) AlertDialog(onDismissRequest = { askDefaults = false }, title = { Text(tr("Restore defaults?")) },
        text = { Text(tr("All settings go back to their defaults. Tap Save afterwards to keep them.")) },
        confirmButton = { TextButton(onClick = { askDefaults = false; ctl.restoreDefaults() }) { Text(tr("Restore"), color = uv.red) } },
        dismissButton = { TextButton(onClick = { askDefaults = false }) { Text(tr("Cancel")) } })
    if (askFactory) AlertDialog(onDismissRequest = { askFactory = false }, title = { Text(tr("Reset the sight to factory state?")) },
        text = { Text(tr("Erases everything on the sight: settings, calibration, setups and learned arrow speeds, all sessions, the name, password and trainers, badges and the battery statistics. The sight then restarts as a new sight with a new id, as if freshly built. Everything on this phone is kept; the old sight stays in the history with its sessions.")) },
        confirmButton = { TextButton(onClick = { askFactory = false; ctl.factoryReset() }) { Text(tr("Erase"), color = uv.red) } },
        dismissButton = { TextButton(onClick = { askFactory = false }) { Text(tr("Cancel")) } })
    if (askClear) AlertDialog(onDismissRequest = { askClear = false }, title = { Text(tr("Delete all sessions on the sight?")) },
        text = { Text(tr("All {loginfo}sessions stored on the sight are deleted. The sessions on this phone are kept.", "loginfo" to (state.loginfo?.let { "${it.count} " } ?: ""))) },
        confirmButton = { TextButton(onClick = { askClear = false; ctl.clearSightLog() }) { Text(tr("Delete"), color = uv.red) } },
        dismissButton = { TextButton(onClick = { askClear = false }) { Text(tr("Cancel")) } })
    if (newSetup) TextPrompt(tr("New setup"), tr("For example the arrow type. Up to 18 characters."), "", onDone = { newSetup = false; if (it != null) ctl.setupNew(it) })
    rename?.let { it -> TextPrompt(tr("Rename setup"), tr("Up to 18 characters."), it.name, onDone = { n -> rename = null; if (n != null) ctl.setupRename(it.id, n) }) }
    setupMenu?.let { it ->
        val active = it.id == state.setups?.active
        AlertDialog(onDismissRequest = { setupMenu = null }, title = { Text(it.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (active) tr("This setup is in use. To delete it, switch to another setup first.") else tr("Deleting keeps its ends in your sessions, under this name. It just can't be chosen any more."), color = uv.muted, fontSize = 14.sp)
                    if (!active) SecondaryButton(tr("Use this setup"), Modifier.fillMaxWidth()) { setupMenu = null; ctl.setupUse(it.id) }
                    SecondaryButton(tr("Rename"), Modifier.fillMaxWidth()) { setupMenu = null; rename = it }
                    SecondaryButton(tr("Reset learning"), Modifier.fillMaxWidth()) { setupMenu = null; ctl.shotReset(it.id) }
                    SecondaryButton(tr("Delete"), Modifier.fillMaxWidth(), enabled = !active, danger = true) { setupMenu = null; ctl.setupDelete(it.id) }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { setupMenu = null }) { Text(tr("Cancel")) } })
    }
}

@Composable
private fun TextPrompt(title: String, text: String, initial: String, onDone: (String?) -> Unit) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = { onDone(null) }, title = { Text(title) },
        text = { Column { Text(text, color = LocalUv.current.muted, fontSize = 14.sp); Spacer(Modifier.height(8.dp)); OutlinedTextField(value = value, onValueChange = { if (it.length <= 18) value = it }, singleLine = true) } },
        confirmButton = { TextButton(onClick = { onDone(value.trim().ifEmpty { null }) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = { onDone(null) }) { Text(tr("Cancel")) } })
}

@Composable
private fun SettingRow(it: CfgItem, first: Boolean, enabled: Boolean = true, onSet: (Double) -> Unit) {
    val uv = LocalUv.current
    val step = if (it.dec > 0) 10.0.pow(-it.dec) else 1.0
    val off = it.zero && it.v == 0.0
    var value by remember(it.v) { mutableStateOf(it.v) }
    var text by remember(it.v) { mutableStateOf(fmt(if (off) it.min else it.v, it.dec)) }
    if (!first) HorizontalDivider(color = uv.line)
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(LABELS[it.k] ?: it.k, color = uv.ink)
            Text(shownValue(it, value), fontWeight = FontWeight.Bold, color = uv.ink)
        }
        Text(tr("{d} Default {def}, range {shownValue} to {shownValue2}.", "d" to (DESCS[it.k] ?: (it.d + ".")), "def" to (shownValue(it, it.def)), "shownValue" to (shownValue(it, it.min)), "shownValue2" to (shownValue(it, it.max))), color = uv.muted, fontSize = 13.sp)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val steps = ((it.max - it.min) / step).roundToInt() - 1
            Slider(value = (if (off) it.min else value).toFloat(), onValueChange = { v -> val r = (v / step).roundToInt() * step; value = r; text = fmt(r, it.dec) },
                onValueChangeFinished = { onSet(value) }, valueRange = it.min.toFloat()..it.max.toFloat(), steps = if (steps in 1..400) steps else 0,
                enabled = enabled && !off, modifier = Modifier.weight(1f), colors = SliderDefaults.colors(thumbColor = uv.gold, activeTrackColor = uv.gold))
            Spacer(Modifier.width(8.dp))
            OutlinedTextField(value = text, onValueChange = { text = it }, enabled = enabled && !off, singleLine = true, modifier = Modifier.width(96.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { text.replace(',', '.').toDoubleOrNull()?.let { v -> val c = v.coerceIn(it.min, it.max); value = c; text = fmt(c, it.dec); onSet(c) } }))
            if (it.zero) {
                Checkbox(checked = off, onCheckedChange = { on -> onSet(if (on) 0.0 else it.def) }, enabled = enabled)
                Text(tr("Off"), color = uv.muted, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun CalCard(state: AppState, ctl: SightController) {
    val uv = LocalUv.current
    val lv = state.level
    if (state.calStep == 0) {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr("Calibration"), color = uv.ink)
                Text(if (lv?.cal == true) tr("Calibrated.") else tr("Not calibrated yet. Everything in this group needs it."), color = uv.muted, fontSize = 13.sp)
            }
            SecondaryButton(tr("Calibrate")) { ctl.calStart() }
        }
        return
    }
    val text = when {
        state.calBusy -> tr("Measuring. Keep the bow still…")
        state.calStep == 1 -> tr("Step 1 of 2: Put the bow in a stand, level it with the bubble and aim horizontally. Then tap Measure and keep the bow still.")
        state.calStep == 2 -> tr("Step 2 of 2: Keep the bow level, but aim clearly up, arrow tip up, at least 20 degrees. Then tap Measure and keep it still.")
        else -> tr("Calibration saved. Check the cant reading in a session: it should stay near 0° with the bubble centred.")
    }
    Surface(Modifier.fillMaxWidth().padding(vertical = 8.dp), shape = SmallShape, color = uv.surface, border = androidx.compose.foundation.BorderStroke(2.dp, uv.gold)) {
        Column(Modifier.padding(12.dp)) {
            Text(text)
            if (state.calError.isNotEmpty()) Text(state.calError, color = uv.red)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (state.calStep < 3 && !state.calBusy) PrimaryButton(tr("Measure")) { ctl.calMeasure() }
                if (!state.calBusy) SecondaryButton(if (state.calStep == 3) tr("Done") else tr("Cancel")) { ctl.calCancel() }
            }
        }
    }
}

/** "Runs on this phone: arrows GPU, 140 ms · face CPU, 60 ms", or null before the test run. */
private fun runLine(mi: de.uvsight.app.ModelInfo): String? {
    fun part(label: String, r: de.uvsight.app.RunInfo?) = r?.let {
        val cache = when (it.gpuCache) { true -> tr("kernel cache works"); false -> tr("no kernel cache, first run {ms} ms", "ms" to (it.gpuFirstMs ?: 0)); null -> null }
        "$label ${if (it.backend == "gpu") "GPU" else "CPU"}, ${it.ms} ms" +
            (if (it.backend == "cpu" && it.gpuMs != null) " (" + tr("GPU {ms} ms", "ms" to it.gpuMs) + (cache?.let { c -> ", $c" } ?: "") + ")" else cache?.let { c -> " ($c)" } ?: "")
    }
    val parts = listOfNotNull(if (mi.arrows != null) part(tr("arrows"), mi.arrowsRun) else null, if (mi.face != null) part(tr("face"), mi.faceRun) else null)
    return if (parts.isEmpty()) null else tr("Runs on this phone:") + " " + parts.joinToString(" · ")
}

/** The sight's own calibration of the shot threshold: what it is doing or found, and the button to run it (again). */
@Composable
private fun ShotCalRow(c: de.uvsight.core.ShotCalInfo, ctl: SightController) {
    val uv = LocalUv.current
    fun g(v: Double?) = fmt(v ?: 0.0, 1)
    HorizontalDivider(color = uv.line)
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        Text(tr("Calibrate the shot threshold automatically"), color = uv.ink)
        Text(if (c.needShots > 0) tr("While you train, the sight notes every impact. When you score an end, the strongest impacts were your shots, as many as you scored arrows; the rest was something else, like nocking or setting the bow down. After {shots} shots from at least {ends} ends, the sight puts the threshold between the two. Score every end with all its arrows, misses as M.", "shots" to c.needShots, "ends" to c.need)
            else tr("During one training session the sight notes every impact. When you score an end, the strongest impacts were your shots, as many as you scored arrows; the rest was something else, like nocking or setting the bow down. When the session ends, the sight puts the threshold between the two. Score every end with all its arrows, misses as M."), color = uv.muted, fontSize = 13.sp)
        Spacer(Modifier.height(6.dp))
        Text(when (c.state) {
            "running" -> if (c.needShots > 0) tr("Running: {shots} of {needShots} shots collected, from {ends} ends (at least {need} are needed). Until then the sight counts with {cur} g.", "shots" to c.shots, "needShots" to c.needShots, "ends" to c.ends, "need" to c.need, "cur" to g(c.cur))
                else tr("Running: {ends} ends collected, at least {need} are needed ({shots} shots, {noise} other impacts). The threshold is set when the session ends; until then the sight counts with {cur} g.", "ends" to c.ends, "need" to c.need, "shots" to c.shots, "noise" to c.noise, "cur" to g(c.cur))
            "done" -> tr("Calibrated: {thr} g. Your weak shots started at {shotLo} g, other impacts reached {noiseHi} g.", "thr" to g(c.thr), "shotLo" to g(c.shotLo), "noiseHi" to g(c.noiseHi)) +
                (if (c.cur != null && c.thr != null && kotlin.math.abs(c.cur!! - c.thr!!) > 0.05) " " + tr("Changed by hand since, to {cur} g.", "cur" to g(c.cur)) else "")
            "failed" -> tr("Not possible: your shots (from {shotLo} g) and other impacts (up to {noiseHi} g) were not clearly apart, so no threshold separates them. The threshold stays at {cur} g. Check that the sight sits firmly on the bow, then calibrate again.", "shotLo" to g(c.shotLo), "noiseHi" to g(c.noiseHi), "cur" to g(c.cur))
            "off" -> tr("Switched off. The threshold stays at {cur} g.", "cur" to g(c.cur))
            else -> tr("Not calibrated yet: the sight does it by itself while you train next.")
        }, color = if (c.state == "failed") uv.red else uv.ink, fontSize = 13.sp)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (c.state) {
                "running" -> SecondaryButton(tr("Stop the calibration"), Modifier.weight(1f)) { ctl.shotCalCancel() }
                "none" -> SecondaryButton(tr("Do not calibrate"), Modifier.weight(1f)) { ctl.shotCalCancel() }
                else -> SecondaryButton(if (c.state == "off") tr("Calibrate in the next session") else tr("Calibrate again"), Modifier.weight(1f)) { ctl.shotCalStart() }
            }
        }
    }
}
