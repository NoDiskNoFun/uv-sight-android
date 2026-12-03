package de.uvsight.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.uvsight.app.FirmwareFlasher
import de.uvsight.app.FirmwareRelease
import de.uvsight.app.UpdateManager
import de.uvsight.core.CatalogModel
import de.uvsight.core.ConnState
import de.uvsight.core.SightController
import de.uvsight.core.fmt
import de.uvsight.core.tr
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The guided firmware update: one window, six numbered steps, the current one explained in full. Nothing to
 * pick: the app downloads the file, waits for the cable, puts the sight into update mode, asks Android for
 * the USB drive, copies the file and waits for the sight to come back.
 */
@Composable
fun FirmwareUpdateDialog(rel: FirmwareRelease, updates: UpdateManager, ctl: SightController, onClose: () -> Unit) {
    val uv = LocalUv.current
    val context = LocalContext.current
    val flasher = remember { FirmwareFlasher(context) }
    val st by flasher.state.collectAsState()
    val busy by updates.busy.collectAsState()

    LaunchedEffect(rel.firmware) {
        flasher.run(rel.firmware,
            download = { updates.downloadFirmware(rel) },
            connected = { ctl.state.value.conn == ConnState.CONNECTED },
            startDfu = { ctl.dfu() },
            reconnected = { ctl.state.value.let { s -> if (s.conn == ConnState.CONNECTED) s.hello?.fw else null } })
    }

    val finished = st.done || st.error != null
    AlertDialog(onDismissRequest = { if (finished) onClose() },
        title = { Text(tr("Firmware update to {version}", "version" to rel.firmware)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (n in 1..FirmwareFlasher.STEPS) {
                    val current = n == st.step
                    val passed = n < st.step || (current && st.done)
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
                        if (current && !finished) CircularProgressIndicator(Modifier.size(18.dp).padding(top = 2.dp), strokeWidth = 2.dp, color = uv.gold)
                        else Text(if (passed) "✓" else "$n.", color = if (passed) uv.ok else if (current) uv.ink else uv.muted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(18.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(FirmwareFlasher.stepTitle(n), color = if (current) uv.ink else uv.muted, fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal, fontSize = 15.sp)
                            if (current) {
                                val text = st.error ?: st.detail
                                if (text.isNotEmpty()) Text(text, color = if (st.error != null) uv.red else uv.ink, fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp))
                                st.hint?.let { Text(it, color = uv.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp)) }
                                val p = if (n == 1) busy?.let { b -> if (b.total > 0) b.done.toFloat() / b.total else -1f } ?: -1f else st.progress
                                if (!finished && (n == 1 || n == 5)) {
                                    Spacer(Modifier.height(6.dp))
                                    if (p >= 0f) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth(), color = uv.gold)
                                    else LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = uv.gold)
                                }
                            }
                        }
                    }
                }
                if (st.error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(tr("Keep the sight connected over Bluetooth, check the USB-C cable and start the update again from Settings."), color = uv.muted, fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            if (finished) TextButton(onClick = onClose) { Text(tr("Close")) }
            else if (st.step == 2) TextButton(onClick = { flasher.confirm() }) { Text(tr("Next")) }
        },
        dismissButton = { if (!finished && st.step <= 2) TextButton(onClick = onClose) { Text(tr("Cancel")) } })
}

