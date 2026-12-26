package com.sf12.amp

import java.time.DayOfWeek
import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncSchedulerTest {
    private val sydney = ZoneId.of("Australia/Sydney")

    @Test
    fun scheduleTargetsNextWednesdayAtEightLocalTime() {
        val now = ZonedDateTime.of(2026, 12, 26, 14, 0, 0, 0, sydney)
        val target = now.plus(Duration.ofMillis(SyncScheduler.nextWednesdayDelayMillis(now)))

        assertEquals(DayOfWeek.WEDNESDAY, target.dayOfWeek)
        assertEquals(8, target.hour)
        assertEquals(0, target.minute)
        assertTrue(target.isAfter(now))
    }

    @Test
    fun wednesdayAfterEightSchedulesTheFollowingWeek() {
        val now = ZonedDateTime.of(2026, 12, 30, 9, 0, 0, 0, sydney)
        val target = now.plus(Duration.ofMillis(SyncScheduler.nextWednesdayDelayMillis(now)))

        assertEquals(2027, target.year)
        assertEquals(1, target.monthValue)
        assertEquals(6, target.dayOfMonth)
        assertEquals(8, target.hour)
    }
}
