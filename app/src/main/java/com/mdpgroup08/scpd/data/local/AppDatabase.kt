package com.mdpgroup08.scpd.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [CheckInRecord::class],
    version = 2,
    exportSchema = false
)
@TypeConverters(CheckInConverters::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun checkInDao(): CheckInDao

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
                    .addMigrations(MIGRATION_1_2)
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
    }
}
