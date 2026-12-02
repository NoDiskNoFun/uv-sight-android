package de.uvsight.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A face a finder proposes: the centre and points on the outer edge of the blue, in image pixels.
 * [score] is the finder's own measure from 0 to 1: the quality of the classical finder, the confidence of the AI finder.
 */
data class FoundFace(val center: Pt, val edge: List<Pt>, val score: Double) {
    /** Mean distance of the edge points from the centre: the size of the face in the photo. */
    val radius: Double get() = if (edge.isEmpty()) 0.0 else edge.sumOf { hypot(it.x - center.x, it.y - center.y) } / edge.size
}

/**
 * Finds target faces by their colours, without a trained model.
 *
 * The outer edge of the blue is the edge the scoring needs, and blue is rare around a target. So: take the
 * patches of blue, fit an ellipse to the outline of each (arrows across the ring only leave gaps, which a
 * robust fit ignores), sharpen it along rays from the middle, and check what lies inside: blue, then red,
 * then gold. The share of the edge that was found times the share of the right colours is the quality.
 *
 * What counts as blue is judged against the strongest blue of the patch itself, not against fixed limits:
 * in daylight the black ring looks bluish too, only much duller, and would otherwise be taken for the edge.
 *
 * The photo is usually taken at an angle, so the middle of the blue ellipse is not the middle of the face.
 * The ellipses of the red and the gold are shifted less the smaller they are (by the square of their size);
 * following that shift down to size zero gives the true centre.
 */
object ClassicFaceFinder {
    /** Default of the quality a find needs to be proposed. Real faces measured 0.78 and up, wrong finds 0.47 and less. */
    const val DEFAULT_MIN = 0.6
    /** The photo is searched at about this many pixels on its long side. */
    const val WORK_SIDE = 640

    /** Hue ranges in degrees, least saturation and brightness of the three colours. */
    private class Profile(
        val blueLo: Float, val blueHi: Float, val blueS: Float, val blueV: Float,
        val redLo: Float, val redHi: Float, val redS: Float, val redV: Float,
        val goldLo: Float, val goldHi: Float, val goldS: Float, val goldV: Float,
    )
    /** Fits a hall, a flash in the dark and an overcast sky (where the red turns pink and the gold pale). */
    private val NORMAL = Profile(185f, 230f, 0.30f, 0.30f, 325f, 16f, 0.30f, 0.35f, 35f, 75f, 0.18f, 0.40f)
    /** Wider limits for light that shifts the colours (warm lamps, deep shade); tried when the first pass finds too little. */
    private val WIDE = Profile(170f, 245f, 0.20f, 0.20f, 305f, 28f, 0.22f, 0.25f, 25f, 85f, 0.14f, 0.30f)

    private const val OUTLINE_BINS = 72
    private const val RAYS = 120
    private const val MAX_PATCHES = 12
    private const val MIN_AXIS = 6.0          // an ellipse smaller than this (working pixels) is not a face
    private const val MAX_FLATNESS = 2.2      // long axis over short axis: flatter than this is not a usable photo of a face

    /**
     * The faces in a photo, best quality first. [argb] holds the upright picture row by row ([w] x [h], as
     * Android's Bitmap.getPixels gives it); the result is in the same pixels. With fewer finds of at least
     * [minQuality] than the face has spots, a second pass with wider colour limits is made.
     */
    fun find(argb: IntArray, w: Int, h: Int, face: FaceType, minQuality: Double = DEFAULT_MIN): List<FoundFace> {
        if (w < 32 || h < 32 || argb.size < w * h) return emptyList()
        val img = Img.of(argb, w, h)
        var found = pass(img, face, NORMAL)
        if (found.count { it.q >= minQuality } < face.spots) found = merge(found, pass(img, face, WIDE))
        val k = img.k.toDouble()
        fun up(x: Double, y: Double) = Pt((x + 0.5) * k - 0.5, (y + 0.5) * k - 0.5)
        return found.sortedByDescending { it.q }.map { c ->
            val edge = (0 until 6).map { j -> val t = -PI / 2 + j * PI / 3; val l = c.e.radius(cos(t), sin(t)); up(c.e.cx + l * cos(t), c.e.cy + l * sin(t)) }
            FoundFace(up(c.centerX, c.centerY), edge, c.q)
        }
    }

