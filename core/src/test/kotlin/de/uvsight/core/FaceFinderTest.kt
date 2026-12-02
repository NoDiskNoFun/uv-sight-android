package de.uvsight.core

import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Paints target faces into a picture the way a camera sees them, to test the classical finder without photos. */
private class Scene(val w: Int, val h: Int, background: Int = rgb(70, 70, 72)) {
    val px = IntArray(w * h) { background }

    /** The colours of a face: paper, black, blue, red, gold. */
    class Colours(val paper: Int, val black: Int, val blue: Int, val red: Int, val gold: Int)

    /**
     * A face whose mm coordinates the homography [toPx] maps to pixels. A spot face prints only rings 6 to 10
     * on a paper strip, a full face all ten rings on a square sheet.
     */
    fun face(face: FaceType, toPx: Mat3, c: Colours = HALL) {
        val inv = toPx.inverse(); val ring = face.ringMm
        val full = face.minRing < 6
        val sheet = if (full) face.diameterMm / 2.0 * 1.12 else face.blueEdgeMm * 1.08
        for (y in 0 until h) for (x in 0 until w) {
            val mm = inv.apply(Pt(x.toDouble(), y.toDouble()))
            if (abs(mm.x) > sheet || abs(mm.y) > sheet) continue
            val r = hypot(mm.x, mm.y) / ring                       // in ring widths from the centre
            px[y * w + x] = when {
                r < 2 -> c.gold
                r < 4 -> c.red
                r < (if (full) 6 else 5) -> c.blue
                !full -> c.paper
                r < 8 -> c.black
                else -> c.paper                                     // the white rings and the sheet around them
            }
        }
    }

    /** A straight stroke of the given width, e.g. an arrow shaft or its fletching. */
    fun stroke(from: Pt, to: Pt, width: Double, colour: Int) {
        val len = hypot(to.x - from.x, to.y - from.y); val n = (len * 2).toInt().coerceAtLeast(1)
        for (i in 0..n) {
            val cx = from.x + (to.x - from.x) * i / n; val cy = from.y + (to.y - from.y) * i / n
            val r = (width / 2).toInt() + 1
            for (dy in -r..r) for (dx in -r..r) {
                val x = (cx + dx).toInt(); val y = (cy + dy).toInt()
                if (x in 0 until w && y in 0 until h && hypot(dx.toDouble(), dy.toDouble()) <= width / 2) px[y * w + x] = colour
            }
        }
    }

    companion object {
        fun rgb(r: Int, g: Int, b: Int) = (255 shl 24) or (r shl 16) or (g shl 8) or b
        /** As measured on hall photos. */
        val HALL = Colours(rgb(235, 235, 235), rgb(42, 42, 46), rgb(76, 177, 217), rgb(242, 112, 92), rgb(230, 201, 57))
        /** As measured in daylight under a grey sky: the black ring bluish, the red pink, the gold pale. */
        val DAYLIGHT = Colours(rgb(215, 222, 235), rgb(58, 71, 97), rgb(57, 180, 230), rgb(228, 110, 140), rgb(205, 200, 135))
    }
}

class FaceFinderTest {
    /** A camera straight in front: [mmPerPx] millimetres per pixel, the face centre at (cx, cy). */
    private fun frontal(cx: Double, cy: Double, pxPerMm: Double) = Mat3(doubleArrayOf(pxPerMm, 0.0, cx, 0.0, pxPerMm, cy, 0.0, 0.0, 1.0))
    /** A camera looking from the side and from below. */
    private fun oblique(cx: Double, cy: Double, pxPerMm: Double) = Mat3(doubleArrayOf(pxPerMm * 0.86, pxPerMm * 0.07, cx, -pxPerMm * 0.04, pxPerMm, cy, 0.00030, 0.00042, 1.0))

    /** The found marking must put points at known distances from the centre at the right distance on the face. */
    private fun assertGeometry(found: FoundFace, face: FaceType, toPx: Mat3, tol: Double) {
        val g = assertNotNull(FaceGeometry.fit(found.center, found.edge), "the found points give a geometry")
        for ((mm, deg) in listOf(0.0 to 0.0, face.ringMm to 40.0, 2 * face.ringMm to 130.0, 3.5 * face.ringMm to 250.0, face.blueEdgeMm to 320.0, face.blueEdgeMm to 75.0)) {
            val t = Math.toRadians(deg)
            val u = g.toFace(toPx.apply(Pt(mm * cos(t), mm * sin(t))))
            assertEquals(mm / face.blueEdgeMm, hypot(u.x, u.y), tol, "a point $mm mm from the centre")
        }
    }

