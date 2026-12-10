package com.example.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.model.ConversationMessage
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "messages")
data class LazMessageEntity(
    @PrimaryKey val id: String,
    val role: String,
    val content: String,
    val languageCode: String,
    val sourceMode: String,
    val actionSummary: String?,
    val createdAtMillis: Long
) {
    fun toDomain(): ConversationMessage = ConversationMessage(
        id = id,
        role = role,
        content = content,
        languageCode = languageCode,
        sourceMode = sourceMode,
        actionSummary = actionSummary,
        createdAtMillis = createdAtMillis
    )
}

@Dao
interface LazMessageDao {
    @Query("SELECT * FROM (SELECT * FROM messages ORDER BY createdAtMillis DESC LIMIT 120) ORDER BY createdAtMillis ASC")
    fun observeMessages(): Flow<List<LazMessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(entity: LazMessageEntity)

    @Query("DELETE FROM messages WHERE id = :messageId")
    suspend fun deleteMessageById(messageId: String)

    @Query("DELETE FROM messages")
    suspend fun clearAllMessages()
}

@Database(
    entities = [LazMessageEntity::class],
    version = 1,
    exportSchema = false
)
abstract class LazDatabase : RoomDatabase() {
    abstract fun messageDao(): LazMessageDao

    companion object {
        @Volatile
        private var instance: LazDatabase? = null

        fun getInstance(context: Context): LazDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    LazDatabase::class.java,
                    "laz_assistant.db"
                ).build().also { instance = it }
            }
        }
    }
}