    // ---- the photo at working size ----

    private class Img(val w: Int, val h: Int, val k: Int, val hue: FloatArray, val sat: FloatArray, val value: FloatArray) {
        fun chroma(i: Int) = sat[i] * value[i]
        companion object {
            /** Shrinks by a whole factor (the mean of each block) and turns the colours into hue, saturation and brightness. */
            fun of(argb: IntArray, w0: Int, h0: Int): Img {
                val k = max(1, ceil(max(w0, h0) / WORK_SIDE.toDouble()).toInt())
                val w = w0 / k; val h = h0 / k
                val hue = FloatArray(w * h); val sat = FloatArray(w * h); val value = FloatArray(w * h)
                val n = (k * k * 255).toFloat()
                for (y in 0 until h) for (x in 0 until w) {
                    var r = 0; var g = 0; var b = 0
                    for (dy in 0 until k) { val row = (y * k + dy) * w0 + x * k; for (dx in 0 until k) { val p = argb[row + dx]; r += (p shr 16) and 255; g += (p shr 8) and 255; b += p and 255 } }
                    val rf = r / n; val gf = g / n; val bf = b / n
                    val mx = max(rf, max(gf, bf)); val mn = min(rf, min(gf, bf)); val d = mx - mn
                    val i = y * w + x
                    value[i] = mx; sat[i] = if (mx > 1e-6f) d / mx else 0f
                    hue[i] = if (d < 1e-6f) 0f else 60f * when (mx) {
                        rf -> ((gf - bf) / d).let { if (it < 0) it + 6 else it }
                        gf -> (bf - rf) / d + 2
                        else -> (rf - gf) / d + 4
                    }
                }
                return Img(w, h, k, hue, sat, value)
            }
        }
    }

    private fun inHue(h: Float, lo: Float, hi: Float) = if (lo <= hi) h in lo..hi else h >= lo || h <= hi

    // ---- ellipses ----

    /** An ellipse as centre and quadratic form: a dx^2 + 2 b dx dy + c dy^2 = 1 on its outline. */
    private class Ellipse(val cx: Double, val cy: Double, val a: Double, val b: Double, val c: Double) {
        /** Distance from the centre in units of the ellipse: 1 on the outline. */
        fun rho(x: Double, y: Double): Double { val dx = x - cx; val dy = y - cy; return sqrt(max(0.0, a * dx * dx + 2 * b * dx * dy + c * dy * dy)) }
        /** Pixels from the centre to the outline in the direction (dx, dy), a unit vector. */
        fun radius(dx: Double, dy: Double) = 1 / sqrt(a * dx * dx + 2 * b * dx * dy + c * dy * dy)
        private val disc = sqrt(max(0.0, (a + c) * (a + c) / 4 - (a * c - b * b)))
        val minor: Double get() = 1 / sqrt((a + c) / 2 + disc)
        val major: Double get() = 1 / sqrt(max(1e-12, (a + c) / 2 - disc))
        /** Half the width and height of the box around the ellipse grown by the factor [f]. */
        fun halfW(f: Double) = f * sqrt(c / (a * c - b * b))
        fun halfH(f: Double) = f * sqrt(a / (a * c - b * b))
    }

    /** Points as two arrays with a count. */
    private class Pts(n: Int) {
        val x = DoubleArray(n); val y = DoubleArray(n); var n = 0
        fun add(px: Double, py: Double) { x[n] = px; y[n] = py; n++ }
    }