/** The update rows of the App and firmware card: last check, daily check, and the two update buttons. */
@Composable
fun UpdateRows(updates: UpdateManager, ctl: SightController, connected: Boolean, expert: Boolean, toast: (String, Boolean) -> Unit) {
    val uv = LocalUv.current
    val status by updates.status.collectAsState()
    val busy by updates.busy.collectAsState()
    val appState by ctl.state.collectAsState()
    var checking by remember { androidx.compose.runtime.mutableStateOf(false) }
    var fwDialog by remember { androidx.compose.runtime.mutableStateOf<FirmwareRelease?>(null) }
    var auto by remember { androidx.compose.runtime.mutableStateOf(updates.auto) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    val appNew = status.app?.takeIf { it.build > de.uvsight.app.BuildConfig.VERSION_CODE }
    val fw = status.firmware
    val sightFw = appState.hello?.fw
    val fwNew = fw != null && sightFw != null && UpdateManager.newerVersion(fw.firmware, sightFw)

    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(tr("Updates"), color = uv.ink)
            val line = when {
                checking -> tr("Looking for new versions…")
                status.error != null -> tr("The last check failed: {error}", "error" to status.error)
                status.checkedAt == 0L -> tr("Not checked yet. New builds of the app and of the sight's firmware are published on GitHub by the project.")
                appNew == null && (fw == null || sightFw == null || !fwNew) -> tr("Checked {time}: everything is up to date.", "time" to ago(status.checkedAt))
                else -> tr("Checked {time}.", "time" to ago(status.checkedAt))
            }
            Text(line, color = uv.muted, fontSize = 13.sp)
        }
        Spacer(Modifier.width(8.dp))
        SecondaryButton(tr("Check now"), enabled = !checking) {
            checking = true
            scope.launch { val r = updates.check(); checking = false; if (r.error != null) toast(r.error, true) }
        }
    }
    // the daily check is an expert setting; hidden, it keeps working as it is set
    if (expert) SwitchRow(tr("Check daily"), tr("Once a day, while the app is open, it looks on GitHub for a newer app build and newer firmware and tells you with a notification. Nothing is installed by itself."), auto) { auto = it; updates.setAuto(it) }
    if (appNew != null) {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr("Nocked {version} is available", "version" to appNew.versionName.ifEmpty { "build ${appNew.build}" }), color = uv.ink)
                Text(if (busy?.what == tr("app")) tr("Downloading… {pct} %", "pct" to pct(busy)) else tr("You have {version}. The download opens Android's installer; the app keeps its data. The first time, Android asks you to allow installs from Nocked: switch it on and tap Update again.", "version" to de.uvsight.app.BuildConfig.VERSION_NAME), color = uv.muted, fontSize = 13.sp)
            }
            Spacer(Modifier.width(8.dp))
            PrimaryButton(tr("Update"), gold = true, enabled = busy == null) {
                scope.launch {
                    val ok = runCatching { updates.installApp(appNew) }
                    ok.exceptionOrNull()?.let { toast(it.message ?: tr("The download failed."), true) }
                    if (ok.getOrNull() == false) toast(tr("Allow Nocked to install apps, then tap Update again."), false)
                }
            }
        }
    }
    if (fw != null) {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (fwNew) tr("Firmware {version} is available for the sight", "version" to fw.firmware) else tr("Firmware {version}", "version" to fw.firmware), color = uv.ink)
                Text(when {
                    !connected || sightFw == null -> tr("Connect the sight over Bluetooth first (Status tab). The update then goes over a USB-C cable between the sight and this phone; the app guides you step by step.")
                    fwNew -> tr("The sight has {version}. The update goes over a USB-C cable between the sight and this phone; the app guides you step by step.", "version" to sightFw)
                    else -> tr("The sight already has this version. You can install it again if something is wrong with it.")
                }, color = uv.muted, fontSize = 13.sp)
            }
            Spacer(Modifier.width(8.dp))
            val ready = busy == null && connected && sightFw != null
            if (fwNew) PrimaryButton(tr("Update"), gold = true, enabled = ready) { fwDialog = fw }
            else SecondaryButton(tr("Install"), enabled = ready) { fwDialog = fw }
        }
    } else if (status.checkedAt != 0L && status.error == null && connected) {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp)) { Text(tr("No firmware release was found on GitHub."), color = uv.muted, fontSize = 13.sp) }
    }
    fwDialog?.let { FirmwareUpdateDialog(it, updates, ctl, onClose = { fwDialog = null }) }
}

/**
 * The detection models the project publishes on GitHub: one row per category (fast, medium, strong) with the
 * download size, the training date and what the trainer measured, shown before anything is downloaded. Download
 * installs a category, Update replaces the installed one by a newer one of its category, and the model that was
 * installed before stays on the phone as a way back. Nothing is downloaded without a tap; on a connection that
 * counts the data the app asks first.
 */
