package de.uvsight.core

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * A restart of the sight nobody asked for, as the app shows it once: what the sight reported, which sight it was,
 * when the app noticed and the last console lines before (the console survives a lost link, so they reach back to
 * the moment the sight went away when the app was connected then).
 */
data class CrashNotice(val info: CrashInfo, val fw: String, val sightName: String?, val sightId: String?,
                       val atMs: Long, val console: List<ConsoleLine>)

object CrashReport {
    /** Console lines that go into the report, newest last. */
    const val CONSOLE_LINES = 60
    private const val LINE_MAX = 300

    /** What the kind of restart means, for the pop-up and the report. */
    fun kindText(kind: String): String = when (kind) {
        "fault" -> tr("The sight's firmware ran into an error and restarted itself.")
        "lockup" -> tr("The sight's processor got stuck and the chip restarted it.")
        "watchdog" -> tr("The sight's firmware stopped responding and was restarted.")
        "power" -> tr("The sight lost power for a moment although the battery still had charge, for example a loose battery plug.")
        else -> tr("The sight restarted for a reason it could not tell.")
    }

    /** A firmware error (worth sending to the developer), as opposed to a power cut. */
    fun isFirmwareError(kind: String) = kind == "fault" || kind == "lockup" || kind == "watchdog"

    /** The plain text that is shared (e.g. in a messenger): everything needed to look into the restart. */
    fun text(n: CrashNotice, appVersion: String, phone: String, android: String, zone: ZoneId = ZoneId.systemDefault()): String {
        val c = n.info
        val at = Instant.ofEpochMilli(n.atMs).atZone(zone).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
        val sight = listOfNotNull(n.sightName?.takeIf { it.isNotBlank() }, n.sightId?.let { "id $it" }).joinToString(", ").ifEmpty { "?" }
        val lines = ArrayList<String>()
        lines += tr("Nocked crash report")
        lines += tr("Sight: {sight}, firmware {fw}", "sight" to sight, "fw" to n.fw)
        lines += tr("What happened: {kind} ({code})", "kind" to kindText(c.kind), "code" to c.kind.ifEmpty { "?" })
        lines += tr("Unexpected restarts so far: {n}", "n" to c.count)
        lines += if (c.session) tr("A running session was ended by it (it is saved).") else tr("No session was running.")
        if (c.mv > 0) lines += tr("Battery right after the restart: {v} V", "v" to fmt(c.mv / 1000.0, 2))
        lines += tr("Reset reason of the chip: {rr}", "rr" to c.rr.ifEmpty { "?" })
        lines += tr("App {app} on {phone}, Android {android}", "app" to appVersion, "phone" to phone, "android" to android)
        lines += tr("Noticed by the app: {time}", "time" to at)
        val console = n.console.takeLast(CONSOLE_LINES)
        if (console.isNotEmpty()) {
            lines += ""
            lines += tr("Last lines of the console:")
            for (l in console) lines += (if (l.kind == "err") "! " else "") + l.text.take(LINE_MAX)
        }
        return lines.joinToString("\n")
    }
}