    /**
     * Least squares conic through the chosen points, with a + c = 1 (that excludes nothing an ellipse can be):
     *   q (x^2 - y^2) / 2 + b xy + d x + e y + f = -(x^2 + y^2) / 2,   a = (1 + q) / 2, c = (1 - q) / 2
     * null if the points do not describe an ellipse.
     */
    private fun conicFit(p: Pts, sel: IntArray, count: Int): Ellipse? {
        if (count < 5) return null
        var mx = 0.0; var my = 0.0
        for (j in 0 until count) { mx += p.x[sel[j]]; my += p.y[sel[j]] }
        mx /= count; my /= count
        var v = 0.0
        for (j in 0 until count) { val dx = p.x[sel[j]] - mx; val dy = p.y[sel[j]] - my; v += dx * dx + dy * dy }
        val sc = sqrt(v / (2 * count)) + 1e-9
        val m = Array(5) { DoubleArray(5) }; val rhs = DoubleArray(5); val row = DoubleArray(5)
        for (j in 0 until count) {
            val x = (p.x[sel[j]] - mx) / sc; val y = (p.y[sel[j]] - my) / sc
            row[0] = (x * x - y * y) / 2; row[1] = x * y; row[2] = x; row[3] = y; row[4] = 1.0
            val t = -(x * x + y * y) / 2
            for (r in 0 until 5) { rhs[r] += row[r] * t; for (c in 0 until 5) m[r][c] += row[r] * row[c] }
        }
        val s = FaceGeometry.solve(m, rhs) ?: return null
        val a = (1 + s[0]) / 2; val c = (1 - s[0]) / 2; val b = s[1]; val d = s[2]; val e = s[3]; val f = s[4]
        val det = 4 * a * c - b * b
        if (det <= 1e-12) return null                                  // not an ellipse
        val cx = (-2 * c * d + b * e) / det; val cy = (-2 * a * e + b * d) / det
        val k = -(f + (d * cx + e * cy) / 2)
        if (k <= 1e-12) return null
        return Ellipse(cx * sc + mx, cy * sc + my, a / k / (sc * sc), b / 2 / k / (sc * sc), c / k / (sc * sc))
    }

    private class Fit(val e: Ellipse, val inliers: Int)

    /**
     * The ellipse most of the points lie on: many times an ellipse through five random points, counting the
     * points within [tol] of it (in units of its size); then a fit to all points of the best count. The random
     * numbers always start the same, so a photo always gives the same result.
     */
    private fun robustEllipse(p: Pts, tol: Double, iterations: Int = 120): Fit? {
        val n = p.n
        if (n < 8) return null
        var seed = 12345L
        fun rnd(bound: Int): Int { seed = (seed * 6364136223846793005L + 1442695040888963407L); return (((seed ushr 33) % bound).toInt() + bound) % bound }
        val pick = IntArray(5); val inl = IntArray(n); var best = IntArray(0)
        repeat(iterations) {
            var c = 0
            while (c < 5) { val r = rnd(n); var dup = false; for (j in 0 until c) if (pick[j] == r) dup = true; if (!dup) pick[c++] = r }
            val e = conicFit(p, pick, 5) ?: return@repeat
            var cnt = 0
            for (i in 0 until n) if (abs(e.rho(p.x[i], p.y[i]) - 1) < tol) inl[cnt++] = i
            if (cnt > best.size) best = inl.copyOf(cnt)
        }
        if (best.size < 8) return null
        var e: Ellipse? = null
        repeat(3) {
            val fit = conicFit(p, best, best.size) ?: return null
            e = fit
            var cnt = 0
            for (i in 0 until n) if (abs(fit.rho(p.x[i], p.y[i]) - 1) < tol) inl[cnt++] = i
            if (cnt < 8) return null
            val same = cnt == best.size && (0 until cnt).all { inl[it] == best[it] }
            best = inl.copyOf(cnt)
            if (same) return Fit(fit, cnt)
        }
        return e?.let { Fit(it, best.size) }
    }

    // ---- searching along rays from the middle ----

