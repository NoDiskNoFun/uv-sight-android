package de.uvsight.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Notification-relevant events and the live range signal, with a scripted transport. */
class EventsTest {
    private class FakeTransport : Transport {
        val sent = ArrayList<String>()
        override var connected = true
        override fun send(cmd: String) { sent.add(cmd) }
        override suspend fun ensureConnected(timeoutMs: Long) = true
        override fun disconnect() { connected = false }
    }

    @Test fun traceArrivesInParts() {
        val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val ctl = SightController(scope, MemoryStore(), FakeTransport(), object : UiSink { override fun toast(text: String, error: Boolean) {} })
        try {
            runBlocking {
                withContext(dispatcher) { ctl.onLinkUp() }
                delay(100)
                withContext(dispatcher) {
                    ctl.onLine("""{"t":"hello","proto":23,"fw":"7.0","name":"UV-Sight","imu":true,"log":true,"id":"ABCDEF0123456789","sname":"Hoyt"}""")
                    // three parts of a 7-sample trace; a stale part of another shot in between is dropped
                    ctl.onLine("""{"t":"trace","end":3,"i":1,"n":7,"k":0,"ms":[1891,1861,1831],"pitch":[120,118,117],"cant":[-30,-28,-25]}""")
                    assertEquals(null, ctl.state.value.trace)
                    ctl.onLine("""{"t":"trace","end":3,"i":1,"n":7,"k":3,"ms":[1801,1771,1741],"pitch":[116,116,115],"cant":[-20,-18,-15]}""")
                    ctl.onLine("""{"t":"trace","end":3,"i":1,"n":7,"k":6,"ms":[1711],"pitch":[114],"cant":[-12]}""")
                }
                delay(100)
                val tr = ctl.state.value.trace!!
                assertEquals(7, tr.ms.size); assertEquals(1891, tr.ms[0]); assertEquals(1711, tr.ms[6])
                assertEquals(1.14, tr.pitch[6], 1e-9); assertEquals(-0.12, tr.cant[6], 1e-9)
                assertEquals(3, tr.end); assertEquals(1, tr.i)
                // an empty trace (shot without angle) is one part with n = 0
                withContext(dispatcher) { ctl.clearTrace(); ctl.onLine("""{"t":"trace","end":3,"i":0,"n":0,"k":0,"ms":[],"pitch":[],"cant":[]}""") }
                delay(100)
                assertEquals(0, ctl.state.value.trace!!.ms.size)
            }
        } finally { scope.cancel(); dispatcher.close() }
    }

    @Test fun lockedSightTakesThePassword() {
        val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val store = MemoryStore()
        val transport = FakeTransport()
        val ctl = SightController(scope, store, transport, object : UiSink { override fun toast(text: String, error: Boolean) {} })
        try {
            runBlocking {
                withContext(dispatcher) { ctl.setGroup(GroupPrefs(role = "user", name = "Lena", password = "geheim42")) }
                assertEquals(16, ctl.state.value.group.id.length)
                withContext(dispatcher) { ctl.onLinkUp() }
                delay(100)
                assertTrue(transport.sent.last().startsWith("app on ${ctl.state.value.group.id} Lena"), "names itself: ${transport.sent.last()}")
                withContext(dispatcher) { ctl.onLine("""{"t":"hello","proto":23,"fw":"7.0","name":"UV-Sight","imu":true,"log":true,"id":"ABCDEF0123456789","sname":"Club 3","led":true,"pw":true,"role":"locked","pending":false,"primary":true}""") }
                delay(200)
                assertEquals("auth geheim42", transport.sent.last())
                assertEquals("locked", ctl.state.value.role)
                withContext(dispatcher) { ctl.onLine("""{"t":"auth","ok":true,"role":"user","pending":false}""") }
                delay(300)
                assertEquals(ConnState.CONNECTED, ctl.state.value.conn)
                assertEquals("user", ctl.state.value.role)
                assertEquals(false, ctl.state.value.needsPassword)
                // a session of this archer, as the sight lists it
                withContext(dispatcher) { ctl.onLine("""{"t":"slot","seq":5,"epoch":7,"id":3,"start":null,"ago":1,"ends":2,"shots":6,"scored":6,"avg":8.5,"x":1,"min":10,"invalidEnds":0,"invalidArrows":0,"mismatch":false,"manual":false,"owner":"${ctl.state.value.group.id}","ownerName":"Lena"}""") }
                delay(100)
                val r = ctl.state.value.sessions.first { it.key == "7-3" }
                assertEquals("Lena", r.ownerName)
            }
        } finally { scope.cancel(); dispatcher.close() }
    }

