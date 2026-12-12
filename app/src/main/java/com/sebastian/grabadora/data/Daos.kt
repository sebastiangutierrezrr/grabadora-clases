package com.sebastian.grabadora.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ClassDao {
    @Query("SELECT * FROM classes ORDER BY startMinute, name")
    fun observeAll(): Flow<List<SchoolClass>>

    @Query("SELECT * FROM classes")
    suspend fun getAll(): List<SchoolClass>

    @Upsert
    suspend fun upsert(schoolClass: SchoolClass): Long

    @Delete
    suspend fun delete(schoolClass: SchoolClass)
}

@Dao
interface RecordingDao {
    @Query("SELECT * FROM recordings ORDER BY startedAt DESC")
    fun observeAll(): Flow<List<Recording>>

    @Query("SELECT * FROM recordings WHERE id = :id")
    suspend fun get(id: Long): Recording?

    @Insert
    suspend fun insert(recording: Recording): Long

    @Update
    suspend fun update(recording: Recording)

    @Delete
    suspend fun delete(recording: Recording)

    @Query("SELECT * FROM recordings WHERE status IN (:statuses)")
    suspend fun withStatus(vararg statuses: RecordingStatus): List<Recording>

    @Query("UPDATE recordings SET status = :to WHERE status = :from")
    suspend fun markStatus(from: RecordingStatus, to: RecordingStatus)
}
