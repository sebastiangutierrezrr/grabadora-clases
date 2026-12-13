package com.sebastian.grabadora.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [
        SchoolClass::class, Recording::class, Bookmark::class,
        TranscriptChunk::class, TranscriptSegment::class, ClassSettings::class,
    ],
    version = 4, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun classDao(): ClassDao
    abstract fun recordingDao(): RecordingDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun transcriptDao(): TranscriptDao
    abstract fun classSettingsDao(): ClassSettingsDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "grabadora.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build()

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE recordings ADD COLUMN uploadSessionUrl TEXT")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `bookmarks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`recordingId` INTEGER NOT NULL, `offsetMs` INTEGER NOT NULL, `note` TEXT, `createdAt` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bookmarks_recordingId` ON `bookmarks` (`recordingId`)")
            }
        }

        /** v2: transcription. */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE recordings ADD COLUMN `transcriptStatus` TEXT NOT NULL DEFAULT 'NONE'")
                db.execSQL("ALTER TABLE recordings ADD COLUMN `transcriptError` TEXT")
                db.execSQL("ALTER TABLE recordings ADD COLUMN `transcriptWaitUntil` INTEGER")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `transcript_chunks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`recordingId` INTEGER NOT NULL, `idx` INTEGER NOT NULL, `startMs` INTEGER NOT NULL, " +
                        "`endMs` INTEGER NOT NULL, `done` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_transcript_chunks_recordingId` ON `transcript_chunks` (`recordingId`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `transcript_segments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`recordingId` INTEGER NOT NULL, `chunkIdx` INTEGER NOT NULL, `startMs` INTEGER NOT NULL, " +
                        "`endMs` INTEGER NOT NULL, `text` TEXT NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_transcript_segments_recordingId` ON `transcript_segments` (`recordingId`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `class_settings` (`className` TEXT NOT NULL, " +
                        "`keyTerms` TEXT NOT NULL DEFAULT '', `autoTranscribe` INTEGER NOT NULL DEFAULT 1, " +
                        "PRIMARY KEY(`className`))"
                )
            }
        }
    }
}