    @Test fun rangeEventAndAlerts() {
        val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val store = MemoryStore()
        val transport = FakeTransport()
        val ctl = SightController(scope, store, transport, object : UiSink { override fun toast(text: String, error: Boolean) {} })
        val events = ArrayList<CoreEvent>()
        scope.launch { ctl.events.collect { events.add(it) } }
        try {
            runBlocking {
                withContext(dispatcher) { ctl.onLinkUp() }
                delay(100)                                   // "app on" goes out, the controller now waits for hello
                withContext(dispatcher) { ctl.onLine("""{"t":"hello","proto":23,"fw":"7.0","name":"UV-Sight","imu":true,"log":true,"id":"ABCDEF0123456789","sname":"Hoyt"}""") }
                delay(200)
                assertEquals(ConnState.CONNECTED, ctl.state.value.conn)
                withContext(dispatcher) {
                    ctl.onLine("""{"t":"status","light":500,"dark":true,"vbat":3.45,"pct":9,"chg":"no USB","led":"off","duty":0,"bright":61,"mode":"auto","lowbat":false,"tilt":null,"session":false,"awake":"","rwarn":false,"lastShotG":null,"lastShotClip":false}""")
                    ctl.onLine("""{"t":"status","light":500,"dark":true,"vbat":3.45,"pct":9,"chg":"no USB","led":"off","duty":0,"bright":61,"mode":"auto","lowbat":false,"tilt":null,"session":false,"awake":"","rwarn":false,"lastShotG":null,"lastShotClip":false}""")
                    ctl.onLine("""{"t":"event","e":"range","warn":"low","ok":false}""")
                }
                delay(100)
                assertEquals(RangeLive("low", false), ctl.state.value.rangeLive)
                withContext(dispatcher) {
                    ctl.onLine("""{"t":"event","e":"range","warn":"","ok":true}""")
                    ctl.onLine("""{"t":"event","e":"charge","state":"full"}""")
                    ctl.onLine("""{"t":"sessionEnd","manual":false,"stored":true,"epoch":7,"id":3,"seq":9}""")
                    ctl.onLine("""{"t":"slot","seq":9,"epoch":7,"id":3,"start":null,"ago":0,"ends":4,"shots":12,"scored":12,"avg":8.25,"x":2,"min":40,"invalidEnds":0,"invalidArrows":0,"mismatch":false,"manual":false}""")
                }
                delay(200)
                assertEquals(RangeLive("", true), ctl.state.value.rangeLive)
                assertEquals(1, events.count { it is CoreEvent.LowBattery }, "low battery reported once per connection")
                assertEquals(1, events.count { it is CoreEvent.ChargeFull })
                val ended = events.filterIsInstance<CoreEvent.SessionAutoEnded>().single()
                assertEquals(4, ended.ends); assertEquals(8.25, ended.avg, 1e-9)
                assertEquals(1, ctl.state.value.sessions.size)
                withContext(dispatcher) { ctl.onLinkDown() }
                delay(100)
                assertEquals(RangeLive(), ctl.state.value.rangeLive)
                assertTrue(transport.sent.contains("app on"))
            }
        } finally { dispatcher.close() }
    }

    @Test fun discardSendsTheSavedValuesBack() {
        val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val transport = FakeTransport()
        val ctl = SightController(scope, MemoryStore(), transport, object : UiSink { override fun toast(text: String, error: Boolean) {} })
        fun cfg(bright: Int, fade: Int) {
            ctl.onLine("""{"t":"cfgStart","n":2}""")
            ctl.onLine("""{"t":"cfgItem","k":"bright","v":$bright,"def":61,"min":1,"max":100,"dec":0,"zero":false,"unit":"%","d":"Brightness"}""")
            ctl.onLine("""{"t":"cfgItem","k":"fade","v":$fade,"def":3,"min":0,"max":30,"dec":0,"zero":true,"unit":"s","d":"Fade time"}""")
            ctl.onLine("""{"t":"cfgEnd"}""")
        }
        try {
            runBlocking {
                withContext(dispatcher) { ctl.onLinkUp() }
                delay(100)
                withContext(dispatcher) {
                    ctl.onLine("""{"t":"hello","proto":24,"fw":"7.3","name":"Anchored","imu":true,"log":true,"id":"ABCDEF0123456789","sname":""}""")
                    cfg(61, 3)                                       // the first read after connecting is the saved state
                    assertEquals(false, ctl.state.value.cfgDirty)
                    ctl.onLine("""{"t":"ack","cmd":"set","k":"bright","v":33}""")
                    assertEquals(true, ctl.state.value.cfgDirty)
                    ctl.onLine("""{"t":"ack","cmd":"set","k":"bright","v":61}""")   // back by hand: nothing left to save
                    assertEquals(false, ctl.state.value.cfgDirty)
                    ctl.onLine("""{"t":"ack","cmd":"set","k":"bright","v":40}""")
                    ctl.onLine("""{"t":"ack","cmd":"set","k":"fade","v":9}""")
                    transport.sent.clear()
                    ctl.discardSettings()                            // every changed setting goes back to its saved value
                    assertEquals(listOf("set bright 61", "set fade 3"), transport.sent)
                    ctl.onLine("""{"t":"ack","cmd":"set","k":"bright","v":61}""")
                    ctl.onLine("""{"t":"ack","cmd":"set","k":"fade","v":3}""")
                    assertEquals(false, ctl.state.value.cfgDirty)
                    ctl.onLine("""{"t":"ack","cmd":"set","k":"fade","v":9}""")
                    ctl.onLine("""{"t":"ack","cmd":"save"}""")          // saving makes the current values the new baseline
                    assertEquals(false, ctl.state.value.cfgDirty)
                    transport.sent.clear(); ctl.discardSettings()
                    assertEquals(emptyList<String>(), transport.sent)
                    ctl.onLine("""{"t":"ack","cmd":"set","k":"fade","v":3}""")
                    assertEquals(true, ctl.state.value.cfgDirty)
                    // "defaults" reloads the list; dirty when it differs from the saved one
                    ctl.restoreDefaults(); cfg(61, 3)
                    assertEquals(true, ctl.state.value.cfgDirty)
                    ctl.onLine("""{"t":"ack","cmd":"set","k":"fade","v":9}""")
                    assertEquals(false, ctl.state.value.cfgDirty)
                }
            }
        } finally { scope.cancel(); dispatcher.close() }
    }

