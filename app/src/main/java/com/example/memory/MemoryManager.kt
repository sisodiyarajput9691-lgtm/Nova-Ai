package com.example.memory

import com.example.data.local.MemoryCategory
import com.example.data.local.MemoryDao
import com.example.data.local.MemoryEntity
import kotlinx.coroutines.flow.Flow

class MemoryManager(private val memoryDao: MemoryDao) {

    val memoriesFlow: Flow<List<MemoryEntity>> = memoryDao.observeAll()

    suspend fun getApprovedForPrompt(consentEnabled: Boolean): List<MemoryEntity> {
        if (!consentEnabled) return emptyList()
        return memoryDao.getApprovedMemories()
    }

    suspend fun saveMemory(
        category: MemoryCategory,
        title: String,
        content: String
    ): Long {
        return memoryDao.insert(
            MemoryEntity(
                category = category.name,
                title = title.trim().ifBlank { category.label },
                content = content.trim(),
                userApproved = true,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun updateMemory(memory: MemoryEntity) {
        memoryDao.update(memory.copy(updatedAt = System.currentTimeMillis()))
    }

    suspend fun deleteMemory(id: Long) {
        memoryDao.deleteById(id)
    }

    suspend fun clearAllMemories() {
        memoryDao.clearAll()
    }
}
