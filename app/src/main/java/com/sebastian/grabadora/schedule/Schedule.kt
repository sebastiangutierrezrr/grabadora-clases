package com.sebastian.grabadora.schedule

import android.content.Context
import com.sebastian.grabadora.calendar.CalendarSource
import com.sebastian.grabadora.data.SchoolClass
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime

/** One concrete class session: from the manual timetable or from Google Calendar. */
data class ClassSlot(val name: String, val start: ZonedDateTime, val end: ZonedDateTime)

/** Everything about time and the timetable. All times are Bogotá time. */
object Schedule {
    val ZONE: ZoneId = ZoneId.of("America/Bogota")

    val DAY_SHORT = listOf("Lun", "Mar", "Mié", "Jue", "Vie", "Sáb", "Dom")
    val DAY_LONG = listOf("lunes", "martes", "miércoles", "jueves", "viernes", "sábado", "domingo")
    val MONTH_SHORT = listOf("ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic")

    fun now(): ZonedDateTime = ZonedDateTime.now(ZONE)

    /** Bit index used in [SchoolClass.daysMask]: Monday = 0 ... Sunday = 6. */
    fun dayIndex(day: DayOfWeek): Int = day.value - 1

    fun hasDay(mask: Int, index: Int): Boolean = mask and (1 shl index) != 0

    fun daysText(mask: Int): String =
        (0..6).filter { hasDay(mask, it) }.joinToString(", ") { DAY_SHORT[it] }

    fun timeText(minute: Int): String = "%d:%02d".format(minute / 60, minute % 60)

    fun timeText(t: ZonedDateTime): String = timeText(t.hour * 60 + t.minute)

    fun rangeText(c: SchoolClass): String = "${timeText(c.startMinute)} – ${timeText(c.endMinute)}"

    fun rangeText(s: ClassSlot): String = "${timeText(s.start)} – ${timeText(s.end)}"

    /** e.g. "vie 12 dic 2026, 10:05" */
    fun dateTimeText(t: ZonedDateTime): String =
        "${DAY_SHORT[dayIndex(t.dayOfWeek)].lowercase()} ${t.dayOfMonth} ${MONTH_SHORT[t.monthValue - 1]} ${t.year}, ${timeText(t)}"

    /** Turns the manual weekly timetable into concrete sessions between [from] and [from] + [days]. */
    fun manualSlots(classes: List<SchoolClass>, from: ZonedDateTime, days: Int): List<ClassSlot> {
        val result = mutableListOf<ClassSlot>()
        for (offset in 0..days) {
            val date = from.toLocalDate().plusDays(offset.toLong())
            val midnight = date.atStartOfDay(ZONE)
            for (c in classes) {
                if (hasDay(c.daysMask, dayIndex(date.dayOfWeek))) {
                    result += ClassSlot(
                        c.name,
                        midnight.plusMinutes(c.startMinute.toLong()),
                        midnight.plusMinutes(c.endMinute.toLong()),
                    )
                }
            }
        }
        return result
    }

    /**
     * All class sessions from 7 days ago to 8 days ahead: the manual timetable plus
     * the events of the chosen Google Calendar calendars. Reads the calendar: call off the main thread.
     */
    fun allSlots(context: Context, manual: List<SchoolClass>, calendarIds: Set<Long>, now: ZonedDateTime = now()): List<ClassSlot> {
        val from = now.minusDays(7)
        val to = now.plusDays(8)
        return manualSlots(manual, from, 15) + CalendarSource.events(context, calendarIds, from.toInstant(), to.toInstant())
    }

    /** The class happening at [time], if any. */
    fun currentSlot(slots: List<ClassSlot>, time: ZonedDateTime): ClassSlot? =
        slots.filter { !time.isBefore(it.start) && time.isBefore(it.end) }.minByOrNull { it.start }

    /** The next class to start after [time]. */
    fun nextSlot(slots: List<ClassSlot>, time: ZonedDateTime): ClassSlot? =
        slots.filter { it.start.isAfter(time) }.minByOrNull { it.start }
}
