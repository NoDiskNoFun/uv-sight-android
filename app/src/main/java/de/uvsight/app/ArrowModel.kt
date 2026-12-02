package de.uvsight.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import de.uvsight.core.Detection
import de.uvsight.core.Letterbox
import de.uvsight.core.YoloPoseDecoder
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/** One TFLite model of the set, as the app read it when it was imported. */
@Serializable
data class ModelPart(val name: String, val inputSize: Int, val inputType: String, val outputShape: List<Int>, val keypoints: Int = 1)

/** The trainer's evaluation of the models on its validation photos (model.json in the ZIP); every field may be missing. */
@Serializable
data class ModelEval(
    @SerialName("train_photos") val trainPhotos: Int? = null, @SerialName("val_photos") val valPhotos: Int? = null,
    val arrows: Int? = null, val found: Int? = null, @SerialName("false_alarms") val falseAlarms: Int? = null,
    val recall: Double? = null, val precision: Double? = null,
    @SerialName("mm_error_median") val mmErrorMedian: Double? = null, @SerialName("ring_accuracy") val ringAccuracy: Double? = null,
    @SerialName("face_photos") val facePhotos: Int? = null, @SerialName("face_found") val faceFound: Int? = null,
    @SerialName("face_center_mm_median") val faceCenterMm: Double? = null, @SerialName("face_ring_accuracy") val faceRingAccuracy: Double? = null,
)

/**
 * Where a model runs on this phone and how long one photo takes there (loading the model included, as the
 * app does per photo), measured once after the import. gpuFirstMs is the GPU's first run, with the kernel
 * compile; gpuMs the second, from the kernel cache: gpuCache says whether that cache made a difference.
 */
@Serializable
data class RunInfo(val backend: String, val ms: Long, val cpuMs: Long? = null, val gpuMs: Long? = null, val gpuError: String? = null,
                   val gpuFirstMs: Long? = null, val gpuCache: Boolean? = null)

/**
 * What is installed: the arrow detector (the fields name..outputShape, kept flat so model.json files of
 * earlier versions still read), the face finder if the ZIP had one, the trainer's evaluation, and where
 * each model runs on this phone.
 */
@Serializable
data class ModelInfo(
    val name: String, val inputSize: Int, val inputType: String, val outputShape: List<Int>, val imported: Long,
    val face: ModelPart? = null, val eval: ModelEval? = null, val trained: Long? = null, val arrowsPresent: Boolean = true,
    val arrowsRun: RunInfo? = null, val faceRun: RunInfo? = null,
    val category: String? = null,     // "fast" / "medium" / "strong" when the trainer made it for a release; the app looks for updates of that category
    val sha256: String? = null,       // checksum of the ZIP it was downloaded as, null when imported from a file
) {
    val arrows: ModelPart? get() = if (arrowsPresent) ModelPart(name, inputSize, inputType, outputShape, 1) else null
    /** True once both installed models have been measured. */
    val measured: Boolean get() = (!arrowsPresent || arrowsRun != null) && (face == null || faceRun != null)
}

/**
 * The detection models of the app, kept in private storage: arrows.tflite (entry point per arrow) and
 * face.tflite (centre and four edge points of the blue ring), plus model.json with what the trainer measured.
 */
class ModelStore(context: Context) {
    private val dir = File(context.filesDir, "model").apply { mkdirs() }
    /** The GPU's compiled kernels, kept between runs (like a game's shader cache); the code cache dir is what TFLite recommends. */
    private val gpuCache = File(context.codeCacheDir, "tflite-gpu").apply { mkdirs() }
    val arrowsFile = File(dir, "arrows.tflite")
    val faceFile = File(dir, "face.tflite")
    /** The arrow model, as earlier versions named it. */
    val modelFile get() = arrowsFile
    private val infoFile = File(dir, "model.json")
    /** The set that was installed before the last ZIP came in: kept so a new model can be undone. */
    private val prevDir = File(dir, "previous")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    val hasArrows get() = arrowsFile.exists()
    val hasFace get() = faceFile.exists()

    fun info(): ModelInfo? = if ((hasArrows || hasFace) && infoFile.exists()) runCatching { json.decodeFromString(ModelInfo.serializer(), infoFile.readText()) }.getOrNull() else null

