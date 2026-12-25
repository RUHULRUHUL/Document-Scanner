package com.bugbd.pdfocr.local_bd

import androidx.lifecycle.LiveData
import androidx.room.*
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

    @Query("SELECT * FROM ScanFile order by time desc")
    fun getScanFileList(): LiveData<List<ScanFile>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertScanHistory(history: ScanHistory)

    @Query("select * from ScanHistory order by id desc")
    fun getAllScanHistory(): LiveData<List<ScanHistory>>
}