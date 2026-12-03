package de.uvsight.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

/**
 * The one number shown for the detection models without expert settings: how much of the scoring comes out right,
 * for both models averaged (one of them alone when the other was not measured). Percent, rounded; null when
 * neither was measured.
 *
 * - Arrow detector: the arrows it finds and that get the right ring, less its false alarms (each one is a mark the
 *   archer has to delete), as a share of all arrows. Counting only the arrows found would favour a model that
 *   proposes freely and marks many spots without an arrow.
 * - Face finder: the share of arrows that keep their ring with the face it found. Counting only the faces found
 *   would hide a face placed a centimetre off, which changes the ring of every fifth arrow.
 *
 * Older lists without the ring figures fall back to the share found.
 */
object ModelAccuracy {
    fun percent(arrows: Int?, found: Int?, falseAlarms: Int?, ringAccuracy: Double?,
                facePhotos: Int?, faceFound: Int?, faceRingAccuracy: Double?): Int? {
        val arrowPart = if (arrows != null && arrows > 0 && found != null)
            ((found * (ringAccuracy ?: 1.0) - (falseAlarms ?: 0)) / arrows).coerceIn(0.0, 1.0) else null
        val facePart = if (facePhotos == null || facePhotos <= 0) null
            else faceRingAccuracy ?: faceFound?.let { it.toDouble() / facePhotos }
        val parts = listOfNotNull(arrowPart, facePart)
        return if (parts.isEmpty()) null else (parts.average() * 100).roundToInt()
    }
}

/** What the trainer set for a published model: size n / s / m, the input size in pixels, int8 or fp32. */
@Serializable
data class CatalogSettings(val size: String? = null, val imgsz: Int? = null, val precision: String? = null)

/** What the trainer measured for a published model on its validation photos; every number may be missing. */
@Serializable
data class CatalogEval(
    val arrows: Int? = null, val found: Int? = null, @SerialName("false_alarms") val falseAlarms: Int? = null, val recall: Double? = null,
    @SerialName("mm_error_median") val mmErrorMedian: Double? = null, @SerialName("ring_accuracy") val ringAccuracy: Double? = null,
    @SerialName("face_photos") val facePhotos: Int? = null, @SerialName("face_found") val faceFound: Int? = null,
    @SerialName("face_center_mm_median") val faceCenterMm: Double? = null, @SerialName("face_ring_accuracy") val faceRingAccuracy: Double? = null,
)

/** One model offered for download: its category, where the ZIP is, how large, its checksum, when it was trained. */
@Serializable
data class CatalogModel(
    val category: String, val file: String, val url: String, val size: Long = 0, val sha256: String = "",
    val trained: Double? = null,                     // seconds since 1970, as the trainer writes it into model.json
    val run: String? = null, val model: CatalogSettings? = null,
    @SerialName("train_photos") val trainPhotos: Int? = null, @SerialName("val_photos") val valPhotos: Int? = null,
    val face: Boolean = true, val eval: CatalogEval? = null,
) {
    val trainedMs: Long? get() = trained?.let { (it * 1000).toLong() }
    /** See [ModelAccuracy]. */
    val accuracy: Int? get() = eval?.let { ModelAccuracy.percent(it.arrows, it.found, it.falseAlarms, it.ringAccuracy, it.facePhotos, it.faceFound, it.faceRingAccuracy) }
}

/**
 * The list of models the app can download (models.json of the newest release of the model repository, written
 * by the trainer's "Train for release"). One model per category: fast, medium, strong.
 */
@Serializable
data class ModelCatalog(val format: Int = 1, val published: Double? = null, val release: String? = null, val models: List<CatalogModel> = emptyList()) {
    companion object {
        const val URL = "https://github.com/NoDiskNoFun/nocked-models/releases/latest/download/models.json"
        /** The categories in the order they are shown: from small and quick to exact and slow. */
        val CATEGORIES = listOf("fast", "medium", "strong")
        /** The newest list format this app understands. */
        const val FORMAT = 1
        private val json = Json { ignoreUnknownKeys = true }

        /**
         * Reads models.json. Entries the app cannot use are dropped: an unknown category, or a download address
         * that is not a plain HTTPS address on GitHub (the list is the only thing that tells the app where to
         * download from, so it is not followed anywhere else). A list of a newer format than the app knows gives
         * an empty catalog rather than half-understood entries.
         */
        fun parse(text: String): ModelCatalog {
            val c = json.decodeFromString(serializer(), text)
            if (c.format > FORMAT) return c.copy(models = emptyList())
            val usable = c.models.filter { it.category in CATEGORIES && it.url.startsWith("https://github.com/") && it.file.isNotBlank() }
            return c.copy(models = CATEGORIES.mapNotNull { cat -> usable.firstOrNull { it.category == cat } })
        }
    }

    fun of(category: String?): CatalogModel? = models.firstOrNull { it.category == category }

    /**
     * The newer model for the installed one: the same category, trained later. Null when the installed model is
     * up to date, did not come from the list (no category: imported from a file), or its category is gone.
     */
    fun updateFor(category: String?, trainedMs: Long?): CatalogModel? {
        val m = of(category) ?: return null
        val theirs = m.trainedMs ?: return null
        return if (trainedMs == null || theirs > trainedMs + 1000) m else null
    }
}