@Composable
fun ModelDownloadRows(updates: UpdateManager, installed: de.uvsight.app.ModelInfo?, previous: de.uvsight.app.ModelInfo?, enabled: Boolean, expert: Boolean,
                      toast: (String, Boolean) -> Unit, install: suspend (java.io.File, CatalogModel) -> Unit, usePrevious: () -> Unit) {
    val uv = LocalUv.current
    val status by updates.status.collectAsState()
    val busy by updates.busy.collectAsState()
    var checking by remember { androidx.compose.runtime.mutableStateOf(false) }
    var working by remember { androidx.compose.runtime.mutableStateOf<String?>(null) }      // the category being downloaded and installed
    var ask by remember { androidx.compose.runtime.mutableStateOf<CatalogModel?>(null) }    // waiting for the yes to a download on mobile data
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val catalog = status.models
    fun start(m: CatalogModel) {
        working = m.category
        scope.launch {
            runCatching { val f = updates.downloadModel(m); install(f, m) }.onFailure { toast(it.message ?: tr("The download failed."), true) }
            working = null
        }
    }
    fun begin(m: CatalogModel) { if (updates.metered()) ask = m else start(m) }

    HorizontalDivider(color = uv.line)
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(tr("Models from GitHub"), color = uv.ink)
            Text(when {
                checking -> tr("Looking for models…")
                catalog == null && status.checkedAt == 0L -> tr("Not checked yet. The project publishes three models to choose from: fast, medium and strong.")
                catalog == null || catalog.models.isEmpty() -> tr("No models are published yet.")
                else -> tr("Fast is small and quick, strong the most exact and the slowest, medium lies between. After a download the app measures how long a photo takes on this phone.")
            }, color = uv.muted, fontSize = 13.sp)
        }
        Spacer(Modifier.width(8.dp))
        SecondaryButton(tr("Check now"), enabled = !checking && working == null) {
            checking = true
            scope.launch { val r = updates.check(); checking = false; if (r.error != null) toast(r.error, true) }
        }
    }
    for (m in catalog?.models ?: emptyList()) {
        val mine = installed?.category == m.category
        val newer = mine && (m.trainedMs ?: 0L) > (installed?.trained ?: 0L) + 1000
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(categoryLabel(m.category) + (if (newer) " · " + tr("newer than yours") else if (mine) " · " + tr("installed") else ""), color = uv.ink, fontWeight = if (mine) FontWeight.SemiBold else FontWeight.Normal)
                // without expert settings one number: the accuracy of both models together
                if (expert) Text(modelLine(m), color = uv.muted, fontSize = 13.sp)
                else m.accuracy?.let { Text(tr("Accuracy {pct} %", "pct" to it), color = uv.muted, fontSize = 13.sp) }
                if (newer && !expert) installed?.eval?.let { e -> de.uvsight.core.ModelAccuracy.percent(e.arrows, e.found, e.falseAlarms, e.ringAccuracy, e.facePhotos, e.faceFound, e.faceRingAccuracy) }?.let {
                    Text(tr("Yours: accuracy {pct} %", "pct" to it), color = uv.muted, fontSize = 13.sp)
                }
                // what the installed model of this category scored, to compare (its own validation photos, so only roughly)
                if (newer && expert) installed?.eval?.let { e ->
                    val yours = listOfNotNull(
                        if (e.found != null && e.arrows != null) tr("arrows found {found} of {arrows}", "found" to e.found, "arrows" to e.arrows) else null,
                        e.falseAlarms?.let { tr("{n} false alarms", "n" to it) },
                        e.ringAccuracy?.let { tr("rings right {pct} %", "pct" to (it * 100).roundToInt()) }).joinToString(" · ")
                    if (yours.isNotEmpty()) Text(tr("Yours: {numbers}", "numbers" to yours), color = uv.muted, fontSize = 13.sp)
                }
                if (working == m.category) {
                    val b = busy
                    Text(if (b != null) tr("Downloading… {pct} %", "pct" to pct(b)) else tr("Installing and testing…"), color = uv.ink, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                    if (b != null && b.total > 0) LinearProgressIndicator(progress = { b.done.toFloat() / b.total }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp), color = uv.gold, trackColor = uv.line)
                }
            }
            Spacer(Modifier.width(8.dp))
            val free = enabled && working == null && busy == null
            when {
                newer -> PrimaryButton(tr("Update"), gold = true, enabled = free) { begin(m) }
                !mine -> SecondaryButton(tr("Download"), enabled = free) { begin(m) }
            }
        }
    }
    previous?.let { p ->
        HorizontalDivider(color = uv.line)
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr("Previous model"), color = uv.ink)
                Text((if (expert) listOfNotNull(p.category?.let { categoryLabel(it) }, p.name, p.trained?.let { tr("trained {date}", "date" to day(it)) })
                      else listOfNotNull(p.category?.let { categoryLabel(it) }, p.eval?.let { e -> de.uvsight.core.ModelAccuracy.percent(e.arrows, e.found, e.falseAlarms, e.ringAccuracy, e.facePhotos, e.faceFound, e.faceRingAccuracy) }?.let { tr("accuracy {pct} %", "pct" to it) })).joinToString(" · ") + ". " +
                    tr("Kept on the phone in case the new one does worse."), color = uv.muted, fontSize = 13.sp)
            }
            Spacer(Modifier.width(8.dp))
            SecondaryButton(tr("Use it again"), enabled = enabled && working == null) { usePrevious() }
        }
    }
    ask?.let { m ->
        AlertDialog(onDismissRequest = { ask = null }, title = { Text(tr("Download on mobile data?")) },
            text = { Text(tr("The {category} model is a download of {size}, and this connection counts the data.", "category" to categoryLabel(m.category), "size" to megabytes(m.size))) },
            confirmButton = { TextButton(onClick = { ask = null; start(m) }) { Text(tr("Download")) } },
            dismissButton = { TextButton(onClick = { ask = null }) { Text(tr("Cancel")) } })
    }
}