    @Test fun factoryResetMakesTheSightANewOne() {
        val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val store = MemoryStore(); val transport = FakeTransport()
        val ctl = SightController(scope, store, transport, object : UiSink { override fun toast(text: String, error: Boolean) {} })
        try {
            runBlocking {
                withContext(dispatcher) { ctl.onLinkUp() }
                delay(100)
                withContext(dispatcher) {
                    ctl.onLine("""{"t":"hello","proto":24,"fw":"7.4","name":"Anchored","imu":true,"log":true,"id":"ABCDEF0123456789","sname":"Horst"}""")
                    ctl.onLine("""{"t":"loginfo","ok":true,"jedec":"856015","count":3,"capacity":32640,"last":12,"clock":true,"migrated":0,"error":""}""")
                }
                delay(100)
                assertEquals("Horst", ctl.state.value.sight?.name)
                store.put(SightController.SIGHT_BADGES_PREFIX + "ABCDEF0123456789", "[]")
                withContext(dispatcher) {
                    transport.sent.clear(); ctl.factoryReset()
                }
                delay(200)
                assertEquals(listOf("factory", "factory confirm"), transport.sent)
                withContext(dispatcher) {
                    ctl.onLine("""{"t":"ack","cmd":"factory","armed":true}""")
                    assertEquals(null, ctl.state.value.afterClearCount)
                    ctl.preferSight("ABCDEF0123456789")
                    ctl.onLine("""{"t":"ack","cmd":"factory","ok":true,"id":"0011223344556677","newId":true}""")
                }
                delay(100)
                assertEquals("Horst", ctl.state.value.sight?.name)             // the old entry keeps its name for the history
                assertEquals(null, store.get(SightController.SIGHT_BADGES_PREFIX + "ABCDEF0123456789"))
                assertEquals(null, ctl.state.value.afterClearCount)           // no copy-back question: the sight comes back as a new one
                assertEquals(null, ctl.state.value.preferredSightId)          // a preference for the old one would keep the new one out
            }
        } finally { scope.cancel(); dispatcher.close() }
    }

    @Test fun shotShockLandsInTheEndsShotList() {
        val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val ctl = SightController(scope, MemoryStore(), FakeTransport(), object : UiSink { override fun toast(text: String, error: Boolean) {} })
        try {
            runBlocking {
                withContext(dispatcher) { ctl.onLinkUp() }
                delay(100)
                withContext(dispatcher) {
                    ctl.onLine("""{"t":"hello","proto":24,"fw":"7.6","name":"Anchored","imu":true,"log":true,"id":"ABCDEF0123456789","sname":""}""")
                    ctl.onLine("""{"t":"session","active":true,"id":7,"epoch":1700000000,"end":1,"endShots":0,"shots":0,"start":0,"min":0}""")
                    ctl.onLine("""{"t":"shot","end":1,"endShots":1,"total":1,"g":9.5,"clip":false,"ang":1.2,"cant":0.3}""")
                    ctl.onLine("""{"t":"shot","end":1,"endShots":2,"total":2,"g":8.0,"clip":false,"ang":1.1,"cant":0.2}""")
                    ctl.onLine("""{"t":"shotsStart","end":1,"n":2,"dist":18,"sdx":1.0,"sdy":1.0,"modelN":0,"matching":false}""")
                    ctl.onLine("""{"t":"shotItem","end":1,"i":0,"ang":1.2,"cant":0.3,"yaw":null,"roll":null,"rate":null,"hold":0.1}""")
                    ctl.onLine("""{"t":"shotItem","end":1,"i":1,"ang":1.1,"cant":0.2,"yaw":null,"roll":null,"rate":null,"hold":0.1}""")
                    ctl.onLine("""{"t":"shotsEnd"}""")
                }
                delay(100)
                val shots = ctl.state.value.endShots!!.shots
                assertEquals(listOf(9.5, 8.0), shots.map { it.g })
            }
        } finally { scope.cancel(); dispatcher.close() }
    }
}

/** The distance the app presets when a session starts: the one last set with that sight. */
class SightDistanceTest {
    private class FakeTransport : Transport {
        val sent = ArrayList<String>()
        override var connected = true
        override fun send(cmd: String) { sent.add(cmd) }
        override suspend fun ensureConnected(timeoutMs: Long) = true
        override fun disconnect() { connected = false }
    }

    @Test fun newSessionStartsWithTheSightsUsualDistance() {
        val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val transport = FakeTransport()
        val ctl = SightController(scope, MemoryStore(), transport, object : UiSink { override fun toast(text: String, error: Boolean) {} })
        fun session(key: Long, dist: Int) = """{"t":"session","counter":true,"active":true,"epoch":$key,"nextId":1,"dist":$dist,"distSrc":"${if (dist > 0) "user" else "none"}","end":1,"endShots":0,"ends":0,"invalidEnds":0,"shots":0,"scored":0,"sum":0,"x":0,"avg":0.0,"min":0,"pending":false}"""
        try {
            runBlocking {
                withContext(dispatcher) { ctl.onLinkUp() }
                delay(100)
                withContext(dispatcher) {
                    // the hunting bow's sight: shot at 18 m once, in a running session
                    ctl.onLine("""{"t":"hello","proto":24,"fw":"7.7","name":"Anchored","imu":true,"log":true,"id":"AAAA000000000001","sname":"Jagd","bow":3}""")
                    ctl.onLine(session(1700000000, 0))
                    ctl.setDist(18)
                    assertEquals(18, ctl.state.value.sights.first { it.id == "AAAA000000000001" }.distM)
                    // the compound's sight, shot at 50 m
                    ctl.onLine("""{"t":"hello","proto":24,"fw":"7.7","name":"Anchored","imu":true,"log":true,"id":"AAAA000000000002","sname":"Hoyt","bow":0}""")
                    ctl.onLine(session(1700001000, 0))
                    ctl.setDist(50)
                    // back on the hunting bow: the restored 18 m, and a new session there is told so
                    ctl.onLine("""{"t":"hello","proto":24,"fw":"7.7","name":"Anchored","imu":true,"log":true,"id":"AAAA000000000001","sname":"Jagd","bow":3}""")
                    assertEquals(18, ctl.state.value.distM)
                    transport.sent.clear()
                    ctl.onLine(session(1700002000, 0))
                    assertEquals(18, ctl.state.value.distM)
                    assertTrue(transport.sent.contains("dist 18"), "the sight is told the usual distance: ${transport.sent}")
                    // a session the sight already has a distance for keeps that one
                    ctl.onLine(session(1700003000, 30))
                    assertEquals(30, ctl.state.value.distM)
                }
            }
        } finally { scope.cancel(); dispatcher.close() }
    }
}

