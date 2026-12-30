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

    @Test fun `status says when points are not being saved`() {
        val recorder = RecorderState(recording = true, points = 1, lastPoint = point, lastAccuracyMeters = 4.4f)
        assertEquals("Last point saved 3 s ago, within 4 m", signalText(recorder, 3000, 5))
        assertEquals("Last point saved 45 s ago, within 4 m", signalText(recorder, 45_000, 30))
        assertEquals(
            "Waiting for a position. Last point saved 2 min 00 s ago. GPS hears 1 satellite and needs at least 4. " +
                "It works best outdoors.",
            signalText(recorder.copy(satellites = 1), 120_000, 5),
        )
        assertTrue(signalText(recorder.copy(locationOn = false), 0, 5).startsWith("Location is off"))
        val waiting = RecorderState(recording = true)
        assertEquals("Waiting for a position. GPS is starting.", signalText(waiting, 0, 5))
        assertTrue(signalText(waiting.copy(rejectedAccuracyMeters = 80f), 0, 5).contains("too uncertain to save (within 80 m)"))
        assertTrue(signalText(waiting.copy(satellites = 6), 0, 5).endsWith("6 satellites and is still working out your position."))
    }

    @Test fun `status says when a point is approximate`() {
        val recorder = RecorderState(
            recording = true, lastPoint = point.copy(approximate = true), lastAccuracyMeters = 20f, satellites = 0,
        )
        assertEquals(
            "Last point saved 2 s ago, within 20 m. It's approximate, from Wi-Fi and cell towers. " +
                "GPS hears 0 satellites and needs at least 4. It works best outdoors.",
            signalText(recorder, 2000, 5),
        )
    }

    @Test fun `durations are readable`() {
        assertEquals("59 s", duration(59_999))
        assertEquals("1 min 05 s", duration(65_000))
        assertEquals("2 h 03 min", duration(2 * 3_600_000 + 3 * 60_000))
    }
}