    /**
     * The outer edge of the blue on [RAYS] rays: walking inwards from outside the ellipse, the first place from
     * which blue holds for three samples, coming from something that is not blue. A ray on which the blue
     * reaches out of the picture, or starts right at the outer end, gives no point.
     */
    private fun outerEdge(img: Img, e: Ellipse, blue: (Int) -> Boolean): Pts {
        val out = Pts(RAYS); val lo = 0.55; val hi = 1.30
        for (k in 0 until RAYS) {
            val t = 2 * PI * k / RAYS; val dx = cos(t); val dy = sin(t)
            val l = e.radius(dx, dy)
            val steps = max(8, ((hi - lo) * l / 0.5).toInt()); val half = l * (hi - lo) / steps / 2
            var run = 0; var before = false; var candX = 0.0; var candY = 0.0; var candOk = false
            for (i in 0..steps) {
                val r = hi - (hi - lo) * i / steps
                val x = e.cx + dx * l * r; val y = e.cy + dy * l * r
                val xi = x.roundToInt(); val yi = y.roundToInt()
                if (xi < 0 || yi < 0 || xi >= img.w || yi >= img.h) { run = 0; before = false; continue }
                if (blue(yi * img.w + xi)) {
                    if (run == 0) { candX = x + dx * half; candY = y + dy * half; candOk = before }
                    if (++run >= 3) break
                } else run = 0
                before = true
            }
            if (run >= 3 && candOk) out.add(candX, candY)
        }
        return out
    }

    /** The outer edge of an inner colour: walking outwards from [lo] to [hi] (units of the blue ellipse), where it is seen last. */
    private fun innerEdge(img: Img, e: Ellipse, lo: Double, hi: Double, colour: (Int) -> Boolean): Pts {
        val out = Pts(RAYS)
        for (k in 0 until RAYS) {
            val t = 2 * PI * k / RAYS; val dx = cos(t); val dy = sin(t)
            val l = e.radius(dx, dy)
            val steps = max(6, ((hi - lo) * l / 0.5).toInt()); val half = l * (hi - lo) / steps / 2
            var seen = 0; var last = -1; var lx = 0.0; var ly = 0.0
            for (i in 0..steps) {
                val r = lo + (hi - lo) * i / steps
                val x = e.cx + dx * l * r; val y = e.cy + dy * l * r
                val xi = x.roundToInt(); val yi = y.roundToInt()
                if (xi < 0 || yi < 0 || xi >= img.w || yi >= img.h) continue
                if (colour(yi * img.w + xi)) { seen++; last = i; lx = x + dx * half; ly = y + dy * half }
            }
            if (seen >= 3 && last in 1 until steps) out.add(lx, ly)
        }
        return out
    }

    /** Share of the pixels between [from] and [to] (units of the ellipse) that have the colour. */
    private fun bandShare(img: Img, e: Ellipse, from: Double, to: Double, colour: (Int) -> Boolean): Double {
        val x0 = max(0, (e.cx - e.halfW(to)).toInt()); val x1 = min(img.w - 1, ceil(e.cx + e.halfW(to)).toInt())
        val y0 = max(0, (e.cy - e.halfH(to)).toInt()); val y1 = min(img.h - 1, ceil(e.cy + e.halfH(to)).toInt())
        var n = 0; var hit = 0
        for (y in y0..y1) for (x in x0..x1) {
            val r = e.rho(x.toDouble(), y.toDouble())
            if (r >= from && r < to) { n++; if (colour(y * img.w + x)) hit++ }
        }
        return if (n == 0) 0.0 else hit.toDouble() / n
    }

    // ---- one pass over the photo ----

    private class Cand(val e: Ellipse, val q: Double, val centerX: Double, val centerY: Double)