/** An unexpected restart the sight reports: shown once, and confirmed to the sight when closed. */
class CrashNoticeTest {
    private class FakeTransport : Transport {
        val sent = ArrayList<String>()
        override var connected = true
        override fun send(cmd: String) { sent.add(cmd) }
        override suspend fun ensureConnected(timeoutMs: Long) = true
        override fun disconnect() { connected = false }
    }

    @Test fun freshCrashIsShownOnceAndConfirmed() {
        val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val transport = FakeTransport()
        val ctl = SightController(scope, MemoryStore(), transport, object : UiSink { override fun toast(text: String, error: Boolean) {} })
        try {
            runBlocking {
                withContext(dispatcher) { ctl.onLinkUp() }; delay(100)
                withContext(dispatcher) { ctl.onLine("""{"t":"hello","proto":27,"fw":"7.10","name":"Anchored","imu":true,"log":true,"id":"AAAA000000000009","sname":"Hoyt","role":"none","crash":{"n":1,"kind":"watchdog","new":true,"rr":"0x00000002","mv":3900,"session":false}}""") }
                delay(100)
                val c = ctl.state.value.crash
                assertTrue(c != null && c.info.kind == "watchdog" && c.fw == "7.10" && c.sightName == "Hoyt", "shown")
                assertTrue(c!!.console.any { it.text.contains("\"crash\"") }, "the console up to the greeting goes along")
                withContext(dispatcher) { ctl.crashClosed() }; delay(50)
                assertEquals(null, ctl.state.value.crash)
                assertTrue(transport.sent.contains("crash ok"))
                // the sight now reports it as seen: no second pop-up
                withContext(dispatcher) { ctl.onLine("""{"t":"crashinfo","boot":"0x00000000","crash":{"n":1,"kind":"watchdog","new":false,"rr":"0x00000002","mv":3900,"session":false}}""") }
                delay(50)
                assertEquals(null, ctl.state.value.crash)
            }
        } finally { scope.cancel(); dispatcher.close() }
    }
}

/** The lock of an own sight: a password the app derives (so it can always open its sight again) and the legacy replacement. */
class SightLockTest {
    private class FakeTransport : Transport {
        val sent = ArrayList<String>()
        override var connected = true
        override fun send(cmd: String) { sent.add(cmd) }
        override suspend fun ensureConnected(timeoutMs: Long) = true
        override fun disconnect() { connected = false }
    }
    private fun hello(pw: Boolean, role: String) = """{"t":"hello","proto":24,"fw":"7.7","name":"Anchored","imu":true,"log":true,"id":"AAAA000000000009","sname":"Hoyt","bow":0,"pw":$pw,"role":"$role"}"""

    @Test fun lockedSightCanAlwaysBeReopened() {
        val store = MemoryStore()
        var lockPw = ""
        // first app instance: introduce the sight, which locks it
        run {
            val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
            val scope = CoroutineScope(SupervisorJob() + dispatcher)
            val transport = FakeTransport()
            val ctl = SightController(scope, store, transport, object : UiSink { override fun toast(text: String, error: Boolean) {} })
            try {
                runBlocking {
                    withContext(dispatcher) { ctl.onLinkUp() }; delay(100)
                    withContext(dispatcher) { ctl.onLine(hello(false, "open")) }; delay(200)
                    withContext(dispatcher) {
                        assertTrue(transport.sent.none { it.startsWith("group set ") }, "not before the introduction")
                        ctl.introduceSight("Hoyt", 0)
                        val cmd = transport.sent.last { it.startsWith("group set ") }
                        lockPw = cmd.removePrefix("group set ")
                        assertEquals(20, lockPw.length)
                        ctl.onLine("""{"t":"ack","cmd":"group","what":"set","pw":true}""")
                        // the password is not kept with the sight: it is derived, so nothing can be lost
                        assertEquals(null, ctl.state.value.sight?.autoPw)
                    }
                }
            } finally { scope.cancel(); dispatcher.close() }
        }
        // a fresh app instance (same phone, same store) must open the locked sight again, even though nothing was stored
        run {
            val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
            val scope = CoroutineScope(SupervisorJob() + dispatcher)
            val transport = FakeTransport()
            val ctl = SightController(scope, store, transport, object : UiSink { override fun toast(text: String, error: Boolean) {} })
            try {
                runBlocking {
                    withContext(dispatcher) { ctl.onLinkUp() }; delay(100)
                    withContext(dispatcher) { ctl.onLine(hello(true, "locked")) }; delay(300)
                    assertTrue(transport.sent.contains("auth $lockPw"), "the derived password is given: ${transport.sent}")
                }
            } finally { scope.cancel(); dispatcher.close() }
        }
    }