private fun categoryLabel(c: String) = when (c) { "fast" -> tr("Fast"); "medium" -> tr("Medium"); "strong" -> tr("Strong"); else -> c }
private fun megabytes(bytes: Long) = if (bytes >= 10 * 1_048_576L) "${bytes / 1_048_576} MB" else fmt(bytes / 1_048_576.0, 1) + " MB"
private fun day(ms: Long): String = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(ms))
/** "6.1 MB · trained 3 Dec 2026 · arrows found 138 of 151 · 6 false alarms · rings right 90 % · face found 26 of 26" */
private fun modelLine(m: CatalogModel): String = listOfNotNull(
    megabytes(m.size), m.trainedMs?.let { tr("trained {date}", "date" to day(it)) },
    m.eval?.let { e -> if (e.found != null && e.arrows != null) tr("arrows found {found} of {arrows}", "found" to e.found, "arrows" to e.arrows) else null },
    m.eval?.falseAlarms?.let { tr("{n} false alarms", "n" to it) },
    m.eval?.ringAccuracy?.let { tr("rings right {pct} %", "pct" to (it * 100).roundToInt()) },
    m.eval?.let { e -> if (e.faceFound != null && (e.facePhotos ?: 0) > 0) tr("face found {found} of {photos}", "found" to e.faceFound, "photos" to e.facePhotos) else null },
).joinToString(" · ")

private fun pct(b: de.uvsight.app.Downloading?): Int = if (b == null || b.total <= 0) 0 else (b.done * 100 / b.total).toInt()

private fun ago(t: Long): String {
    val m = (System.currentTimeMillis() - t) / 60_000
    return when {
        m < 1 -> tr("just now")
        m < 60 -> tr("{n} min ago", "n" to m)
        m < 48 * 60 -> tr("{n} h ago", "n" to m / 60)
        else -> tr("{n} days ago", "n" to m / 1440)
    }
}

/** Remove a sight's lock over a USB-C cable (the firmware's "group clear", which works over USB even when the sight is locked). */
@Composable
fun UsbUnlockButton(ctl: SightController, toast: (String, Boolean) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val link = androidx.compose.runtime.remember { de.uvsight.app.UsbSerialLink(context) }
    var busy by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    SecondaryButton(tr("Remove the lock over USB"), modifier, enabled = !busy, danger = true) {
        val dev = link.sightSerial()
        when {
            dev == null && !link.anyUsbDevice() -> toast(tr("Plug the sight into this phone with a USB-C cable first."), true)
            dev == null -> toast(tr("The sight was not recognised over USB. Check that the cable carries data (some only charge)."), true)
            else -> {
                busy = true
                scope.launch {
                    val r = runCatching { link.command(dev, "group clear") }
                    busy = false
                    r.onSuccess { reply ->
                        val ok = reply.contains("clear", true) || reply.contains("No password", true) || reply.contains("removed", true)
                        if (ok) { toast(tr("The lock is removed. Connecting again…"), false); ctl.greetAgain() }
                        else toast(tr("The sight answered: {reply}", "reply" to reply.take(120).ifEmpty { tr("nothing") }), true)
                    }.onFailure { toast(it.message ?: tr("The command could not be sent to the sight."), true) }
                }
            }
        }
    }
}