    private fun pass(img: Img, face: FaceType, pr: Profile): List<Cand> {
        val n = img.w * img.h
        val loose = BooleanArray(n) { inHue(img.hue[it], pr.blueLo, pr.blueHi) && img.sat[it] >= pr.blueS && img.value[it] >= pr.blueV }
        val red = { i: Int -> inHue(img.hue[i], pr.redLo, pr.redHi) && img.sat[i] >= pr.redS && img.value[i] >= pr.redV }
        val gold = { i: Int -> inHue(img.hue[i], pr.goldLo, pr.goldHi) && img.sat[i] >= pr.goldS && img.value[i] >= pr.goldV }
        val goldEdge = 2.0 / face.edgeRings; val redEdge = 4.0 / face.edgeRings      // outer edges of gold and red, blue edge = 1

        // patches of blue: pixels that touch, also diagonally
        val order = IntArray(n); val seen = BooleanArray(n)
        val patches = ArrayList<IntArray>()          // [from, to) in order
        var tail = 0
        val minPx = max(30, (0.0004 * n).toInt())
        for (start in 0 until n) {
            if (!loose[start] || seen[start]) continue
            val from = tail; var head = tail
            order[tail++] = start; seen[start] = true
            while (head < tail) {
                val i = order[head++]; val x = i % img.w; val y = i / img.w
                for (dy in -1..1) for (dx in -1..1) {
                    val xx = x + dx; val yy = y + dy
                    if (xx < 0 || yy < 0 || xx >= img.w || yy >= img.h) continue
                    val j = yy * img.w + xx
                    if (loose[j] && !seen[j]) { seen[j] = true; order[tail++] = j }
                }
            }
            if (tail - from >= minPx) patches.add(intArrayOf(from, tail))
        }
        patches.sortByDescending { it[1] - it[0] }

        val cands = ArrayList<Cand>()
        for (patch in patches.take(MAX_PATCHES)) {
            val from = patch[0]; val to = patch[1]
            // the face's blue is the strong blue of this patch: at least half as strong as its upper quarter
            val ch = FloatArray(to - from) { img.chroma(order[from + it]) }.also { it.sort() }
            val thr = max(0.12f, 0.5f * ch[(ch.size * 3) / 4])
            val blue = { i: Int -> inHue(img.hue[i], pr.blueLo, pr.blueHi) && img.chroma(i) >= thr }
            // outline of the strong blue: its farthest pixel in each direction, seen from the middle of its box
            var x0 = img.w; var x1 = -1; var y0 = img.h; var y1 = -1; var strong = 0
            for (j in from until to) { val i = order[j]; if (img.chroma(i) < thr) continue; strong++
                val x = i % img.w; val y = i / img.w; if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y }
            if (strong < 30) continue
            val mx = (x0 + x1) / 2.0; val my = (y0 + y1) / 2.0
            val far = DoubleArray(OUTLINE_BINS) { -1.0 }; val farI = IntArray(OUTLINE_BINS)
            for (j in from until to) { val i = order[j]; if (img.chroma(i) < thr) continue
                val dx = i % img.w - mx; val dy = i / img.w - my
                val bin = (((kotlin.math.atan2(dy, dx) + PI) / (2 * PI) * OUTLINE_BINS).toInt()).coerceIn(0, OUTLINE_BINS - 1)
                val d = dx * dx + dy * dy
                if (d > far[bin]) { far[bin] = d; farI[bin] = i } }
            val outline = Pts(OUTLINE_BINS)
            for (b in 0 until OUTLINE_BINS) if (far[b] >= 0) outline.add((farI[b] % img.w).toDouble(), (farI[b] / img.w).toDouble())
            var e = robustEllipse(outline, 0.04)?.e ?: continue
            if (!plausible(e, img)) continue
            // sharpen along rays, twice: the second round starts from the better ellipse
            var fit: Fit? = null
            for (round in 0 until 2) { fit = robustEllipse(outerEdge(img, e, blue), 0.03) ?: break; e = fit.e }
            if (fit == null || !plausible(e, img)) continue
            if (e.cx < 0 || e.cy < 0 || e.cx >= img.w || e.cy >= img.h) continue        // a neighbour's face cut off by the picture's edge
            val support = fit.inliers.toDouble() / RAYS
            val colours = (bandShare(img, e, redEdge + 0.04, 0.97, blue) + bandShare(img, e, goldEdge + 0.04, redEdge - 0.04, red) + bandShare(img, e, 0.0, goldEdge - 0.04, gold)) / 3
            val q = support * min(1.0, colours / 0.75)
            if (q < 0.05) continue
            val c = trueCentre(img, e, goldEdge, redEdge, red, gold)
            cands.add(Cand(e, q, c[0], c[1]))
        }
        return merge(emptyList(), cands)
    }

    private fun plausible(e: Ellipse, img: Img) = e.minor >= MIN_AXIS && e.major / e.minor <= MAX_FLATNESS && e.major <= max(img.w, img.h)

