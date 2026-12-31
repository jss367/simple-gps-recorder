package com.jss367.gpsrecorder

import com.jss367.gpsrecorder.PointFilter.Result
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingRulesTest {
    private val point = TrackPoint(0, 1.0, 2.0)

    @Test fun `only certain fixes in time order are saved`() {
        val filter = PointFilter(5, startedRealtime = 0, lastTimeMillis = 1000)
        fun gps(time: Long, accuracy: Float?) = filter.check(time, accuracy, approximate = false, nowRealtime = 0)
        assertEquals(Result.OUT_OF_ORDER, gps(1000, 5f))
        assertEquals(Result.TOO_UNCERTAIN, gps(2000, 51f))
        assertEquals(Result.TOO_UNCERTAIN, gps(2000, null))
        assertEquals(Result.TOO_UNCERTAIN, gps(2000, Float.NaN))
        assertEquals(Result.TOO_UNCERTAIN, gps(2000, -1f))
        assertEquals(Result.SAVE, gps(2000, 50f))
        assertEquals(Result.OUT_OF_ORDER, gps(2000, 5f))
    }

    @Test fun `approximate positions fill in only while gps has nothing usable`() {
        val filter = PointFilter(5, startedRealtime = 0)
        assertEquals(Result.GPS_IS_ENOUGH, filter.check(1, 20f, approximate = true, nowRealtime = 14_999))
        assertEquals(Result.SAVE, filter.check(2, 20f, approximate = true, nowRealtime = 15_000))
        // A GPS fix too poor to save does not hold back the backup.
        assertEquals(Result.TOO_UNCERTAIN, filter.check(3, 90f, approximate = false, nowRealtime = 16_000))
        assertEquals(Result.TOO_UNCERTAIN, filter.check(4, 90f, approximate = true, nowRealtime = 17_000))
        assertEquals(Result.SAVE, filter.check(5, 20f, approximate = true, nowRealtime = 18_000))
        assertEquals(Result.SAVE, filter.check(6, 5f, approximate = false, nowRealtime = 20_000))
        assertEquals(Result.GPS_IS_ENOUGH, filter.check(7, 5f, approximate = true, nowRealtime = 34_999))
    }

    @Test fun `status distinguishes fresh stale and rejected fixes`() {
        val recorder = RecorderState(recording = true, points = 1, lastPoint = point,
            lastAccuracyMeters = 4.4f, satellites = 12, satellitesUsed = 8, satelliteStatusRealtime = 0)
        assertTrue(signalText(recorder, 3000, 5).contains("fix 3 s ago"))
        assertTrue(signalText(recorder, 3000, 5).contains("8 satellites used · 12 heard"))
        assertTrue(signalText(recorder, 45_000, 30).startsWith("Satellite fix"))
        assertTrue(signalText(recorder, 120_000, 5).startsWith("Waiting for a usable fix"))
        assertTrue(signalText(recorder, 120_000, 5).contains("Satellite status stale"))
        assertTrue(signalText(recorder.copy(locationOn = false), 0, 5).startsWith("Location is off"))
        assertTrue(signalText(recorder.copy(rejectedAccuracyMeters = 80f), 3000, 5).startsWith("Position too uncertain"))
    }

    @Test fun `status says when a point is approximate`() {
        val recorder = RecorderState(
            recording = true, lastPoint = point.copy(approximate = true), lastAccuracyMeters = 20f, satellites = 0,
        )
        assertTrue(signalText(recorder, 2000, 5).startsWith("Approximate (Wi-Fi/cell)"))
    }

    @Test fun `durations are readable`() {
        assertEquals("59 s", duration(59_999))
        assertEquals("1 min 05 s", duration(65_000))
        assertEquals("2 h 03 min", duration(2 * 3_600_000 + 3 * 60_000))
    }
}