    @Test fun removingTheLockKeepsItOff() {
        val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val transport = FakeTransport()
        val ctl = SightController(scope, MemoryStore(), transport, object : UiSink { override fun toast(text: String, error: Boolean) {} })
        try {
            runBlocking {
                withContext(dispatcher) { ctl.onLinkUp() }; delay(100)
                withContext(dispatcher) { ctl.onLine(hello(false, "open")) }; delay(200)
                withContext(dispatcher) {
                    ctl.introduceSight("Hoyt", 0)
                    assertTrue(transport.sent.any { it.startsWith("group set ") })
                    ctl.onLine("""{"t":"ack","cmd":"group","what":"set","pw":true}""")
                    // removed on purpose
                    ctl.unlockSight()
                    assertEquals("group set -", transport.sent.last { it.startsWith("group set") })
                    ctl.onLine("""{"t":"ack","cmd":"group","what":"set","pw":false}""")
                    // a later connection leaves it unlocked
                    transport.sent.clear(); ctl.onLinkUp()
                }
                delay(100)
                withContext(dispatcher) { ctl.onLine(hello(false, "open")) }; delay(200)
                assertTrue(transport.sent.none { it.startsWith("group set ") }, "${transport.sent}")
            }
        } finally { scope.cancel(); dispatcher.close() }
    }

    @Test fun typedPasswordIsReplacedAndForgotten() {
        val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val transport = FakeTransport()
        val store = MemoryStore()
        val ctl = SightController(scope, store, transport, object : UiSink { override fun toast(text: String, error: Boolean) {} })
        try {
            runBlocking {
                withContext(dispatcher) { ctl.setGroup(ctl.state.value.group.copy(role = "single", password = "sunflower")); ctl.onLinkUp() }
                delay(100)
                withContext(dispatcher) { ctl.onLine(hello(true, "locked")) }
                delay(300)
                withContext(dispatcher) {
                    assertTrue(transport.sent.contains("auth sunflower"), "${transport.sent}")
                    ctl.onLine("""{"t":"auth","ok":true,"role":"open","pending":false}""")
                }
                delay(300)
                withContext(dispatcher) {
                    val cmd = transport.sent.last { it.startsWith("group set ") }
                    assertEquals(20, cmd.removePrefix("group set ").length)
                    ctl.onLine("""{"t":"ack","cmd":"group","what":"set","pw":true}""")
                    assertEquals(null, ctl.state.value.sight?.autoPw)
                    assertEquals("", ctl.state.value.group.password)
                    assertTrue(store.get(SightController.GROUP_KEY)?.contains("sunflower") != true, "the typed password is gone from storage")
                }
            }
        } finally { scope.cancel(); dispatcher.close() }
    }
}

/**
 * The phone runs the controller on Main.immediate: when the greeting arrives, complete() resumes the connect
 * routine inline, inside the hello handler. Unconfined plus a line from another thread reproduces that; a locked
 * own sight must still get its password right away.
 */
class InlineResumeTest {
    private class FakeTransport : Transport {
        val sent = java.util.Collections.synchronizedList(ArrayList<String>())
        override var connected = true
        override fun send(cmd: String) { sent.add(cmd) }
        override suspend fun ensureConnected(timeoutMs: Long) = true
        override fun disconnect() { connected = false }
    }

    @Test fun lockedSightGetsItsPasswordWhenResumedInline() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val transport = FakeTransport()
        val ctl = SightController(scope, MemoryStore(), transport, object : UiSink { override fun toast(text: String, error: Boolean) {} })
        try {
            ctl.onLinkUp()                       // runs up to the wait for the greeting
            val t = Thread { ctl.onLine("""{"t":"hello","proto":24,"fw":"7.7","name":"Anchored","imu":true,"log":true,"id":"55871D43D669EE31","sname":"Hoyt Altus","led":true,"pw":true,"role":"locked","pending":false,"primary":true,"bow":0}""") }
            t.start(); t.join()
            val auth = transport.sent.firstOrNull { it.startsWith("auth ") }
            assertTrue(auth != null && auth.length == "auth ".length + 20, "the locked sight is given its password at once: ${transport.sent}")
            assertTrue(transport.sent.indexOf(auth) < transport.sent.indexOfFirst { it.startsWith("time ") }.let { if (it < 0) Int.MAX_VALUE else it }, "before anything else: ${transport.sent}")
        } finally { scope.cancel() }
    }
}

/** The sight's shot threshold calibration as the app sees it, the hint to run it again, and the quiet automatic lock. */
class ShotCalTest {
    private class FakeTransport : Transport {
        val sent = ArrayList<String>()
        override var connected = true
        override fun send(cmd: String) { sent.add(cmd) }
        override suspend fun ensureConnected(timeoutMs: Long) = true
        override fun disconnect() { connected = false }
    }
    private val toasts = ArrayList<String>()
    private val sink = object : UiSink { override fun toast(text: String, error: Boolean) { toasts.add(text) } }
    private fun hello(pw: Boolean, role: String) = """{"t":"hello","proto":25,"fw":"7.8","name":"Anchored","imu":true,"log":true,"id":"AAAA00000000000C","sname":"Hoyt","bow":0,"pw":$pw,"role":"$role"}"""
    private fun session(end: Int) = """{"t":"session","counter":true,"active":true,"epoch":1700000000,"nextId":4,"dist":18,"distSrc":"user","end":$end,"endShots":0,"ends":${end - 1},"invalidEnds":0,"shots":0,"scored":0,"sum":0,"x":0,"avg":0.0,"min":0,"pending":false}"""
    private fun end(n: Int) = """{"t":"end","n":$n,"valid":true,"arrows":6,"sum":50,"x":1,"avg":8.33,"stored":true}"""
    private fun confirm(n: Int) = """{"t":"confirm","end":$n,"counted":4,"entered":6,"split":false}"""
    private fun cal(state: String, thr: String = "null") = """{"t":"shotcal","state":"$state","ends":3,"need":8,"shots":18,"noise":7,"thr":$thr,"shotLo":${if (thr == "null") "null" else "5.25"},"noiseHi":${if (thr == "null") "null" else "1.75"},"cur":5.0}"""

