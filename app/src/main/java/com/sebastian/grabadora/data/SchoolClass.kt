package com.sebastian.grabadora.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * One entry of the weekly timetable.
 *
 * @param daysMask which days the class happens: bit 0 = Monday ... bit 6 = Sunday.
 * @param startMinute minutes since midnight (e.g. 10:30 -> 630), Bogotá time.
 * @param endMinute minutes since midnight, must be greater than [startMinute].
 */
@Entity(tableName = "classes")
data class SchoolClass(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val daysMask: Int,
    val startMinute: Int,
    val endMinute: Int,
)
