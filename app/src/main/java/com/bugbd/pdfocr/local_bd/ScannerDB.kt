package com.bugbd.pdfocr.local_bd

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.bugbd.pdfocr.model.Folder
import com.bugbd.pdfocr.helper.WifiNetwork
import com.bugbd.pdfocr.model.ScanFile
import com.bugbd.pdfocr.model.ScanHistory
import com.bugbd.pdfocr.model.ScanModel

@Database(
    entities = [
        ScanModel::class,
        ScanFile::class,
    WifiNetwork::class,
        ScanHistory::class,
        Folder::class
    ],
    version = 2,
    exportSchema = true
)
abstract class ScannerDB : RoomDatabase() {

    abstract fun scannerDao(): ScannerDao

    companion object {
        /** Adds the document library. Existing rows keep everything and start at the top, unlocked. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf(
                    "folderId INTEGER NOT NULL DEFAULT 0", "tags TEXT NOT NULL DEFAULT ''",
                    "favorite INTEGER NOT NULL DEFAULT 0", "locked INTEGER NOT NULL DEFAULT 0",
                    "deletedAt INTEGER NOT NULL DEFAULT 0", "openedAt INTEGER NOT NULL DEFAULT 0",
                    "textContent TEXT"
                ).forEach { db.execSQL("ALTER TABLE ScanFile ADD COLUMN $it") }
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `Folder` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, `parentId` INTEGER NOT NULL, `locked` INTEGER NOT NULL)"
                )
            }
        }

        @Volatile
        var instance: ScannerDB? = null

        fun getInstance(context: Context): ScannerDB {
            if (instance == null) {
                synchronized(this) {
                    instance = Room.databaseBuilder(
                        context,
                        ScannerDB::class.java,
                        "com.bugbd.pdfocr-room"
                    )
                        .addMigrations(MIGRATION_1_2)
                        // No destructive fallback: a schema change must ship with a Migration,
                        // otherwise an update would erase the user's document list.
                        .build()
                }
            }

            return instance!!
        }
    }


}