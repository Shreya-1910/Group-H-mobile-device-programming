
package com.mdpgroup08.scpd.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        CheckInRecord::class,
        PendingAppealRecord::class,
        LocalPointsRecord::class
    ],
    version = 6,
    exportSchema = false
)
@TypeConverters(CheckInConverters::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun checkInDao(): CheckInDao

    abstract fun pendingAppealDao(): PendingAppealDao

    abstract fun localR5PointsDao(): LocalR5PointsDao

    companion object {

        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase {

            return instance ?: synchronized(this) {

                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "scpd.db"
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6
                    )
                    .build()
                    .also { instance = it }
            }
        }

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE check_in_records ADD COLUMN clubId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE check_in_records ADD COLUMN studentName TEXT NOT NULL DEFAULT 'Student'")
                db.execSQL("ALTER TABLE check_in_records ADD COLUMN deviceId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE check_in_records ADD COLUMN eventTitle TEXT NOT NULL DEFAULT 'Event'")
                db.execSQL("ALTER TABLE check_in_records ADD COLUMN sixDigits TEXT")
                db.execSQL("ALTER TABLE check_in_records ADD COLUMN qrSignature TEXT")
                db.execSQL("ALTER TABLE check_in_records ADD COLUMN onlineAtScan INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE check_in_records ADD COLUMN submittedAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE check_in_records ADD COLUMN keyId TEXT")
                db.execSQL("ALTER TABLE check_in_records ADD COLUMN uploadedAt INTEGER")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE check_in_records ADD COLUMN sessionExpiredOver30Days INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS pending_appeals (id TEXT NOT NULL, studentId TEXT NOT NULL, targetType TEXT NOT NULL, targetId TEXT NOT NULL, note TEXT NOT NULL, createdAt INTEGER NOT NULL, PRIMARY KEY(id))"
                )
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_points_entries (
                        id TEXT NOT NULL,
                        studentId TEXT NOT NULL,
                        eventId TEXT NOT NULL,
                        eventTitle TEXT NOT NULL,
                        category TEXT NOT NULL,
                        points INTEGER NOT NULL,
                        status TEXT NOT NULL,
                        reason TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        PRIMARY KEY(id)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_local_points_entries_studentId ON local_points_entries(studentId)"
                )

                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_local_points_entries_eventId ON local_points_entries(eventId)"
                )

            }
        }

        // Older app builds could create synthetic local point entries. They are not
        // authoritative; discard them when moving to the Firestore-backed ledger.
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DELETE FROM local_points_entries")
            }
        }
    }
}

