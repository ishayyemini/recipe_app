package app.shelflife.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import java.time.LocalDate

/** Cached photo lookup for a food name, shared by every batch with that name. */
@Entity(tableName = "food_images")
data class FoodImage(
    /** Normalised name words, e.g. "bell pepper" (see FoodImageRepository.keyFor). */
    @PrimaryKey val key: String,
    /** Null when nothing suitable was found; the lookup is retried after a while. */
    val url: String?,
    /** "TheMealDB", "Wikipedia" or "Commons" (attribution), "Chosen" (picked by the user), or a miss marker. */
    val source: String?,
    val checkedOn: LocalDate,
)

@Dao
interface FoodImageDao {
    @Query("SELECT * FROM food_images WHERE `key` = :key")
    suspend fun get(key: String): FoodImage?

    @Upsert
    suspend fun upsert(image: FoodImage)

    @Query("DELETE FROM food_images WHERE `key` = :key")
    suspend fun delete(key: String)
}
