package com.sebastian.grabadora

import com.sebastian.grabadora.data.SchoolClass
import com.sebastian.grabadora.recording.FileNaming
import com.sebastian.grabadora.schedule.Schedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.time.ZonedDateTime

class ScheduleTest {
    // Monday 10:00–12:00 and Wednesday 10:00–12:00
    private val social = SchoolClass(1, "Psicología Social", daysMask = 0b101, startMinute = 600, endMinute = 720)

    private fun at(day: Int, h: Int, m: Int) = ZonedDateTime.of(2026, 12, day, h, m, 0, 0, Schedule.ZONE)

    @Test fun currentAndNextClass() {
        // 2026-12-14 is a Monday
        val monday1030 = at(14, 10, 30)
        val slots = Schedule.manualSlots(listOf(social), monday1030.minusDays(7), 15)
        assertEquals("Psicología Social", Schedule.currentSlot(slots, monday1030)?.name)
        assertNull(Schedule.currentSlot(slots, at(14, 12, 0))) // end is exclusive
        assertEquals(at(16, 10, 0), Schedule.nextSlot(slots, at(14, 12, 0))?.start) // Wednesday
    }

    @Test fun fileName() {
        val f = FileNaming.newFile(File("/nonexistent"), "Psico: Social/2", at(14, 9, 5))
        assertEquals("2026-12-14_0905_Psico Social2.m4a", f.name)
    }
}
