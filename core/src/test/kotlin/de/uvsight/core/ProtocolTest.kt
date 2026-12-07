package de.uvsight.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProtocolTest {
    @Test fun parsesStatus() {
        val m = Msg.parse("""{"t":"status","light":500,"dark":true,"vbat":3.90,"pct":64,"chg":"no USB","led":"on","duty":1763,"bright":61,"mode":"auto","lowbat":false,"tilt":null,"session":false,"awake":"","rwarn":false,"lastShotG":null,"lastShotClip":false}""")
        assertNotNull(m)
        val st = m.toStatus()
        assertEquals(64, st.pct); assertEquals(3.9, st.vbat, 1e-9); assertNull(st.tilt); assertTrue(st.dark); assertNull(st.lastShotG)
    }
    @Test fun parsesSessionKey() {
        val m = Msg.parse("""{"t":"session","counter":true,"active":true,"epoch":1936311911,"nextId":1,"dist":0,"distSrc":"none","end":1,"endShots":0,"ends":0,"invalidEnds":0,"shots":0,"scored":0,"sum":0,"x":0,"avg":0.00,"min":0,"pending":false}""")!!
        assertEquals("1936311911-1", m.toSession().key)
    }
    @Test fun parsesEndRecScores() {
        val m = Msg.parse("""{"t":"endrec","seq":1,"epoch":5,"id":1,"n":1,"valid":true,"arrows":3,"sum":27,"x":0,"ang":1.25,"angSd":0.10,"angN":3,"scores":"10 9 8"}""")!!
        val e = m.toEndRec()
        assertEquals("10 9 8", e.scores); assertEquals(1.25, e.ang!!, 1e-9); assertNull(e.dist)
    }
    /** Firmware 7.10: the last unexpected restart in hello, and the calibration's shot target. */
    @Test fun crashInHello() {
        val h = Msg.parse("""{"t":"hello","proto":27,"fw":"7.10","name":"Anchored","imu":true,"log":true,"id":"AAAA000000000009","sname":"Hoyt","crash":{"n":2,"kind":"lockup","new":true,"rr":"0x00000008","mv":3912,"session":true}}""")!!.toHello()
        assertEquals(CrashInfo(2, "lockup", true, "0x00000008", 3912, true), h.crash)
        assertNull(Msg.parse("""{"t":"hello","proto":26,"fw":"7.9","name":"Anchored","imu":true,"log":true}""")!!.toHello().crash)
        val c = Msg.parse("""{"t":"shotcal","state":"running","ends":4,"need":6,"needShots":36,"shots":22,"noise":9,"thr":null,"shotLo":null,"noiseHi":null,"cur":4.0}""")!!.toShotCal()
        assertEquals(36, c.needShots); assertEquals(22, c.shots)
        assertEquals(0, Msg.parse("""{"t":"shotcal","state":"running","ends":4,"need":8,"shots":22,"noise":9}""")!!.toShotCal().needShots)
    }
    @Test fun crashReportText() {
        val n = CrashNotice(CrashInfo(1, "fault", true, "0x00000004", 3870, true), "7.10", "Hoyt", "AAAA000000000009", 0L,
            listOf(ConsoleLine("> end 9 9 8", "in"), ConsoleLine("x".repeat(500), ""), ConsoleLine("bad", "err")))
        val text = CrashReport.text(n, "1.0.42", "Google Pixel 8", "15", java.time.ZoneOffset.UTC)
        assertTrue(text.startsWith("Nocked crash report\nSight: Hoyt, id AAAA000000000009, firmware 7.10\n"), text)
        assertTrue("(fault)" in text && "0x00000004" in text && "3.87 V" in text && "1970-01-01 00:00:00" in text && "1.0.42" in text, text)
        assertTrue("A running session was ended by it" in text, text)
        assertTrue(text.endsWith("> end 9 9 8\n" + "x".repeat(300) + "\n! bad"), text)
    }
    @Test fun ignoresTextLines() { assertNull(Msg.parse("Anchored connected. 'help' lists all commands.")) }
    @Test fun logEndCount() { assertEquals(2, Msg.parse("""{"t":"logEnd","last":2,"n":2}""")!!.int("n")) }

    /** The battery message: charging estimate and long-term values of firmware 7.9, and an older sight's message without them. */
    @Test fun batteryMessage() {
        val m = Msg.parse("""{"t":"bat","light":13.5,"rest":800,"full":42,"src":"measured","rows":5,"charges":3,"idleMa":0.087,"activeMa":0.82,"ledK":1.00,"cap":85,"chgPct":64,"settling":false,"fullMv":4172,"cycles":37.4,"capMah":80,"health":94,"capN":6}""")!!.toBat()
        assertEquals(42, m.full); assertEquals(64, m.chgPct); assertEquals(false, m.settling)
        assertEquals(4172, m.fullMv); assertEquals(37.4, m.cycles); assertEquals(80, m.capMah); assertEquals(94, m.health); assertEquals(6, m.capN)
        val settling = Msg.parse("""{"t":"bat","light":13.5,"rest":800,"full":7,"src":"estimate","rows":0,"charges":0,"idleMa":0.06,"activeMa":0.8,"ledK":1.0,"cap":85,"chgPct":99,"settling":true,"fullMv":null,"cycles":0.4,"capMah":null,"health":null,"capN":0}""")!!.toBat()
        assertEquals(true, settling.settling); assertEquals(null, settling.fullMv); assertEquals(null, settling.health); assertEquals(0.4, settling.cycles)
        val old = Msg.parse("""{"t":"bat","light":11.9,"rest":806,"full":null,"src":"estimate","rows":2,"charges":0,"idleMa":0.087,"activeMa":0.82,"ledK":1.00,"cap":85}""")!!.toBat()
        assertEquals(null, old.full); assertEquals(null, old.chgPct); assertEquals(null, old.cycles); assertEquals(false, old.settling)
    }
}