    @Test fun findsAFaceSeenStraightOn() {
        val s = Scene(900, 1200); val h = frontal(450.0, 560.0, 1.0)
        s.face(FaceType.WA60, h)
        val found = ClassicFaceFinder.find(s.px, s.w, s.h, FaceType.WA60)
        assertEquals(1, found.size)
        assertTrue(found[0].score > 0.9, "quality ${found[0].score}")
        assertEquals(450.0, found[0].center.x, 2.0); assertEquals(560.0, found[0].center.y, 2.0)
        assertEquals(180.0, found[0].radius, 3.0)                 // the blue edge of a 60 cm face lies 180 mm out
        assertGeometry(found[0], FaceType.WA60, h, 0.02)
    }

    @Test fun findsTheTrueCentreInAPhotoTakenAtAnAngle() {
        val s = Scene(1200, 1600); val h = oblique(560.0, 700.0, 1.5)
        s.face(FaceType.WA60, h)
        val f = ClassicFaceFinder.find(s.px, s.w, s.h, FaceType.WA60).single()
        assertTrue(f.score > 0.9, "quality ${f.score}")
        // the middle of the blue ellipse is not the centre of the face here: the finder must give the centre
        val edgeMiddle = Pt(f.edge.sumOf { it.x } / f.edge.size, f.edge.sumOf { it.y } / f.edge.size)
        val centre = h.apply(Pt(0.0, 0.0))
        assertTrue(hypot(edgeMiddle.x - centre.x, edgeMiddle.y - centre.y) > 8, "the test photo is oblique enough")
        assertTrue(hypot(f.center.x - centre.x, f.center.y - centre.y) < 4, "centre off by ${hypot(f.center.x - centre.x, f.center.y - centre.y)} px")
        assertGeometry(f, FaceType.WA60, h, 0.025)
    }

    @Test fun arrowsAcrossTheFaceDoNotDisturb() {
        val s = Scene(900, 1200); val h = frontal(450.0, 520.0, 1.1)
        s.face(FaceType.WA60, h)
        // six arrows: dark shafts from the middle out over the blue, yellow and orange fletching beyond
        for ((i, deg) in listOf(95.0, 110.0, 70.0, 150.0, 200.0, 125.0).withIndex()) {
            val t = Math.toRadians(deg); val from = Pt(450.0 + (15 + 12 * i) * cos(t + 1), 520.0 + (15 + 12 * i) * sin(t + 1))
            val to = Pt(from.x + 420 * cos(t), from.y + 420 * sin(t))
            s.stroke(from, to, 5.0, Scene.rgb(30, 30, 30))
            s.stroke(Pt(from.x + 330 * cos(t), from.y + 330 * sin(t)), to, 26.0, if (i % 2 == 0) Scene.rgb(250, 215, 40) else Scene.rgb(245, 120, 30))
        }
        val f = ClassicFaceFinder.find(s.px, s.w, s.h, FaceType.WA60).first()
        assertTrue(f.score > ClassicFaceFinder.DEFAULT_MIN, "quality ${f.score}")
        assertEquals(450.0, f.center.x, 4.0); assertEquals(520.0, f.center.y, 4.0)
        assertGeometry(f, FaceType.WA60, h, 0.03)
    }

    @Test fun inDaylightTheBluishBlackRingIsNotTheEdge() {
        val s = Scene(900, 1200, Scene.rgb(150, 140, 110)); val h = oblique(430.0, 520.0, 1.3)
        s.face(FaceType.WA40, h, Scene.DAYLIGHT)
        val f = ClassicFaceFinder.find(s.px, s.w, s.h, FaceType.WA40).first()
        assertTrue(f.score > 0.85, "quality ${f.score}")
        assertGeometry(f, FaceType.WA40, h, 0.03)                  // the black ring would put the edge a third too far out
    }

