package app.shelflife.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface InventoryDao {
    /** Soonest best-by first; items without a date go last. */
    @Query("SELECT * FROM inventory_items ORDER BY bestBy IS NULL, bestBy, name COLLATE NOCASE")
    fun observeAll(): Flow<List<InventoryItem>>

    @Query("SELECT * FROM inventory_items ORDER BY bestBy IS NULL, bestBy, name COLLATE NOCASE")
    suspend fun getAll(): List<InventoryItem>

    @Query("SELECT * FROM inventory_items WHERE id = :id")
    suspend fun get(id: Long): InventoryItem?

    @Upsert
    suspend fun upsert(item: InventoryItem): Long

    @Insert
    suspend fun insertAll(items: List<InventoryItem>)

    @Delete
    suspend fun delete(item: InventoryItem)
}