    /**
     * Imports a model ZIP from the trainer (arrows.tflite, face.tflite, model.json; replaces everything) or a
     * single .tflite file (replaces the arrow or the face model, whichever its keypoint count says). `src` is a
     * copy of the picked file on disk: everything streams file to file, no model is held in memory (a float32
     * medium model is 80 MB, more than the app's heap allows twice over).
     * Throws with a plain message when nothing usable is in the file.
     */
    fun import(src: File, name: String, sha256: String? = null): ModelInfo {
        val head = ByteArray(4); src.inputStream().use { it.read(head) }
        val isZip = head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()
        val parts = HashMap<Int, Pair<File, ModelPart>>()        // keypoints -> the model file waiting in dir and what the probe read
        var evalJson: JsonObject? = null
        try {
            if (isZip) {
                java.util.zip.ZipFile(src).use { z ->
                    for (e in z.entries()) {
                        val base = e.name.substringAfterLast('/')
                        when {
                            e.isDirectory -> {}
                            base.endsWith(".tflite") -> {
                                val tmp = File(dir, "pending-${parts.size}.tflite")
                                z.getInputStream(e).use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
                                val part = probe(tmp, base); parts[part.keypoints]?.first?.delete(); parts[part.keypoints] = tmp to part
                            }
                            base == "model.json" -> evalJson = runCatching { json.parseToJsonElement(z.getInputStream(e).bufferedReader().use { it.readText() }).jsonObject }.getOrNull()
                        }
                    }
                }
                if (parts.isEmpty()) throw IllegalArgumentException("Not a model ZIP: no .tflite file inside")
            } else {
                val tmp = File(dir, "pending-0.tflite"); src.copyTo(tmp, overwrite = true)
                val part = probe(tmp, name); parts[part.keypoints] = tmp to part
            }
            val unknown = parts.keys.filter { it != 1 && it != 5 }
            if (unknown.isNotEmpty()) throw IllegalArgumentException("Not a usable model: ${unknown.first()} keypoints per object (1 = arrows, 5 = face)")
            val old = info()
            // a ZIP replaces the whole set: the installed one moves aside instead of being deleted
            if (isZip) { keepPrevious(); arrowsFile.delete(); faceFile.delete() }
            parts[1]?.let { arrowsFile.delete(); it.first.renameTo(arrowsFile) }
            parts[5]?.let { faceFile.delete(); it.first.renameTo(faceFile) }
            val arrows = if (hasArrows) (parts[1]?.second ?: old?.arrows) else null
            val face = if (hasFace) (parts[5]?.second ?: old?.face) else null
            val eval = evalJson?.get("eval")?.let { runCatching { json.decodeFromJsonElement(ModelEval.serializer(), it) }.getOrNull() }
            val setName = evalJson?.get("name")?.jsonPrimitive?.contentOrNull ?: (if (isZip) name.removeSuffix(".zip") else arrows?.name ?: face?.name ?: name)
            val info = ModelInfo(
                name = setName, inputSize = arrows?.inputSize ?: face?.inputSize ?: 0, inputType = arrows?.inputType ?: "", outputShape = arrows?.outputShape ?: emptyList(),
                imported = System.currentTimeMillis(), face = face, eval = if (isZip) eval else null,
                trained = evalJson?.get("trained")?.jsonPrimitive?.doubleOrNull?.let { (it * 1000).toLong() }, arrowsPresent = arrows != null,
                category = if (isZip) evalJson?.get("category")?.jsonPrimitive?.contentOrNull else null, sha256 = if (isZip) sha256 else null,
            )
            infoFile.writeText(json.encodeToString(ModelInfo.serializer(), info))
            return info
        } finally { parts.values.forEach { it.first.delete() } }
    }

    /** Loads the model once to read its shapes; throws when TFLite cannot or the shapes are not a pose model. */
    private fun probe(file: File, name: String): ModelPart {
        try { return TflitePoseDetector(file).use { it.describe(name) } }
        catch (e: Exception) { throw IllegalArgumentException("Not a usable model ($name): ${e.message}") }
    }

    fun remove() { arrowsFile.delete(); faceFile.delete(); infoFile.delete(); prevDir.deleteRecursively() }

    val hasPrevious get() = File(prevDir, "model.json").exists()
    /** What the set kept aside is, or null when there is none. */
    fun previousInfo(): ModelInfo? = File(prevDir, "model.json").takeIf { it.exists() }?.let { f -> runCatching { json.decodeFromString(ModelInfo.serializer(), f.readText()) }.getOrNull() }

    private val setFiles = listOf("arrows.tflite", "face.tflite", "model.json")
    /** Moves the installed set aside, in place of an older one kept there. Costs its size in storage a second time. */
    private fun keepPrevious() {
        if (!(hasArrows || hasFace) || !infoFile.exists()) return
        prevDir.deleteRecursively(); prevDir.mkdirs()
        for (n in setFiles) File(dir, n).takeIf { it.exists() }?.renameTo(File(prevDir, n))
    }
    /** Swaps the installed set with the one kept aside: back to the previous model, and back again if wanted. */
    fun restorePrevious(): ModelInfo? {
        if (!hasPrevious) return null
        val swap = File(dir, "swap").apply { deleteRecursively(); mkdirs() }
        for (n in setFiles) File(dir, n).takeIf { it.exists() }?.renameTo(File(swap, n))
        for (n in setFiles) File(prevDir, n).takeIf { it.exists() }?.renameTo(File(dir, n))
        prevDir.deleteRecursively()
        if (File(swap, "model.json").exists()) swap.renameTo(prevDir) else swap.deleteRecursively()
        return info()
    }

