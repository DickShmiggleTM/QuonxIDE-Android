package com.quonx.ide.engine.storage

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        MessageEntity::class,
        SessionEntity::class,
        VectorEmbeddingEntity::class,
        ProjectEntity::class,
        CodeChunkEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class QuonxDatabase : RoomDatabase() {
    abstract fun messageDao(): MessageDao
    abstract fun sessionDao(): SessionDao
    abstract fun vectorEmbeddingDao(): VectorEmbeddingDao
    abstract fun projectDao(): ProjectDao
    abstract fun codeChunkDao(): CodeChunkDao

    companion object {
        @Volatile
        private var INSTANCE: QuonxDatabase? = null

        fun getDatabase(context: Context): QuonxDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    QuonxDatabase::class.java,
                    "quonx_database",
                )
                    .fallbackToDestructiveMigration()
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
