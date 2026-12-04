package com.kisisel.maruzkalma.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.kisisel.maruzkalma.data.local.dao.TaskDao
import com.kisisel.maruzkalma.data.local.dao.TaskLogDao
import com.kisisel.maruzkalma.data.local.entity.TaskEntity
import com.kisisel.maruzkalma.data.local.entity.TaskLogEntity

@Database(
    entities = [
        TaskEntity::class,
        TaskLogEntity::class
    ],
    version = AppDatabase.SCHEMA_VERSION,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun taskDao(): TaskDao
    abstract fun taskLogDao(): TaskLogDao

    companion object {
        const val SCHEMA_VERSION = 1
        private const val DATABASE_NAME = "maruz_kalma.db"

        @Volatile
        private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: buildDatabase(context.applicationContext).also { instance = it }
            }
        }

        private fun buildDatabase(appContext: Context): AppDatabase {
            return Room.databaseBuilder(
                appContext,
                AppDatabase::class.java,
                DATABASE_NAME
            )
                .addMigrations(*Migrations.ALL)
                .build()
        }
    }
}