    /**
     * The centre of the face. Seen at an angle, the middle of a ring's ellipse is shifted from the true centre in
     * proportion to the square of the ring's size. So the middles of the blue, the red and the gold ellipse lie on
     * a line over the squared size, and where that line reaches size zero is the centre. Without the inner
     * ellipses (arrows all over the middle) the middle of the blue has to do.
     */
    private fun trueCentre(img: Img, e: Ellipse, goldEdge: Double, redEdge: Double, red: (Int) -> Boolean, gold: (Int) -> Boolean): DoubleArray {
        val r = robustEllipse(innerEdge(img, e, goldEdge * 0.6, redEdge * 1.2) { red(it) || gold(it) }, 0.04)?.e
        val g = robustEllipse(innerEdge(img, e, 0.0, goldEdge * 1.5, gold), 0.06)?.e
        // an inner ellipse far from where it belongs is something else (fletching, a neighbouring ring)
        fun ok(i: Ellipse?, size: Double) = i != null && e.rho(i.cx, i.cy) < 0.25 && abs(sqrt(i.minor * i.major) / sqrt(e.minor * e.major) / size - 1) < 0.25
        val xs = ArrayList<Double>(); val px = ArrayList<Double>(); val py = ArrayList<Double>()
        xs.add(1.0); px.add(e.cx); py.add(e.cy)
        if (ok(r, redEdge)) { xs.add(redEdge * redEdge); px.add(r!!.cx); py.add(r.cy) }
        if (ok(g, goldEdge)) { xs.add(goldEdge * goldEdge); px.add(g!!.cx); py.add(g.cy) }
        if (xs.size < 2) return doubleArrayOf(e.cx, e.cy)
        // straight line through (size^2, middle), read at size 0
        val n = xs.size; val sx = xs.sum(); val sxx = xs.sumOf { it * it }
        val den = n * sxx - sx * sx
        fun at0(v: List<Double>): Double { val sy = v.sum(); val sxy = (0 until n).sumOf { xs[it] * v[it] }; return (sy * sxx - sx * sxy) / den }
        val cx = at0(px); val cy = at0(py)
        return if (e.rho(cx, cy) < 0.25) doubleArrayOf(cx, cy) else doubleArrayOf(e.cx, e.cy)
    }

    /** One find per face: of two that cover each other's middle the better one stays. */
    private fun merge(a: List<Cand>, b: List<Cand>): List<Cand> {
        val keep = ArrayList<Cand>()
        for (c in (a + b).sortedByDescending { it.q }) if (keep.none { it.e.rho(c.e.cx, c.e.cy) <= 1 || c.e.rho(it.e.cx, it.e.cy) <= 1 }) keep.add(c)
        return keep
    }
}

/** One face of the photo as the finders propose it together. [source]: "classic", "model", or "both" when they agree. */
data class FaceProposal(val center: Pt, val edge: List<Pt>, val source: String, val score: Double)

/** The proposals for a photo, top to bottom; [check]: the app should ask the user to look before going on. */
data class FaceChoice(val faces: List<FaceProposal>, val check: Boolean)

/** How the classical finder and the AI finder work together. */
object FaceFinders {
    const val CLASSIC = "classic"
    const val MODEL = "model"
    const val BOTH = "both"
    const val USER = "user"
    /** Two finds are the same face when centre and size differ by no more than this share of the size. */
    const val AGREE = 0.15

    fun agree(a: FoundFace, b: FoundFace): Boolean {
        val r = a.radius
        if (r <= 0 || b.radius <= 0) return false
        return hypot(a.center.x - b.center.x, a.center.y - b.center.y) <= AGREE * r && abs(b.radius / r - 1) <= AGREE
    }
    private fun sameSpot(a: FoundFace, b: FoundFace) = hypot(a.center.x - b.center.x, a.center.y - b.center.y) < max(a.radius, b.radius)

