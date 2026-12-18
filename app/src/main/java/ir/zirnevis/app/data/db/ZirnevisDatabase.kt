package ir.zirnevis.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Room
import androidx.room.RoomDatabase

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val title: String,
    val videoUri: String,
    val durationMs: Long,
    val videoWidth: Int,
    val videoHeight: Int,
    val payloadJson: String,
    val updatedAtEpochMs: Long
)

@Entity(tableName = "custom_styles")
data class CustomStyleEntity(
    @PrimaryKey val id: String,
    val name: String,
    val configJson: String,
    val createdAtEpochMs: Long
)

@Database(
    entities = [ProjectEntity::class, CustomStyleEntity::class],
    version = 1,
    exportSchema = false
)
abstract class ZirnevisDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun customStyleDao(): CustomStyleDao

    companion object {
        fun create(context: Context): ZirnevisDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                ZirnevisDatabase::class.java,
                "zirnevis.db"
            ).build()
        }
    }
}
