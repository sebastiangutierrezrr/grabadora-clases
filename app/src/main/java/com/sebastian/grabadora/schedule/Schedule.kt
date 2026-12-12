package com.sebastian.grabadora.schedule

import com.sebastian.grabadora.data.SchoolClass
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime

/** Everything about time and the timetable. All times are Bogotá time. */
object Schedule {
    val ZONE: ZoneId = ZoneId.of("America/Bogota")

    val DAY_SHORT = listOf("Lun", "Mar", "Mié", "Jue", "Vie", "Sáb", "Dom")
    val DAY_LONG = listOf("lunes", "martes", "miércoles", "jueves", "viernes", "sábado", "domingo")

    fun now(): ZonedDateTime = ZonedDateTime.now(ZONE)

    /** Bit index used in [SchoolClass.daysMask]: Monday = 0 ... Sunday = 6. */
    fun dayIndex(day: DayOfWeek): Int = day.value - 1

    fun hasDay(mask: Int, index: Int): Boolean = mask and (1 shl index) != 0

    fun daysText(mask: Int): String =
        (0..6).filter { hasDay(mask, it) }.joinToString(", ") { DAY_SHORT[it] }

    fun timeText(minute: Int): String = "%d:%02d".format(minute / 60, minute % 60)

    fun rangeText(c: SchoolClass): String = "${timeText(c.startMinute)} – ${timeText(c.endMinute)}"

    /** The class happening at [time], if any. */
    fun currentClass(classes: List<SchoolClass>, time: ZonedDateTime = now()): SchoolClass? {
        val day = dayIndex(time.dayOfWeek)
        val minute = time.hour * 60 + time.minute
        return classes
            .filter { hasDay(it.daysMask, day) && minute >= it.startMinute && minute < it.endMinute }
            .minByOrNull { it.startMinute }
    }

    /** The next class to start after [time] within the coming week, with its start date-time. */
    fun nextClass(classes: List<SchoolClass>, time: ZonedDateTime = now()): Pair<SchoolClass, ZonedDateTime>? {
        val minuteNow = time.hour * 60 + time.minute
        for (offset in 0..7) {
            val date = time.toLocalDate().plusDays(offset.toLong())
            val day = dayIndex(date.dayOfWeek)
            val candidate = classes
                .filter { hasDay(it.daysMask, day) && (offset > 0 || it.startMinute > minuteNow) }
                .minByOrNull { it.startMinute }
            if (candidate != null) {
                val start = date.atStartOfDay(ZONE).plusMinutes(candidate.startMinute.toLong())
                return candidate to start
            }
        }
        return null
    }
}
