package com.pulseshare.app.data.repo

import com.pulseshare.app.data.db.TransferDao
import com.pulseshare.app.data.db.TransferEntity
import kotlinx.coroutines.flow.Flow

class TransferHistoryRepository(private val dao: TransferDao) {
    val allTransfers: Flow<List<TransferEntity>> = dao.observeAll()
    val totalSentBytes: Flow<Long> = dao.observeTotalSentBytes()
    val totalReceivedBytes: Flow<Long> = dao.observeTotalReceivedBytes()

    suspend fun record(entity: TransferEntity) {
        dao.insert(entity)
    }

    suspend fun delete(id: String) {
        dao.deleteById(id)
    }

    suspend fun clearAll() {
        dao.clearAll()
    }
}