    /**
     * The test run after an import, on a blank photo, timing what the app does per photo: load the model, run it,
     * close it. The CPU twice (the second counts), the GPU twice: the first run compiles the kernels and fills the
     * cache, the second shows whether the cache works and what a photo really costs. The GPU is kept when its
     * second run is not slower than the CPU; the choice and the times land in model.json. Call off the UI thread.
     */
    fun measure(progress: (stage: String, done: Int, total: Int) -> Unit = { _, _, _ -> }): ModelInfo? {
        val info = info() ?: return null
        val total = (if (hasArrows) 4 else 0) + (if (hasFace) 4 else 0)     // per model: CPU twice, GPU compile, GPU from the cache
        var done = 0
        fun step(stage: String) { progress(stage, done, total); done++ }
        fun time(file: File, gpu: Boolean): Long {
            val t0 = System.nanoTime()
            TflitePoseDetector(file, gpu, gpuCache).use { d ->
                val probe = Bitmap.createBitmap(d.inputSize * 4 / 3, d.inputSize, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(200, 200, 190)) }
                d.detect(probe, 0.5)
            }
            return (System.nanoTime() - t0) / 1_000_000
        }
        fun run(file: File): RunInfo {
            val which = if (file == faceFile) "face" else "arrows"
            step("cpu:$which"); time(file, false); step("cpu:$which"); val cpu = time(file, false)
            step("compile:$which"); val first = runCatching { time(file, true) }
            step("gpu:$which"); val second = if (first.isSuccess) runCatching { time(file, true) } else first
            val g = second.getOrNull(); val g1 = first.getOrNull()
            val cache = if (g != null && g1 != null) g < g1 * 0.6 else null       // the compile step gone: the cache works
            return if (g != null && g <= cpu) RunInfo("gpu", g, cpu, g, null, g1, cache)
                   else RunInfo("cpu", cpu, cpu, g, second.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName }, g1, cache)
        }
        val updated = info.copy(arrowsRun = if (hasArrows) runCatching { run(arrowsFile) }.getOrNull() else null, faceRun = if (hasFace) runCatching { run(faceFile) }.getOrNull() else null)
        infoFile.writeText(json.encodeToString(ModelInfo.serializer(), updated))
        progress("done", total, total)
        return updated
    }

    /** A detector for this file on the backend the test run chose; falls back to the CPU if the GPU refuses today. */
    fun detector(file: File): TflitePoseDetector {
        val run = if (file == faceFile) info()?.faceRun else info()?.arrowsRun
        if (run?.backend == "gpu") runCatching { return TflitePoseDetector(file, true, gpuCache) }
        return TflitePoseDetector(file, false)
    }
}

/**
 * Runs a YOLO pose export (one keypoint per arrow, or five per face) on a photo. Input size, layout
 * ([1, N, N, 3] or channels-first [1, 3, N, N]), tensor types and quantisation are read from the model,
 * so the app adapts to whatever the training produced. Coordinates that come out normalised are scaled up.
 */
class TflitePoseDetector(file: File, gpu: Boolean = false, gpuCache: File? = null) : AutoCloseable {
    // The GPU delegate lives on the thread that created it: create and use a detector on one thread.
    private val delegate: org.tensorflow.lite.gpu.GpuDelegate? = if (!gpu) null else {
        val compat = org.tensorflow.lite.gpu.CompatibilityList()
        require(compat.isDelegateSupportedOnThisDevice) { "GPU not supported on this phone" }
        val opts = compat.bestOptionsForThisDevice
        // compiled kernels go to disk the first time and come back from there afterwards (OpenCL only; the token names the model's version)
        if (gpuCache != null) opts.setSerializationParams(gpuCache.path, "${file.name}-${file.length()}-${file.lastModified()}")
        org.tensorflow.lite.gpu.GpuDelegate(opts)
    }
    val backend: String = if (delegate != null) "gpu" else "cpu"
    private val interpreter = org.tensorflow.lite.Interpreter(file, org.tensorflow.lite.Interpreter.Options().setNumThreads(4).apply { delegate?.let { addDelegate(it) } })
    private val input = interpreter.getInputTensor(0)
    private val output = interpreter.getOutputTensor(0)
    val inputSize: Int
    val keypoints: Int
    private val channelsFirst: Boolean
    init {
        val s = input.shape()
        require(s.size == 4 && ((s[3] == 3 && s[1] == s[2]) || (s[1] == 3 && s[2] == s[3]))) { "input shape ${s.toList()} is neither [1, N, N, 3] nor [1, 3, N, N]" }
        channelsFirst = s[1] == 3 && s[3] != 3
        inputSize = if (channelsFirst) s[2] else s[1]
        keypoints = YoloPoseDecoder.keypointsOf(output.shape()) ?: throw IllegalArgumentException("output shape ${output.shape().toList()} is not a pose output")
    }