    @Test fun findsAllThreeSpotsAndNotTheNeighbourCutOffAtTheEdge() {
        val s = Scene(900, 1400)
        val spots = listOf(330.0, 640.0, 950.0).map { frontal(520.0, it, 1.4) }
        for (h in spots) s.face(FaceType.SPOT40, h)
        s.face(FaceType.WA60, frontal(-60.0, 700.0, 1.0))          // the next target, only its right part in the picture
        val found = ClassicFaceFinder.find(s.px, s.w, s.h, FaceType.SPOT40)
        val good = found.filter { it.score >= ClassicFaceFinder.DEFAULT_MIN }
        assertEquals(3, good.size, "qualities ${found.map { it.score }}")
        val choice = FaceFinders.choose(found, null, 3, ClassicFaceFinder.DEFAULT_MIN)
        assertEquals(3, choice.faces.size); assertFalse(choice.check)
        for ((i, p) in choice.faces.withIndex()) {                 // top to bottom
            assertEquals(520.0, p.center.x, 3.0); assertEquals(listOf(330.0, 640.0, 950.0)[i], p.center.y, 3.0)
            assertGeometry(FoundFace(p.center, p.edge, p.score), FaceType.SPOT40, spots[i], 0.03)
        }
        // asked for a single face, the best one is taken
        assertEquals(1, FaceFinders.choose(found, null, 1, ClassicFaceFinder.DEFAULT_MIN).faces.size)
    }

    @Test fun aPictureWithoutAFaceGivesNoProposal() {
        val s = Scene(800, 1000, Scene.rgb(90, 120, 80))
        for (y in 0 until 300) for (x in 0 until s.w) s.px[y * s.w + x] = Scene.rgb(90, 150, 230)      // blue sky
        s.stroke(Pt(200.0, 600.0), Pt(600.0, 640.0), 60.0, Scene.rgb(60, 150, 220))                     // a blue tarpaulin
        val found = ClassicFaceFinder.find(s.px, s.w, s.h, FaceType.WA60)
        assertTrue(found.none { it.score >= ClassicFaceFinder.DEFAULT_MIN }, "qualities ${found.map { it.score }}")
        assertTrue(ClassicFaceFinder.find(IntArray(16), 4, 4, FaceType.WA60).isEmpty())
    }

    // ---- the two finders together ----

    private fun circle(cx: Double, cy: Double, r: Double, score: Double) = FoundFace(Pt(cx, cy), listOf(Pt(cx, cy - r), Pt(cx + r, cy), Pt(cx, cy + r), Pt(cx - r, cy)), score)

    @Test fun oneFinderAloneDecides() {
        val classic = listOf(circle(500.0, 500.0, 200.0, 0.9), circle(100.0, 900.0, 80.0, 0.4))
        val c = FaceFinders.choose(classic, null, 1, 0.6)
        assertEquals(listOf(FaceFinders.CLASSIC), c.faces.map { it.source }); assertFalse(c.check)
        assertTrue(FaceFinders.choose(classic, null, 1, 0.95).faces.isEmpty(), "below the quality asked for nothing is proposed")
        val m = FaceFinders.choose(null, listOf(circle(510.0, 495.0, 190.0, 0.7)), 1, 0.6)
        assertEquals(listOf(FaceFinders.MODEL), m.faces.map { it.source }); assertFalse(m.check)
        assertTrue(FaceFinders.choose(null, null, 1, 0.6).faces.isEmpty())
    }