    /**
     * What to propose. [classic] and [model] are the finds of the two finders, null for a finder that is switched
     * off (or has no model); the model's finds are already those above its confidence threshold, the classical
     * ones are measured against [classicMin] here.
     *
     * One finder: its best finds are taken. Both: a classical find the model confirms is taken as it is (the
     * classical marking is the more exact one); a classical find without confirmation is proposed, but the user
     * is asked to check; where only the model found something, its find is taken.
     */
    fun choose(classic: List<FoundFace>?, model: List<FoundFace>?, spots: Int, classicMin: Double): FaceChoice {
        val cl = classic?.filter { it.score >= classicMin }?.sortedByDescending { it.score } ?: emptyList()
        val ml = model?.sortedByDescending { it.score } ?: emptyList()
        fun prop(f: FoundFace, source: String) = FaceProposal(f.center, f.edge, source, f.score)
        val ranked: List<FaceProposal> = when {
            classic == null && model == null -> emptyList()
            model == null -> cl.map { prop(it, CLASSIC) }
            classic == null -> ml.map { prop(it, MODEL) }
            else -> {
                val used = HashSet<Int>()
                val confirmed = ArrayList<FaceProposal>(); val open = ArrayList<FaceProposal>()
                for (c in cl) {
                    val m = ml.indices.firstOrNull { it !in used && agree(c, ml[it]) }
                    if (m != null) { used.add(m); confirmed.add(prop(c, BOTH)) } else open.add(prop(c, CLASSIC))
                }
                val alone = ml.filterIndexed { i, m -> i !in used && cl.none { sameSpot(it, m) } }.map { prop(it, MODEL) }
                confirmed + open + alone
            }
        }
        val taken = ranked.take(spots).sortedBy { it.center.y }
        return FaceChoice(taken, check = classic != null && model != null && taken.any { it.source == CLASSIC })
    }

    /**
     * The classical finds (the best [spots] of at least [classicMin]) that no face of the model confirms yet:
     * these are worth showing to the model once more, each on its own (see [FaceCrop]).
     */
    fun unconfirmed(classic: List<FoundFace>, model: List<FoundFace>, spots: Int, classicMin: Double): List<FoundFace> =
        classic.filter { it.score >= classicMin }.sortedByDescending { it.score }.take(spots).filter { c -> model.none { agree(c, it) } }

    /** The word for the record: the one source of all faces, or "mixed"; "-adjusted" once the user moved a point of a proposal. */
    fun sourceLabel(sources: List<String>, edited: Boolean): String? {
        if (sources.isEmpty()) return null
        val one = sources.distinct().singleOrNull() ?: "mixed"
        return if (edited && one != USER) "$one-adjusted" else one
    }

    /**
     * Does the face marking of a photo train the AI finder? Marked or corrected by hand: yes. The model's own
     * proposal, accepted untouched: no, it would only learn from itself. A classical find accepted untouched: yes,
     * unless the app had to ask for a check (then nobody vouched for it).
     */
    fun trainsFace(sources: List<String>, edited: Boolean, checkAsked: Boolean): Boolean {
        if (sources.isEmpty()) return false
        if (edited || sources.all { it == USER }) return true
        if (sources.any { it == MODEL }) return false
        return !checkAsked
    }
}

/**
 * One found face alone in front of the AI finder. A model that learnt from photos of a single face takes
 * only one of the three spots of a spot face for a face (measured: always the top one, the others with 2 %
 * confidence). Shown one spot at a time it confirms each of them: the square around the spot, nothing of its
 * neighbours, set into a grey picture at the size a face usually has in a photo.
 */
object FaceCrop {
    /** Half the side of the cut-out, in units of the face's radius: the spot and a little paper, not the next spot. */
    const val TIGHT = 1.2
    /** Half the side of the picture the model gets, in the same units: the face then fills the share it does in a usual photo. */
    const val FRAME = 3.5

    /** How the cut-out sits in the model's square input: image pixel p lands at p * scale + pad. */
    fun letterbox(face: FoundFace, inputSize: Int): Letterbox {
        val scale = inputSize / (2 * FRAME * face.radius)
        return Letterbox(scale, inputSize / 2.0 - face.center.x * scale, inputSize / 2.0 - face.center.y * scale, inputSize)
    }

    /** The part of the photo to show, [left, top, right, bottom] in image pixels, kept inside the photo. */
    fun source(face: FoundFace, imageW: Int, imageH: Int): IntArray {
        val r = TIGHT * face.radius
        return intArrayOf(max(0, (face.center.x - r).toInt()), max(0, (face.center.y - r).toInt()),
            min(imageW, ceil(face.center.x + r).toInt()), min(imageH, ceil(face.center.y + r).toInt()))
    }
}
