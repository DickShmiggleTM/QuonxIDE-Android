package com.quonx.ide.engine.storage

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [MessageEntity::class], version = 1, exportSchema = false)
abstract class QuonxDatabase : RoomDatabase() {
    abstract fun messageDao(): MessageDao

    companion object {
        @Volatile
        private var INSTANCE: QuonxDatabase? = null

        fun getDatabase(context: Context): QuonxDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    QuonxDatabase::class.java,
                    "quonx_database"
                ).build()
                INSTANCE = instance
                instance
            }
        }
    }
}