    @Test fun stateResultAndHint() {
        val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val transport = FakeTransport()
        val ctl = SightController(scope, MemoryStore(), transport, sink)
        try {
            runBlocking {
                withContext(dispatcher) { ctl.onLinkUp() }; delay(100)
                withContext(dispatcher) { ctl.onLine(hello(false, "open")) }; delay(200)
                withContext(dispatcher) {
                    assertEquals(null, ctl.state.value.shotCal)           // older firmware sends none
                    ctl.onLine(cal("running"))
                    assertEquals("running", ctl.state.value.shotCal?.state); assertEquals(3, ctl.state.value.shotCal?.ends)
                    // while it runs, mismatching ends raise no hint
                    ctl.onLine(session(1))
                    for (n in 1..4) { ctl.onLine(confirm(n)); ctl.answerConfirm("yes"); ctl.onLine(end(n)) }
                    assertEquals(false, ctl.state.value.suggestShotCal)
                    // the session's end brings the result: the app says so and reads the settings anew
                    transport.sent.clear(); toasts.clear()
                    ctl.onLine(cal("done", "3.7"))
                    assertEquals(3.7, ctl.state.value.shotCal?.thr); assertEquals(5.25, ctl.state.value.shotCal?.shotLo)
                    assertTrue(toasts.any { it.contains("3.7") }, "$toasts")
                    assertTrue(transport.sent.contains("get"), "${transport.sent}")
                    // later: 3 of the last 5 ends differ from the shot count, the app offers to calibrate anew, once
                    ctl.onLine(end(5)); ctl.onLine(end(6))
                    assertEquals(false, ctl.state.value.suggestShotCal)
                    ctl.onLine(confirm(7)); ctl.onLine(end(7))
                    ctl.onLine(confirm(8)); ctl.onLine(end(8))
                    assertEquals(false, ctl.state.value.suggestShotCal)    // 2 of the 4 ends since the new threshold; what differed while calibrating no longer counts
                }
            }
        } finally { scope.cancel(); dispatcher.close() }
    }

    @Test fun hintAfterThreeOfFiveMismatches() {
        val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val transport = FakeTransport()
        val ctl = SightController(scope, MemoryStore(), transport, sink)
        try {
            runBlocking {
                withContext(dispatcher) { ctl.onLinkUp() }; delay(100)
                withContext(dispatcher) { ctl.onLine(hello(false, "open")) }; delay(200)
                withContext(dispatcher) {
                    ctl.onLine(cal("done", "3.7")); ctl.onLine(session(1))
                    ctl.onLine(end(1)); ctl.onLine(end(2))
                    ctl.onLine(confirm(3)); ctl.onLine(end(3))
                    ctl.onLine(confirm(4)); ctl.onLine(end(4))
                    assertEquals(false, ctl.state.value.suggestShotCal)
                    ctl.onLine(confirm(5)); ctl.onLine(end(5))
                    assertEquals(true, ctl.state.value.suggestShotCal)
                    // "Calibrate" starts it on the sight and takes the hint away; it is not offered again in this session
                    ctl.shotCalStart()
                    assertTrue(transport.sent.contains("shot cal start")); assertEquals(false, ctl.state.value.suggestShotCal)
                    ctl.onLine(cal("off"))
                    ctl.onLine(confirm(6)); ctl.onLine(end(6))
                    assertEquals(false, ctl.state.value.suggestShotCal)
                }
            }
        } finally { scope.cancel(); dispatcher.close() }
    }

    /** The app locks an own sight by itself without a notice, does not lock it again on the next connections, and says nothing when it unlocks it. */
    @Test fun automaticLockIsQuietAndHappensOnce() {
        val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val transport = FakeTransport()
        val ctl = SightController(scope, MemoryStore(), transport, sink)
        try {
            runBlocking {
                withContext(dispatcher) { ctl.onLinkUp() }; delay(100)
                withContext(dispatcher) { ctl.onLine(hello(false, "open")) }; delay(200)
                withContext(dispatcher) {
                    toasts.clear()
                    ctl.skipIntroduction()
                    assertTrue(transport.sent.any { it.startsWith("group set ") })
                    ctl.onLine("""{"t":"ack","cmd":"group","what":"set","pw":true}""")
                    assertTrue(toasts.none { it.contains("lock", true) }, "no notice for the automatic lock: $toasts")
                }
                // two more connections: the sight is locked, the app gives the password, and neither locks again nor says anything
                repeat(2) {
                    withContext(dispatcher) { transport.sent.clear(); toasts.clear(); ctl.onLinkDown(); ctl.onLinkUp() }; delay(100)
                    withContext(dispatcher) { ctl.onLine(hello(true, "locked")) }; delay(100)
                    withContext(dispatcher) {
                        assertTrue(transport.sent.any { it.startsWith("auth ") }, "${transport.sent}")
                        // a status poll that crossed the unlocking is answered with the sight's "password needed": no notice either
                        ctl.onLine("""{"t":"err","code":"auth","text":"Password needed (auth <password>)."}""")
                        ctl.onLine("""{"t":"auth","ok":true,"role":"open","pending":false}""")
                    }
                    delay(300)
                    assertTrue(transport.sent.none { it.startsWith("group set") }, "locked again: ${transport.sent}")
                    assertTrue(toasts.isEmpty(), "notices on connecting: $toasts")
                    assertEquals("open", ctl.state.value.role)
                }
                // locking by hand still gets its answer
                withContext(dispatcher) {
                    ctl.unlockSight(); ctl.onLine("""{"t":"ack","cmd":"group","what":"set","pw":false}""")
                    assertTrue(toasts.isNotEmpty())
                    toasts.clear(); ctl.lockSight(); ctl.onLine("""{"t":"ack","cmd":"group","what":"set","pw":true}""")
                    assertTrue(toasts.isNotEmpty())
                }
            }
        } finally { scope.cancel(); dispatcher.close() }
    }
}

