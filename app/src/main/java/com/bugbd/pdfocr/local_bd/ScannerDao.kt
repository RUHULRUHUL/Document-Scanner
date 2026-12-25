package com.bugbd.pdfocr.local_bd

import androidx.lifecycle.LiveData
import androidx.room.*
import com.bugbd.pdfocr.model.Folder
import com.bugbd.pdfocr.model.ScanFile
import com.bugbd.pdfocr.model.ScanHistory

@Dao
interface ScannerDao {
    //scan file
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertScanFile(scanFile: ScanFile): Long

    @Query("SELECT * FROM ScanFile WHERE id = :id")
    suspend fun scanFile(id: Int): ScanFile?

    @Update
    suspend fun updateScanFile(scanFile: ScanFile)

    @Delete
    suspend fun deleteFile(scanFile: ScanFile)

    @Query("SELECT * FROM ScanFile")
    suspend fun allScanFiles(): List<ScanFile>

    @Query("SELECT * FROM ScanFile WHERE deletedAt = 0 ORDER BY time DESC")
    fun getScanFileList(): LiveData<List<ScanFile>>

    @Query("SELECT * FROM ScanFile WHERE deletedAt > 0 ORDER BY deletedAt DESC")
    fun getTrash(): LiveData<List<ScanFile>>

    @Query("SELECT * FROM ScanFile WHERE textContent IS NULL AND deletedAt = 0 ORDER BY time DESC")
    suspend fun filesWithoutText(): List<ScanFile>

    // Only this column, so reading in the background never undoes another change.
    @Query("UPDATE ScanFile SET textContent = :text WHERE id = :id")
    suspend fun setText(id: Int, text: String)

    @Query("UPDATE ScanFile SET openedAt = :time WHERE id = :id")
    suspend fun setOpened(id: Int, time: Long)

    @Query("SELECT * FROM Folder ORDER BY name COLLATE NOCASE")
    fun getFolders(): LiveData<List<Folder>>

    @Query("SELECT * FROM Folder ORDER BY name COLLATE NOCASE")
    suspend fun allFolders(): List<Folder>

    @Insert
    suspend fun insertFolder(folder: Folder): Long

    @Update
    suspend fun updateFolder(folder: Folder)

    @Delete
    suspend fun deleteFolder(folder: Folder)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertScanHistory(history: ScanHistory)

    @Delete
    suspend fun deleteScanHistory(history: ScanHistory)

    @Query("select * from ScanHistory order by id desc")
    fun getAllScanHistory(): LiveData<List<ScanHistory>>
}