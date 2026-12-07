package de.uvsight.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.outlined.GpsFixed
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import de.uvsight.app.R
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.uvsight.app.SightBle
import de.uvsight.app.SightViewModel
import de.uvsight.core.AppState
import de.uvsight.core.ConnState
import de.uvsight.core.View
import de.uvsight.core.tr

@Composable
fun UvSightApp(vm: SightViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val ctl = vm.controller
    val uv = LocalUv.current
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var snackError by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        vm.toasts.collect { t -> snackError = t.error; snackbar.showSnackbar(t.text, duration = SnackbarDuration.Short) }
    }
    var pairing by remember { mutableStateOf(false) }                 // the pairing dialog is open
    var bleGranted by remember { mutableStateOf(SightBle.hasPermissions(context)) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        // Notifications are optional; Bluetooth is not
        val bleOk = SightBle.requiredPermissions().all { granted[it] == true }
        if (bleOk) { bleGranted = true; if (!pairing) ctl.connect() } else vm.toast(tr("Bluetooth permission is needed to find the sight."), true)
    }
    val wantedPermissions = {
        val wanted = SightBle.requiredPermissions().toMutableList()
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            wanted.add(android.Manifest.permission.POST_NOTIFICATIONS)
        wanted
    }
    // the first start: no sight known yet, so ask which one is yours
    LaunchedEffect(Unit) { if (!state.photoOnly && state.sights.isEmpty()) pairing = true }
    var photoFile by remember { mutableStateOf<java.io.File?>(null) }
    var celebration by remember { mutableStateOf<de.uvsight.core.CoreEvent.Celebrate?>(null) }
    LaunchedEffect(Unit) { ctl.events.collect { e -> if (e is de.uvsight.core.CoreEvent.Celebrate && state.game.enabled) celebration = e } }
    val connect: () -> Unit = {
        val wanted = wantedPermissions()
        if (state.sights.isEmpty()) pairing = true                                   // no sight known: choose one first
        else if (SightBle.hasPermissions(context) && wanted.size == SightBle.requiredPermissions().size) ctl.connect() else permLauncher.launch(wanted.toTypedArray())
    }

    Scaffold(
        containerColor = uv.paper,
        topBar = { Header(state) },
        bottomBar = {
            NavigationBar(containerColor = uv.surface) {
                val tabs = buildList {
                    if (!state.photoOnly) add(Triple(View.STATUS, tr("Status"), Icons.Outlined.Speed))
                    add(Triple(View.TRAINING, if (state.photoOnly) tr("Training") else if (state.group.role == "trainer") tr("Board") else tr("Training"), Icons.Outlined.GpsFixed))
                    add(Triple(View.HISTORY, tr("History"), Icons.Filled.History))
                    add(Triple(View.SETTINGS, tr("Settings"), Icons.Filled.Settings))
                    if (state.consoleEnabled && state.expert && !state.photoOnly) add(Triple(View.CONSOLE, tr("Console"), Icons.Filled.Terminal))
                }
                for ((v, label, icon) in tabs) {
                    NavigationBarItem(selected = state.view == v, onClick = { ctl.setView(v) },
                        icon = { Icon(icon, contentDescription = label) }, label = { FitText(label, fontSize = 12.sp) },   // shrinks on narrow screens instead of breaking the word
                        colors = NavigationBarItemDefaults.colors(selectedIconColor = uv.ink, selectedTextColor = uv.ink,
                            unselectedIconColor = uv.muted, unselectedTextColor = uv.muted, indicatorColor = uv.gold.copy(alpha = 0.35f)))
                }
            }
        },
        snackbarHost = {
            SnackbarHost(snackbar) { data ->
                Snackbar(snackbarData = data, containerColor = if (snackError) uv.red else uv.ink, contentColor = if (snackError) Color.White else uv.paper)
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            // without a sight there is no Status and no Console
            val view = if (state.photoOnly && (state.view == View.STATUS || state.view == View.CONSOLE)) View.TRAINING else state.view
            when (view) {
                View.STATUS -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) { StatusScreen(state, ctl, connect) }
                View.TRAINING -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
                    if (state.group.role == "trainer" && !state.photoOnly) TrainerScreen(state, ctl, vm) else TrainingScreen(state, ctl, vm, onPhoto = { photoFile = it })
                }
                View.HISTORY -> HistoryScreen(state, ctl, vm)
                View.SETTINGS -> SettingsScreen(state, ctl, vm, onPair = { pairing = true })
                View.CONSOLE -> ConsoleScreen(state, ctl)
            }
        }
    }

    photoFile?.let { f -> PhotoScoringScreen(vm, f, onClose = { photoFile = null }) }
    if (pairing) PairDialog(state, ctl, vm, allowed = bleGranted, requestPermissions = { permLauncher.launch(wantedPermissions().toTypedArray()) }, onClose = { pairing = false })
    celebration?.let { c -> Celebration(c) { celebration = null } }

    // ---- dialogs driven by the controller ----
    state.confirm?.let { c ->
        val rest = c.counted - c.entered
        AlertDialog(onDismissRequest = { ctl.answerConfirm("no") },
            title = { Text(tr("End {end}: counts differ", "end" to c.end)) },
            text = { Text(tr("The sight counted {counted} {counted2}, you entered {entered} {entered2}. ", "counted" to c.counted, "counted2" to (if (c.counted == 1) tr("shot") else tr("shots")), "entered" to c.entered, "entered2" to (if (c.entered == 1) tr("score") else tr("scores"))) +
                if (c.canSplit) tr("Forgot to save the last end? Split saves your {entered} scores as this end and keeps the other {rest} {rest2} for the next one.", "entered" to c.entered, "rest" to rest, "rest2" to (if (rest == 1) tr("shot") else tr("shots")))
                else tr("Save with your {entered} scores?", "entered" to c.entered)) },
            confirmButton = {
                Row {
                    if (c.canSplit) TextButton(onClick = { ctl.answerConfirm("split") }) { Text(tr("Split")) }
                    TextButton(onClick = { ctl.answerConfirm("yes") }) { Text(tr("Save anyway")) }
                }
            },
            dismissButton = { TextButton(onClick = { ctl.answerConfirm("no") }) { Text(tr("Edit scores")) } })
    }
    if (state.introduceSight) NewSightDialog(state, ctl)
    state.crash?.let { c -> CrashDialog(c, ctl) }
    state.afterClearCount?.let { n ->
        AlertDialog(onDismissRequest = { ctl.afterClearAnswer(false) },
            title = { Text(tr("{n} {n2} deleted on the sight", "n" to n, "n2" to (if (n == 1) tr("session") else tr("sessions")))) },
            text = { Text(tr("Copy the sessions from this phone back to the sight? Choose No if you give the sight away. Automatic sync is then switched off.")) },
            confirmButton = { TextButton(onClick = { ctl.afterClearAnswer(true) }) { Text(tr("Copy back")) } },
            dismissButton = { TextButton(onClick = { ctl.afterClearAnswer(false) }) { Text("No") } })
    }
    state.copyChoice?.let { list ->
        val checked = remember(list) { mutableStateOf(list.map { it.key }.toSet()) }
        WideDialog(onDismiss = { ctl.chooseCopies(emptySet()) },
            title = { Text(tr("Copy to the sight")) },
            buttons = {
                TextButton(onClick = { ctl.chooseCopies(emptySet()) }) { Text(tr("Cancel")) }
                TextButton(onClick = { ctl.chooseCopies(checked.value) }, enabled = checked.value.isNotEmpty()) { Text(if (checked.value.isEmpty()) tr("Copy") else tr("Copy {checked}", "checked" to checked.value.size)) }
            }) {
                Column {
                    Text(tr("{list} {list2} on this phone but not on the sight. Untick the ones you don't want to copy.", "list" to list.size, "list2" to (if (list.size == 1) tr("session is") else tr("sessions are"))), color = uv.muted, fontSize = 14.sp)
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                        Text(tr("{checked} of {list} selected", "checked" to checked.value.size, "list" to list.size), color = uv.muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = { checked.value = list.map { it.key }.toSet() }) { Text(tr("All")) }
                        TextButton(onClick = { checked.value = emptySet() }) { Text(tr("None")) }
                    }
                    Column {
                        for (r in list) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = checked.value.contains(r.key), onCheckedChange = { on -> checked.value = if (on) checked.value + r.key else checked.value - r.key })
                                Column(Modifier.weight(1f)) {
                                    Text(fmtDate(r), fontWeight = FontWeight.SemiBold)
                                    Text(tr("{ends} ends, {scored} arrows", "ends" to r.ends, "scored" to r.scored) + if (r.hidden) tr(", removed from this phone") else "", color = uv.muted, fontSize = 13.sp)
                                }
                                Text(de.uvsight.core.fmt(r.avg, 2), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
    }
}

@Composable
private fun Header(state: AppState) {
    val uv = LocalUv.current
    val text = when {
        state.photoOnly -> tr("Without a sight")
        state.conn == ConnState.OFF && state.sightAsleep -> tr("Sight asleep")
        state.conn == ConnState.OFF && state.autoReconnect -> tr("Reconnecting…")
        state.conn == ConnState.OFF -> tr("Not connected")
        state.conn == ConnState.CONNECTING -> tr("Connecting")
        else -> tr("Connected") + (state.sight?.let { " · ${it.label}" } ?: "")
    }
    val dot = when {
        state.conn == ConnState.CONNECTED -> uv.ok
        state.conn == ConnState.CONNECTING || (state.conn == ConnState.OFF && state.autoReconnect) -> uv.gold
        else -> uv.line
    }
    Row(Modifier.fillMaxWidth().background(uv.paper).statusBarsPadding().padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        // The app's name in its own face (Saira Stencil One, OFL; see LICENSES/)
        Text(tr("Nocked"), fontSize = 24.sp, fontFamily = FontFamily(Font(R.font.saira_stencil_one)), color = uv.ink, modifier = Modifier.weight(1f))
        Box(Modifier.size(10.dp).background(dot, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(text, color = uv.muted, fontSize = 14.sp)
    }
}

/** The sight restarted by itself: say what happened and offer the report to share (Android's share sheet, e.g. a messenger). */
@Composable
private fun CrashDialog(c: de.uvsight.core.CrashNotice, ctl: de.uvsight.core.SightController) {
    val context = LocalContext.current
    val info = c.info
    AlertDialog(onDismissRequest = { ctl.crashClosed() },
        title = { Text(tr("The sight restarted unexpectedly")) },
        text = {
            Text(listOfNotNull(
                de.uvsight.core.CrashReport.kindText(info.kind),
                if (info.session) tr("A session was running; the sight ended it and it is saved.") else null,
                if (de.uvsight.core.CrashReport.isFirmwareError(info.kind)) tr("Please share the report with the developer, it helps to find the error.")
                else tr("If that was not you, share the report with the developer."),
            ).joinToString("\n\n"))
        },
        confirmButton = {
            TextButton(onClick = {
                val text = de.uvsight.core.CrashReport.text(c, de.uvsight.app.BuildConfig.VERSION_NAME,
                    "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}", android.os.Build.VERSION.RELEASE)
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(android.content.Intent.EXTRA_SUBJECT, tr("Nocked crash report"))
                    putExtra(android.content.Intent.EXTRA_TEXT, text)
                }
                runCatching { context.startActivity(android.content.Intent.createChooser(send, tr("Share the report"))) }
                ctl.crashClosed()
            }) { Text(tr("Share report")) }
        },
        dismissButton = { TextButton(onClick = { ctl.crashClosed() }) { Text(tr("Close")) } })
}
