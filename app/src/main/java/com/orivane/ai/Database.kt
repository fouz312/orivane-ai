package com.orivane.ai

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "chats")
data class Chat(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val assistant: String,
    val created: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "messages",
    foreignKeys = [ForeignKey(
        entity = Chat::class, parentColumns = ["id"],
        childColumns = ["chatId"], onDelete = ForeignKey.CASCADE
    )],
    indices = [Index("chatId")]
)
data class Message(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val chatId: Long,
    val fromUser: Boolean,
    val text: String
)

@Dao
interface ChatDao {
    @Query("SELECT * FROM chats WHERE assistant = :assistant ORDER BY created DESC")
    fun chats(assistant: String): Flow<List<Chat>>

    @Query("SELECT * FROM chats ORDER BY created DESC")
    fun allChats(): Flow<List<Chat>>

    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY id")
    fun messages(chatId: Long): Flow<List<Message>>

    @Insert suspend fun addChat(chat: Chat): Long
    @Insert suspend fun addMessage(message: Message)
    @Delete suspend fun deleteChat(chat: Chat)
    @Query("DELETE FROM chats") suspend fun deleteAllChats()

    @Query("UPDATE chats SET title = :title WHERE id = :id")
    suspend fun setTitle(id: Long, title: String)

    @Query("UPDATE chats SET assistant = :assistant WHERE id = :id")
    suspend fun setAssistant(id: Long, assistant: String)

    @Query("DELETE FROM messages WHERE chatId = :chatId AND id >= :fromId")
    suspend fun deleteMessagesFrom(chatId: Long, fromId: Long)
}

@Database(entities = [Chat::class, Message::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): ChatDao

    companion object {
        private var instance: AppDatabase? = null

        @Synchronized
        fun get(context: Context): AppDatabase = instance ?: Room.databaseBuilder(
            context.applicationContext, AppDatabase::class.java, "orivane.db"
        ).build().also { instance = it }
    }
}
        