    @Test fun bothFindersConfirmOrAskForACheck() {
        val classic = listOf(circle(500.0, 500.0, 200.0, 0.9))
        // the model agrees: the classical marking is taken, no question
        val agree = FaceFinders.choose(classic, listOf(circle(512.0, 490.0, 210.0, 0.8)), 1, 0.6)
        assertEquals(FaceFinders.BOTH, agree.faces.single().source); assertFalse(agree.check)
        assertEquals(500.0, agree.faces.single().center.x, 1e-9)
        // the model sees the face elsewhere, or a different size, or nothing: the classical find is shown, with a question
        for (model in listOf(listOf(circle(580.0, 500.0, 200.0, 0.8)), listOf(circle(500.0, 500.0, 260.0, 0.8)), emptyList())) {
            val c = FaceFinders.choose(classic, model, 1, 0.6)
            assertEquals(FaceFinders.CLASSIC, c.faces.single().source); assertTrue(c.check)
        }
        // the classical finder has nothing good enough: the model's find is taken
        val only = FaceFinders.choose(listOf(circle(500.0, 500.0, 200.0, 0.3)), listOf(circle(505.0, 500.0, 200.0, 0.8)), 1, 0.6)
        assertEquals(FaceFinders.MODEL, only.faces.single().source); assertFalse(only.check)
        // spots: two confirmed, the third only classical; all three proposed top to bottom, with a question
        val spots = listOf(circle(400.0, 900.0, 100.0, 0.9), circle(400.0, 300.0, 100.0, 0.85), circle(400.0, 600.0, 100.0, 0.8))
        val c = FaceFinders.choose(spots, listOf(circle(402.0, 301.0, 98.0, 0.6), circle(398.0, 905.0, 103.0, 0.7)), 3, 0.6)
        assertEquals(listOf(300.0, 600.0, 900.0), c.faces.map { it.center.y })
        assertEquals(listOf(FaceFinders.BOTH, FaceFinders.CLASSIC, FaceFinders.BOTH), c.faces.map { it.source }); assertTrue(c.check)
    }

    @Test fun spotsTheModelMissedAreShownToItOneByOne() {
        val spots = listOf(circle(400.0, 300.0, 100.0, 0.9), circle(400.0, 520.0, 100.0, 0.85), circle(400.0, 740.0, 100.0, 0.8), circle(900.0, 500.0, 60.0, 0.3))
        // the model saw only the top spot in the whole picture: the other two good finds are still open
        val open = FaceFinders.unconfirmed(spots, listOf(circle(402.0, 298.0, 101.0, 0.94)), 3, 0.6)
        assertEquals(listOf(520.0, 740.0), open.map { it.center.y })
        assertTrue(FaceFinders.unconfirmed(spots, spots.take(3), 3, 0.6).isEmpty())
        // the cut-out: the spot in the middle of the model's picture, at a fixed share of it, and back again
        val f = spots[1]; val lb = FaceCrop.letterbox(f, 800)
        assertEquals(800 / (2 * FaceCrop.FRAME * 100.0), lb.scale, 1e-9)
        val back = lb.toImage(400.0, 400.0)
        assertEquals(400.0, back.x, 1e-9); assertEquals(520.0, back.y, 1e-9)
        val edge = lb.toImage(400.0 + 100.0 * lb.scale, 400.0)          // the blue edge to the right of the centre
        assertEquals(500.0, edge.x, 1e-9)
        assertEquals(listOf(280, 400, 520, 640), FaceCrop.source(f, 2000, 2000).toList())
        // a spot at the picture's edge: the cut-out stays inside
        assertEquals(listOf(0, 0, 150, 170), FaceCrop.source(circle(30.0, 50.0, 100.0, 0.9), 2000, 2000).toList())
        // confirmed that way, all three count as found by both
        val seen = open.map { circle(it.center.x + 3, it.center.y - 2, 97.0, 0.9) }
        val c = FaceFinders.choose(spots, listOf(circle(402.0, 298.0, 101.0, 0.94)) + seen, 3, 0.6)
        assertEquals(listOf(FaceFinders.BOTH, FaceFinders.BOTH, FaceFinders.BOTH), c.faces.map { it.source }); assertFalse(c.check)
    }

