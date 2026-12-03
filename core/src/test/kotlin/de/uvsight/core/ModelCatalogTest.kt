package de.uvsight.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModelCatalogTest {
    /** As the trainer's release.py writes it (training/test_release.py checks that side). */
    private val text = """{
 "format": 1, "published": 1796300000.5, "release": "models-20261203-101500",
 "models": [
  {"category": "strong", "file": "nocked-model-strong-20261203-101500.zip", "url": "https://github.com/NoDiskNoFun/nocked-models/releases/download/models-20261203-101500/nocked-model-strong-20261203-101500.zip",
   "size": 176000000, "sha256": "ab12", "trained": 1796299000.25, "run": "release-20261203-090000-strong", "model": {"size": "m", "imgsz": 800, "precision": "fp32"},
   "train_photos": 124, "val_photos": 26, "face": true,
   "eval": {"arrows": 151, "found": 138, "false_alarms": 6, "recall": 0.914, "mm_error_median": 2.5, "ring_accuracy": 0.899, "face_photos": 26, "face_found": 26, "face_center_mm_median": 3.5, "face_ring_accuracy": 0.868}},
  {"category": "fast", "file": "nocked-model-fast-20261201-080000.zip", "url": "https://github.com/NoDiskNoFun/nocked-models/releases/download/models-20261201-080000/nocked-model-fast-20261201-080000.zip",
   "size": 6100000, "sha256": "cd34", "trained": 1796100000.0, "model": {"size": "n", "imgsz": 640, "precision": "int8"}, "eval": {"arrows": 151, "found": 120}, "some_future_field": 7},
  {"category": "turbo", "file": "x.zip", "url": "https://github.com/NoDiskNoFun/nocked-models/releases/download/t/x.zip"},
  {"category": "medium", "file": "evil.zip", "url": "http://example.com/evil.zip", "trained": 1796299000.0}
 ]}"""

    @Test fun readsTheListInTheOrderOfTheCategories() {
        val c = ModelCatalog.parse(text)
        // fast before strong whatever the file's order; the unknown category and the address outside GitHub are dropped
        assertEquals(listOf("fast", "strong"), c.models.map { it.category })
        val s = c.of("strong")!!
        assertEquals(176_000_000L, s.size); assertEquals("ab12", s.sha256); assertEquals(1_796_299_000_250L, s.trainedMs)
        assertEquals(800, s.model!!.imgsz); assertEquals(138, s.eval!!.found); assertEquals(0.899, s.eval!!.ringAccuracy!!, 1e-9); assertEquals(26, s.eval!!.faceFound)
        assertTrue(s.url.endsWith(s.file))
        assertNull(c.of("medium")); assertNull(c.of(null))
    }

    @Test fun anUpdateIsTheSameCategoryTrainedLater() {
        val c = ModelCatalog.parse(text)
        val strong = c.of("strong")!!
        assertEquals(strong, c.updateFor("strong", strong.trainedMs!! - 86_400_000))    // installed a day older
        assertNull(c.updateFor("strong", strong.trainedMs))                              // the same model
        assertNull(c.updateFor("strong", strong.trainedMs!! + 500))                      // rounding of the time is no update
        assertNull(c.updateFor("strong", strong.trainedMs!! + 86_400_000))               // installed is newer than the list
        assertNull(c.updateFor("medium", 0))                                             // nothing published for that category
        assertNull(c.updateFor(null, 0))                                                 // imported from a file: no category, no update
        assertEquals(c.of("fast"), c.updateFor("fast", null))                            // category known, training time not: offer it
    }

    @Test fun oneAccuracyForBothModels() {
        val c = ModelCatalog.parse(text)
        // arrows: (138 found x 89.9 % right ring - 6 false alarms) / 151 = 78.2 %; face: 86.8 % keep their ring; together 82.5 %
        assertEquals(82, c.of("strong")!!.accuracy)
        assertEquals(79, c.of("fast")!!.accuracy)         // only arrows found, without ring figures (an older list): 120 of 151
        // the published release of 3 Dec 2026: fast finds more but raises more false alarms and places the face worse
        val fast = ModelAccuracy.percent(420, 370, 37, 0.919, 72, 72, 0.784)
        val medium = ModelAccuracy.percent(420, 337, 25, 0.929, 72, 72, 0.906)
        val strong = ModelAccuracy.percent(420, 386, 22, 0.917, 72, 72, 0.869)
        assertEquals(listOf(75, 80, 83), listOf(fast, medium, strong))
        assertEquals(75, ModelAccuracy.percent(null, null, null, null, 4, 3, null))     // face only, without ring figure: 3 of 4
        assertEquals(0, ModelAccuracy.percent(10, 1, 5, 1.0, null, null, null))         // more false alarms than finds: not below 0
        assertNull(ModelAccuracy.percent(0, null, null, null, 0, null, null))
    }

    @Test fun aListOfANewerFormatOffersNothing() {
        assertTrue(ModelCatalog.parse(text.replace("\"format\": 1", "\"format\": 2")).models.isEmpty())
        assertTrue(ModelCatalog.parse("{}").models.isEmpty())
    }
}