/** Disconnect by hand: the app stays disconnected; a link that drops by itself is picked up again. */
class DisconnectTest {
    private class FakeTransport : Transport {
        var ctl: SightController? = null
        var disconnects = 0
        override var connected = true
        override fun send(cmd: String) {}
        override suspend fun ensureConnected(timeoutMs: Long) = false
        override fun disconnect() { disconnects++; connected = false; ctl?.onLinkDown() }
    }

    @Test fun staysDisconnectedAfterDisconnect() {
        val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val transport = FakeTransport()
        val ctl = SightController(scope, MemoryStore(), transport, object : UiSink { override fun toast(text: String, error: Boolean) {} })
        transport.ctl = ctl
        val hello = """{"t":"hello","proto":25,"fw":"7.8","name":"Anchored","imu":true,"log":true,"id":"AAAA00000000000D","sname":"Hoyt","bow":0,"pw":false,"role":"open"}"""
        try {
            runBlocking {
                withContext(dispatcher) { ctl.onLinkUp() }; delay(100)
                withContext(dispatcher) { ctl.onLine(hello) }; delay(200)
                withContext(dispatcher) {
                    assertEquals(ConnState.CONNECTED, ctl.state.value.conn)
                    ctl.disconnect(toChooser = true)
                    assertEquals(1, transport.disconnects)
                    assertEquals(ConnState.OFF, ctl.state.value.conn)
                    assertEquals(false, ctl.state.value.autoReconnect)
                    assertEquals(false, ctl.state.value.chooseSight)       // one sight known: the last readings stay
                }
                // a second sight is known: Disconnect leads back to the choice of sight, until a connection starts
                withContext(dispatcher) { transport.connected = true; ctl.onLinkUp() }; delay(100)
                withContext(dispatcher) { ctl.onLine(hello.replace("AAAA00000000000D", "AAAA00000000000E")) }; delay(200)
                withContext(dispatcher) {
                    assertEquals(2, ctl.state.value.sights.size)
                    ctl.disconnect(toChooser = true)
                    assertEquals(true, ctl.state.value.chooseSight)
                    assertEquals(ConnState.OFF, ctl.state.value.conn)
                    ctl.onLinkConnecting()
                    assertEquals(false, ctl.state.value.chooseSight)
                }
                // connected again, then the link drops by itself: the app tries to get it back
                withContext(dispatcher) { transport.connected = true; ctl.onLinkUp() }; delay(100)
                withContext(dispatcher) { ctl.onLine(hello) }; delay(200)
                withContext(dispatcher) {
                    ctl.onLinkDown()
                    assertEquals(true, ctl.state.value.autoReconnect)
                }
            }
        } finally { scope.cancel(); dispatcher.close() }
    }
}

/** Without a sight the app keeps the sessions itself: ends, history, play mode and hints work from typed or photographed scores. */
class WithoutSightTest {
    private class FakeTransport : Transport {
        val sent = ArrayList<String>()
        var disconnects = 0
        override var connected = false
        override fun send(cmd: String) { sent.add(cmd) }
        override suspend fun ensureConnected(timeoutMs: Long) = false
        override fun disconnect() { disconnects++ }
    }
    private class FakeClock(var t: Long) : Clock { override fun now() = t }

