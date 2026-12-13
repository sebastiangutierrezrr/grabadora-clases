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

@Dao
interface BookmarkDao {
    @Insert
    suspend fun insert(bookmark: Bookmark): Long

    @Delete
    suspend fun delete(bookmark: Bookmark)

    @Query("SELECT * FROM bookmarks WHERE recordingId = :recordingId ORDER BY offsetMs")
    fun observeFor(recordingId: Long): Flow<List<Bookmark>>

    @Query("SELECT * FROM bookmarks WHERE recordingId = :recordingId ORDER BY offsetMs")
    suspend fun getFor(recordingId: Long): List<Bookmark>

    @Query("DELETE FROM bookmarks WHERE recordingId = :recordingId")
    suspend fun deleteFor(recordingId: Long)

    @Query(
        "SELECT recordingId, SUM(CASE WHEN note IS NULL OR note = '' THEN 1 ELSE 0 END) AS stars, " +
            "SUM(CASE WHEN note IS NULL OR note = '' THEN 0 ELSE 1 END) AS notes " +
            "FROM bookmarks GROUP BY recordingId"
    )
    fun observeCounts(): Flow<List<BookmarkCount>>
}