    @Test fun whatTrainsTheFaceFinder() {
        val u = FaceFinders.USER; val c = FaceFinders.CLASSIC; val m = FaceFinders.MODEL; val b = FaceFinders.BOTH
        assertTrue(FaceFinders.trainsFace(listOf(u), edited = false, checkAsked = false))          // marked by hand
        assertFalse(FaceFinders.trainsFace(listOf(m), edited = false, checkAsked = false))         // the model's own proposal
        assertTrue(FaceFinders.trainsFace(listOf(m), edited = true, checkAsked = false))           // ... corrected
        assertTrue(FaceFinders.trainsFace(listOf(c), edited = false, checkAsked = false))          // classical find, accepted
        assertTrue(FaceFinders.trainsFace(listOf(b, b, b), edited = false, checkAsked = false))
        assertFalse(FaceFinders.trainsFace(listOf(b, c, b), edited = false, checkAsked = true))    // the app had to ask
        assertTrue(FaceFinders.trainsFace(listOf(b, c, b), edited = true, checkAsked = true))
        assertFalse(FaceFinders.trainsFace(emptyList(), edited = false, checkAsked = false))
        assertEquals("classic", FaceFinders.sourceLabel(listOf(c), false)); assertEquals("both-adjusted", FaceFinders.sourceLabel(listOf(b, b), true))
        assertEquals("mixed", FaceFinders.sourceLabel(listOf(b, u), false)); assertEquals("user", FaceFinders.sourceLabel(listOf(u), true))
        assertNull(FaceFinders.sourceLabel(emptyList(), false))
    }

    /**
     * A check against real photos, which are not part of the repository: set NOCKED_EXPORTS to one or more
     * unpacked training exports of the app (folders with records/ and images/, separated like a PATH). Every
     * hand-marked face must be found with the default quality, close to the marking. Without the variable the
     * test does nothing.
     */
    @Test fun realPhotosFromAnExport() {
        val dirs = System.getenv("NOCKED_EXPORTS")?.split(File.pathSeparator)?.filter { it.isNotBlank() } ?: return
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        var faces = 0; var missed = 0; val lines = ArrayList<String>()
        for (dir in dirs) for (file in File(dir, "records").listFiles { f -> f.name.startsWith("photo-") && f.name.endsWith(".json") }!!.sorted()) {
            val rec = json.decodeFromString(PhotoRecord.serializer(), file.readText())
            val face = FaceType.valueOf(rec.face)
            val raw = javax.imageio.ImageIO.read(File(dir, "images/${rec.image}"))
            // the stored JPEG is as the camera wrote it; the record's marks are in the upright picture
            val w = rec.width; val h = rec.height
            val px = IntArray(w * h)
            for (y in 0 until h) for (x in 0 until w) px[y * w + x] = when (rec.rotation) {
                90 -> raw.getRGB(y, raw.height - 1 - x); 180 -> raw.getRGB(raw.width - 1 - x, raw.height - 1 - y); 270 -> raw.getRGB(raw.width - 1 - y, x); else -> raw.getRGB(x, y) }
            val t0 = System.nanoTime()
            val found = ClassicFaceFinder.find(px, w, h, face)
            val ms = (System.nanoTime() - t0) / 1_000_000
            val good = found.filter { it.score >= ClassicFaceFinder.DEFAULT_MIN }
            for (mark in rec.faces) {
                faces++
                val c = Pt(mark.center[0], mark.center[1]); val hand = FoundFace(c, mark.edge.map { Pt(it[0], it[1]) }, 1.0)
                val hit = good.minByOrNull { hypot(it.center.x - c.x, it.center.y - c.y) }?.takeIf { hypot(it.center.x - c.x, it.center.y - c.y) < 0.3 * hand.radius }
                if (hit == null) { missed++; lines.add("${rec.id} ${rec.face}: NOT FOUND (qualities ${found.map { (it.score * 100).toInt() }})"); continue }
                // the hand-marked edge points, seen through the found marking, should lie at distance 1
                val g = FaceGeometry.fit(hit.center, hit.edge)
                val dev = g?.let { gg -> mark.edge.map { e -> gg.toFace(Pt(e[0], e[1])).let { abs(hypot(it.x, it.y) - 1) } }.average() }
                lines.add("${rec.id} ${rec.face}: quality ${(hit.score * 100).toInt()} %, centre off ${"%.3f".format(hypot(hit.center.x - c.x, hit.center.y - c.y) / hand.radius)}, edge off ${dev?.let { "%.3f".format(it) }} of the radius, $ms ms")
            }
            val extra = good.size - rec.faces.size
            if (extra > 0 && face.spots == 1) lines.add("${rec.id}: ${extra} more above the default quality: ${good.map { (it.score * 100).toInt() }}")
        }
        println(lines.joinToString("\n")); println("faces $faces, missed $missed")
        assertEquals(0, missed, "faces the finder missed")
    }
}
