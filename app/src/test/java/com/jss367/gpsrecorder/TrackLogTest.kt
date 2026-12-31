package com.jss367.gpsrecorder

import java.io.File
import java.io.IOException
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TrackLogTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var log: TrackLog

    private val first = TrackPoint(1_767_000_000_000, 32.7157, -117.1611, 12.5)
    private val second = TrackPoint(1_767_000_005_250, 32.71575, -117.16115)
    private val third = TrackPoint(1_767_000_600_000, 0.00001, -0.00002)

    @Before fun setUp() {
        log = TrackLog(File(folder.root, "one.track"))
    }

    private fun gpx(): String = StringBuilder().also { writeGpx(log.segments(), "A <b> & c", it) }.toString()

    @Test fun `points come back in their segments`() {
        log.startSegment()
        log.append(first)
        log.append(second)
        log.startSegment()
        log.startSegment()
        log.append(third)
        assertEquals(listOf(listOf(first, second), listOf(third)), log.segments())
    }

    @Test fun `a record cut off by a crash is ignored and later points survive`() {
        log.startSegment()
        log.append(first)
        // Truncated inside the longitude: still a valid number, but the wrong place.
        log.file.appendText("1767000005250,32.71575,-117")
        assertEquals(listOf(listOf(first)), log.segments())
        log.startSegment()
        log.append(third)
        assertEquals(listOf(listOf(first), listOf(third)), log.segments())
    }

    @Test fun `a resumed track starts a new segment`() {
        log.append(first)
        TrackLog(log.file).append(second)
        assertEquals(listOf(listOf(first), listOf(second)), log.segments())
    }

    @Test fun `a failed write leaves a gap instead of joining the points around it`() {
        log.append(first)
        log.file.setReadOnly()
        assertThrows(IOException::class.java) { log.append(second) }
        log.file.setWritable(true)
        log.append(third)
        assertEquals(listOf(listOf(first), listOf(third)), log.segments())
    }

    @Test fun `summary reports the longest gap across segments`() {
        assertNull(log.summary())
        log.startSegment()
        assertNull(log.summary())
        log.append(first)
        log.append(second)
        log.startSegment()
        log.append(third)
        assertEquals(TrackSummary(first.timeMillis, third.timeMillis, 3, 594_750, interruptedGapMillis = 594_750), log.summary())
    }

    @Test fun `approximate points are marked and older tracks still open`() {
        log.startSegment()
        log.file.appendText("${first.timeMillis},${first.latitude},${first.longitude},12.5;\n")
        val approximate = second.copy(approximate = true)
        log.append(approximate)
        assertEquals(listOf(listOf(first), listOf(approximate)), log.segments())
        assertEquals(1, log.summary()?.approximatePoints)
        assertEquals(1, Regex("<src>Wi-Fi and cell towers</src></trkpt>").findAll(gpx()).count())
    }

    @Test fun `reported accuracy survives storage and namespaced GPX export`() {
        log.append(first)
        log.append(second.copy(horizontalAccuracyMeters = 3.25f))
        log.startSegment()
        log.append(third.copy(approximate = true, horizontalAccuracyMeters = 20f))
        val summary = requireNotNull(log.summary())
        assertEquals(2, summary.accuracySamples)
        assertEquals(11.625f, summary.medianAccuracyMeters)
        assertEquals(20f, summary.p95AccuracyMeters)
        assertEquals(2, summary.accuracyBins.count { it != null })
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val document = factory.newDocumentBuilder().parse(gpx().byteInputStream())
        val estimates = document.getElementsByTagNameNS(ACCURACY_NAMESPACE, "horizontalAccuracyMeters")
        assertEquals(2, estimates.length)
        assertEquals("3.25", estimates.item(0).textContent)
        assertEquals("20.0", estimates.item(1).textContent)
        assertTrue(gpx().contains("<src>Wi-Fi and cell towers</src><extensions>"))
    }

    @Test fun `gpx is well formed and does not depend on the phone's language`() {
        val previous = Locale.getDefault()
        Locale.setDefault(Locale.GERMANY)
        try {
            log.startSegment()
            log.append(first)
            log.append(second)
            log.startSegment()
            log.append(third)
            val text = gpx()
            val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(text.byteInputStream())
            assertEquals(2, document.getElementsByTagName("trkseg").length)
            assertEquals("A <b> & c", document.getElementsByTagName("name").item(0).textContent)
            assertTrue(text.contains("<trkpt lat=\"32.7157000\" lon=\"-117.1611000\"><ele>12.5</ele>"))
            assertTrue(text.contains("lat=\"0.0000100\" lon=\"-0.0000200\""))
            assertTrue(text.contains("<time>2025-12-29T09:20:05.250Z</time>"))
        } finally {
            Locale.setDefault(previous)
        }
    }
}
