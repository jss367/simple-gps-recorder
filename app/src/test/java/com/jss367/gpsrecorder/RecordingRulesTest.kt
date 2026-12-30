package com.jss367.gpsrecorder

import com.jss367.gpsrecorder.PointFilter.Result
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingRulesTest {
    private val point = TrackPoint(0, 1.0, 2.0)

    @Test fun `only certain fixes in time order are saved`() {
        val filter = PointFilter(lastTimeMillis = 1000)
        assertEquals(Result.OUT_OF_ORDER, filter.check(1000, 5f))
        assertEquals(Result.TOO_UNCERTAIN, filter.check(2000, 51f))
        assertEquals(Result.TOO_UNCERTAIN, filter.check(2000, null))
        assertEquals(Result.SAVE, filter.check(2000, 50f))
        assertEquals(Result.OUT_OF_ORDER, filter.check(2000, 5f))
    }

    @Test fun `status says when points are not being saved`() {
        val recorder = RecorderState(recording = true, points = 1, lastPoint = point, lastAccuracyMeters = 4.4f)
        assertEquals("Last point saved 3 s ago, within 4 m", signalText(recorder, 3000, 5))
        assertEquals("No GPS signal. Last point saved 2 min 00 s ago.", signalText(recorder, 120_000, 5))
        assertEquals("Last point saved 45 s ago, within 4 m", signalText(recorder, 45_000, 30))
        assertTrue(signalText(recorder.copy(locationOn = false), 0, 5).startsWith("Location is off"))
        assertTrue(signalText(recorder.copy(rejectedAccuracyMeters = 80f), 0, 5).contains("too weak (within 80 m)"))
        assertTrue(signalText(RecorderState(recording = true), 0, 5).startsWith("Waiting"))
    }

    @Test fun `durations are readable`() {
        assertEquals("59 s", duration(59_999))
        assertEquals("1 min 05 s", duration(65_000))
        assertEquals("2 h 03 min", duration(2 * 3_600_000 + 3 * 60_000))
    }
}
