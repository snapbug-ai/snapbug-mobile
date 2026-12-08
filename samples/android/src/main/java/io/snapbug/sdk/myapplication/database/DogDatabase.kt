package io.snapbug.sdk.myapplication.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import io.snapbug.sdk.database.room.extensions.snapbugLogs
import io.snapbug.sdk.myapplication.database.dao.DogDao
import io.snapbug.sdk.myapplication.database.model.DogEntity
import io.snapbug.sdk.myapplication.database.model.HumanEntity
import io.snapbug.sdk.myapplication.database.model.HumanWithDogEntity

@Database(
    entities = [
        DogEntity::class,
        HumanEntity::class,
        HumanWithDogEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class DogDatabase : RoomDatabase() {
    abstract fun dogDao(): DogDao

    companion object {
        @Volatile
        private var INSTANCE: DogDatabase? = null

        fun getDatabase(context: Context): DogDatabase {
            val dbName = "dogs_database"
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    DogDatabase::class.java,
                    dbName
                )
                    .snapbugLogs()
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}