package com.sebastian.grabadora.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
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

    @Query("SELECT * FROM recordings")
    suspend fun all(): List<Recording>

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

@Dao
interface TranscriptDao {
    @Query("SELECT * FROM transcript_chunks WHERE recordingId = :recordingId ORDER BY idx")
    suspend fun chunks(recordingId: Long): List<TranscriptChunk>

    @Query("SELECT * FROM transcript_chunks WHERE recordingId = :recordingId ORDER BY idx")
    fun observeChunks(recordingId: Long): Flow<List<TranscriptChunk>>

    @Insert
    suspend fun insertChunks(chunks: List<TranscriptChunk>)

    @Query("SELECT * FROM transcript_segments WHERE recordingId = :recordingId ORDER BY startMs")
    suspend fun segments(recordingId: Long): List<TranscriptSegment>

    @Query("SELECT * FROM transcript_segments WHERE recordingId = :recordingId ORDER BY startMs")
    fun observeSegments(recordingId: Long): Flow<List<TranscriptSegment>>

    @Insert
    suspend fun insertSegments(segments: List<TranscriptSegment>)

    @Query("UPDATE transcript_chunks SET done = 1 WHERE id = :chunkId")
    suspend fun markChunkDone(chunkId: Long)

    @Query("DELETE FROM transcript_segments WHERE recordingId = :recordingId AND chunkIdx = :chunkIdx")
    suspend fun deleteSegmentsOfChunk(recordingId: Long, chunkIdx: Int)

    /** Saves a finished part atomically: its segments + "done", or nothing. */
    @Transaction
    suspend fun saveChunkResult(chunk: TranscriptChunk, segments: List<TranscriptSegment>) {
        deleteSegmentsOfChunk(chunk.recordingId, chunk.idx)
        insertSegments(segments)
        markChunkDone(chunk.id)
    }

    @Query("DELETE FROM transcript_chunks WHERE recordingId = :recordingId")
    suspend fun deleteChunks(recordingId: Long)

    @Query("DELETE FROM transcript_segments WHERE recordingId = :recordingId")
    suspend fun deleteSegments(recordingId: Long)

    /** Done parts / all parts, per recording (for "Transcribiendo 3/9"). */
    @Query("SELECT recordingId, SUM(done) AS done, COUNT(*) AS total FROM transcript_chunks GROUP BY recordingId")
    fun observeProgress(): Flow<List<ChunkProgress>>
}

data class ChunkProgress(val recordingId: Long, val done: Int, val total: Int)

@Dao
interface ClassSettingsDao {
    @Query("SELECT * FROM class_settings")
    fun observeAll(): Flow<List<ClassSettings>>

    @Query("SELECT * FROM class_settings WHERE className = :className")
    suspend fun get(className: String): ClassSettings?

    @Upsert
    suspend fun upsert(settings: ClassSettings)
}