    fun describe(name: String) = ModelPart(name, inputSize, input.dataType().name, output.shape().toList(), keypoints)

    fun detect(bitmap: Bitmap, confThreshold: Double): List<Detection> =
        detect(bitmap, Letterbox.fit(bitmap.width, bitmap.height, inputSize), android.graphics.Rect(0, 0, bitmap.width, bitmap.height), confThreshold)

    /**
     * Looks at one found face alone: only the square around it, set into the grey input at the size a face
     * usually has in a photo (see FaceCrop). The proposals come back in the pixels of the whole [bitmap].
     */
    fun detectAround(bitmap: Bitmap, face: de.uvsight.core.FoundFace, confThreshold: Double): List<Detection> {
        val s = de.uvsight.core.FaceCrop.source(face, bitmap.width, bitmap.height)
        if (s[2] - s[0] < 8 || s[3] - s[1] < 8) return emptyList()
        return detect(bitmap, de.uvsight.core.FaceCrop.letterbox(face, inputSize), android.graphics.Rect(s[0], s[1], s[2], s[3]), confThreshold)
    }

    /** Runs the model on the part [src] of the bitmap, placed in the square input as [lb] says (image pixel p at p * scale + pad). */
    private fun detect(bitmap: Bitmap, lb: Letterbox, src: android.graphics.Rect, confThreshold: Double): List<Detection> {
        // onto a grey square
        val square = Bitmap.createBitmap(inputSize, inputSize, Bitmap.Config.ARGB_8888)
        Canvas(square).apply {
            drawColor(Color.rgb(114, 114, 114))
            drawBitmap(bitmap, src, RectF((lb.padX + src.left * lb.scale).toFloat(), (lb.padY + src.top * lb.scale).toFloat(), (lb.padX + src.right * lb.scale).toFloat(), (lb.padY + src.bottom * lb.scale).toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        val pixels = IntArray(inputSize * inputSize)
        square.getPixels(pixels, 0, inputSize, 0, 0, inputSize, inputSize)
        square.recycle()
        val inType = input.dataType()
        val inBuf = ByteBuffer.allocateDirect(inputSize * inputSize * 3 * if (inType == org.tensorflow.lite.DataType.FLOAT32) 4 else 1).order(ByteOrder.nativeOrder())
        val q = input.quantizationParams()
        fun putChannel(c: Int) = when (inType) {
            org.tensorflow.lite.DataType.FLOAT32 -> inBuf.putFloat(c / 255f)
            org.tensorflow.lite.DataType.UINT8 -> inBuf.put(c.toByte())
            else -> {                                                // INT8 with quantisation
                val v = if (q.scale > 0f) ((c / 255f) / q.scale + q.zeroPoint).roundToInt() else c - 128
                inBuf.put(v.coerceIn(-128, 127).toByte())
            }
        }
        if (channelsFirst) {
            // one plane per colour: all red values, then green, then blue
            for (shift in intArrayOf(16, 8, 0)) for (p in pixels) putChannel((p shr shift) and 0xFF)
        } else {
            for (p in pixels) { putChannel((p shr 16) and 0xFF); putChannel((p shr 8) and 0xFF); putChannel(p and 0xFF) }
        }
        inBuf.rewind()
        val outShape = output.shape()
        val count = outShape.fold(1) { a, b -> a * b }
        val outType = output.dataType()
        val outBuf = ByteBuffer.allocateDirect(count * if (outType == org.tensorflow.lite.DataType.FLOAT32) 4 else 1).order(ByteOrder.nativeOrder())
        interpreter.run(inBuf, outBuf)
        outBuf.rewind()
        val values = FloatArray(count)
        val oq = output.quantizationParams()
        for (i in 0 until count) values[i] = when (outType) {
            org.tensorflow.lite.DataType.FLOAT32 -> outBuf.getFloat()
            org.tensorflow.lite.DataType.UINT8 -> ((outBuf.get().toInt() and 0xFF) - oq.zeroPoint) * oq.scale
            else -> (outBuf.get().toInt() - oq.zeroPoint) * oq.scale
        }
        YoloPoseDecoder.denormalise(values, outShape, inputSize)
        return YoloPoseDecoder.decode(values, outShape, lb, confThreshold)
    }

    override fun close() { interpreter.close(); delegate?.close() }
}
