package com.pulseshare.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface TransferDao {
    @Query("SELECT * FROM transfers ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<TransferEntity>>

    @Query("SELECT * FROM transfers WHERE direction = :direction ORDER BY timestamp DESC")
    fun observeByDirection(direction: String): Flow<List<TransferEntity>>

    @Query("SELECT COALESCE(SUM(fileSize), 0) FROM transfers WHERE direction = 'SENT' AND status = 'COMPLETED'")
    fun observeTotalSentBytes(): Flow<Long>

    @Query("SELECT COALESCE(SUM(fileSize), 0) FROM transfers WHERE direction = 'RECEIVED' AND status = 'COMPLETED'")
    fun observeTotalReceivedBytes(): Flow<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: TransferEntity)

    @Query("DELETE FROM transfers WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM transfers")
    suspend fun clearAll()
}
