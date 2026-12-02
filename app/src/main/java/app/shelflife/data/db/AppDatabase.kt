package app.shelflife.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.DeleteTable
import androidx.room.migration.AutoMigrationSpec
import app.shelflife.data.food.FoodMatch
import app.shelflife.data.food.FoodMatchDao
import app.shelflife.data.food.MyFood
import app.shelflife.data.food.MyFoodDao
import app.shelflife.data.plan.MealPlan
import app.shelflife.data.plan.PlanDao
import app.shelflife.data.plan.PlanDay
import app.shelflife.data.plan.ShoppingCheck
import java.time.LocalDate

class Converters {
    @TypeConverter
    fun fromDate(date: LocalDate?): Long? = date?.toEpochDay()

    @TypeConverter
    fun toDate(epochDay: Long?): LocalDate? = epochDay?.let(LocalDate::ofEpochDay)
}

// Bump the version and add a migration for every schema change: the inventory is real data.
// v2: meal templates and the meal log. v3: food photo cache. v4: meal plans and shopping checks.
// v5: pack sizes, 5 A Day portions. v6: links from ingredient names to USDA foods.
// v7: food catalog (my_foods, food_matches replacing food_links), food links on inventory and templates.
// (New tables only so far, so Room migrates automatically.)
@Database(
    entities = [
        InventoryItem::class, TemplateIngredient::class, MealLogEntry::class, FoodImage::class,
        MealPlan::class, PlanDay::class, ShoppingCheck::class, MyFood::class, FoodMatch::class,
    ],
    version = 7,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5), AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7, spec = AppDatabase.DropFoodLinks::class),
    ],
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun inventoryDao(): InventoryDao
    abstract fun mealDao(): MealDao
    abstract fun foodImageDao(): FoodImageDao
    abstract fun planDao(): PlanDao
    abstract fun myFoodDao(): MyFoodDao
    abstract fun foodMatchDao(): FoodMatchDao

    /** v7 replaced food_links (USDA ids only) with food_matches (any catalog food). */
    @DeleteTable(tableName = "food_links")
    class DropFoodLinks : AutoMigrationSpec

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "shelflife.db").build()
    }
}