    @Test fun theAppKeepsTheSession() {
        val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val store = MemoryStore(); val transport = FakeTransport(); val clock = FakeClock(1_800_000_000_000L)
        val toasts = ArrayList<String>()
        fun controller() = SightController(scope, store, transport, object : UiSink { override fun toast(text: String, error: Boolean) { toasts.add(text) } }, clock)
        val ctl = controller()
        try {
            runBlocking {
                withContext(dispatcher) {
                    ctl.setPhotoOnly(true)
                    ctl.setLocalBow(Bow.RECURVE)
                    assertEquals(Bow.RECURVE, ctl.bowKnown())
                    ctl.setDist(18)
                    // the archer starts the session; its time counts from here, and nothing goes to a sight
                    assertEquals(null, ctl.state.value.session)
                    ctl.startSession()
                    assertTrue(ctl.state.value.session!!.let { it.active && it.local && it.end == 1 }); assertTrue(ctl.state.value.sessions.isEmpty(), "an empty session is not in the history")
                    clock.t += 5 * 60_000L
                    for (v in listOf("X", "10", "9")) ctl.pushEntry(v)
                    ctl.sendEnd()
                    val st = ctl.state.value
                    assertEquals(emptyList(), st.entries)
                    val ses = st.session!!
                    assertTrue(ses.active && ses.local); assertEquals(2, ses.end); assertEquals(1, ses.ends); assertEquals(3, ses.scored); assertEquals(29, ses.sum); assertEquals(1, ses.x)
                    assertEquals(1, st.lastEnd!!.n); assertEquals(29, st.lastEnd!!.sum)
                    val key = st.currentSessionKey!!
                    assertTrue(key.startsWith("local-"))
                    // it is in the history at once, as a session of the app, with the bow and the end's details
                    val r = st.sessions.single()
                    assertEquals(key, r.key); assertTrue(r.local && !r.hasSightKey); assertEquals(1, r.ends); assertEquals(3, r.scored); assertEquals(Bow.RECURVE, r.bow)
                    assertEquals(5, r.min); assertEquals(1_800_000_000_000L, r.startedAt)
                    val e = st.ends[key]!!.single()
                    assertEquals(listOf("X", "10", "9"), e.scores); assertEquals(18, e.dist); assertEquals(29, e.sum)
                    // a second end, ten minutes later, from a photo: the positions are kept with it
                    clock.t += 10 * 60_000L
                    ctl.applyPhotoScores(listOf(9, 8, 0), listOf(Hit(10.0, 5.0, 9), Hit(-30.0, 12.0, 8), Hit(250.0, 0.0, 0)))
                    ctl.sendEnd()
                    val s2 = ctl.state.value
                    assertEquals(2, s2.session!!.ends); assertEquals(6, s2.session!!.scored); assertEquals(46, s2.session!!.sum)
                    assertEquals(15, s2.sessions.single().min); assertEquals(46.0 / 6, s2.sessions.single().avg, 1e-9)
                    assertEquals(3, s2.ends[key]!![1].hits!!.size); assertEquals(listOf("9", "8", "M"), s2.ends[key]!![1].scores)
                    assertTrue(transport.sent.isEmpty(), "nothing is sent without a sight: ${transport.sent}")
                }
                // the session survives a restart of the app
                val again = controller()
                withContext(dispatcher) {
                    assertTrue(again.state.value.photoOnly); assertEquals(3, again.state.value.session!!.end); assertEquals(Bow.RECURVE, again.state.value.localBow)
                    // End session closes it; it stays in the history
                    again.endSession()
                    assertEquals(null, again.state.value.session); assertEquals(1, again.state.value.sessions.size)
                    assertTrue(toasts.last().contains("2"), toasts.last())
                    // a session started and ended without an end leaves nothing behind
                    again.startSession(); again.endSession()
                    assertEquals(null, again.state.value.session); assertEquals(1, again.state.value.sessions.size)
                    // the next session
                    clock.t += 60_000L
                    again.startSession()
                    again.pushEntry("7"); again.sendEnd()
                    assertEquals(2, again.state.value.sessions.size); assertEquals(1, again.state.value.session!!.ends)
                    // no pause closes it: a day later the next end still belongs to it
                    clock.t += 24 * 3600_000L
                    again.pushEntry("8"); again.sendEnd()
                    assertEquals(2, again.state.value.sessions.size); assertEquals(2, again.state.value.session!!.ends); assertEquals(15, again.state.value.session!!.sum)
                    again.endSession()
                    again.startSession(); again.pushEntry("8"); again.sendEnd()
                    assertEquals(3, again.state.value.sessions.size); assertEquals(1, again.state.value.session!!.ends)
                    // deleting the running session closes it and removes its ends
                    val running = again.state.value.sessions.first { it.key == again.state.value.currentSessionKey }
                    again.deleteLocalSession(running)
                    assertEquals(null, again.state.value.session); assertEquals(2, again.state.value.sessions.size); assertEquals(null, again.state.value.ends[running.key])
                    // back to the mode with a sight: no session of the app stays open, the history keeps what was scored
                    again.startSession(); again.pushEntry("9"); again.sendEnd()
                    assertTrue(again.state.value.session!!.local)
                    again.setPhotoOnly(false)
                    assertEquals(null, again.state.value.session); assertEquals(3, again.state.value.sessions.size)
                    // sessions of the app are never offered to a sight
                    assertTrue(again.state.value.sessions.none { it.hasSightKey })
                }
            }
        } finally { scope.cancel(); dispatcher.close() }
    }
}

class ExpertSettingsTest {
    private class NoTransport : Transport {
        override var connected = false
        override fun send(cmd: String) {}
        override suspend fun ensureConnected(timeoutMs: Long) = false
        override fun disconnect() {}
    }

    @Test fun offByDefaultRememberedAndTheConsoleGoesWithIt() {
        val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val store = MemoryStore()
        val ui = object : UiSink { override fun toast(text: String, error: Boolean) {} }
        try {
            runBlocking {
                withContext(dispatcher) {
                    val ctl = SightController(scope, store, NoTransport(), ui)
                    assertEquals(false, ctl.state.value.expert)
                    ctl.setExpert(true); ctl.setConsoleEnabled(true); ctl.setView(View.CONSOLE)
                    assertEquals(View.CONSOLE, ctl.state.value.view)
                    // off: the console tab cannot stay open; the console switch keeps its value for when expert comes back
                    ctl.setExpert(false)
                    assertEquals(View.STATUS, ctl.state.value.view); assertEquals(true, ctl.state.value.consoleEnabled)
                    ctl.setExpert(true)
                    val again = SightController(scope, store, NoTransport(), ui)
                    assertEquals(true, again.state.value.expert)
                    // without a sight there is no Status tab: the console falls back to Training
                    again.setPhotoOnly(true); again.setView(View.CONSOLE); again.setExpert(false)
                    assertEquals(View.TRAINING, again.state.value.view)
                }
            }
        } finally { scope.cancel(); dispatcher.close() }
    }
}
