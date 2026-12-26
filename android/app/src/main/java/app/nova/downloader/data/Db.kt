package app.nova.downloader.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import app.nova.downloader.download.DTask
import app.nova.downloader.download.TaskStore
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json

@Entity(tableName = "downloads")
data class DownloadRow(@PrimaryKey val id: String, val createdAt: Long, val json: String)

@Entity(tableName = "bookmarks")
data class Bookmark(@PrimaryKey val url: String, val title: String, val createdAt: Long = System.currentTimeMillis())

@Entity(tableName = "history", indices = [Index("visitedAt"), Index("url")])
data class HistoryItem(@PrimaryKey(autoGenerate = true) val id: Long = 0, val url: String, val title: String, val visitedAt: Long = System.currentTimeMillis())

@Entity(tableName = "positions")
data class PlayPosition(@PrimaryKey val key: String, val positionMs: Long, val durationMs: Long, val updatedAt: Long = System.currentTimeMillis())

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY createdAt") suspend fun all(): List<DownloadRow>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(row: DownloadRow)
    @Query("DELETE FROM downloads WHERE id = :id") suspend fun delete(id: String)
}

@Dao
interface LibraryDao {
    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC") fun bookmarks(): Flow<List<Bookmark>>
    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC") suspend fun bookmarksNow(): List<Bookmark>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun addBookmark(b: Bookmark)
    @Query("DELETE FROM bookmarks WHERE url = :url") suspend fun removeBookmark(url: String)
    @Query("SELECT COUNT(*) FROM bookmarks WHERE url = :url") fun isBookmarked(url: String): Flow<Int>

    @Query("SELECT * FROM history ORDER BY visitedAt DESC LIMIT 500") fun history(): Flow<List<HistoryItem>>
    @Query("SELECT * FROM history ORDER BY visitedAt DESC LIMIT 2000") suspend fun historyNow(): List<HistoryItem>
    @Insert suspend fun addHistory(h: HistoryItem)
    @Query("DELETE FROM history WHERE url = :url AND visitedAt > :since") suspend fun dropRecent(url: String, since: Long)
    @Query("DELETE FROM history WHERE id = :id") suspend fun removeHistory(id: Long)
    @Query("DELETE FROM history") suspend fun clearHistory()

    @Query("SELECT * FROM positions WHERE `key` = :key") suspend fun position(key: String): PlayPosition?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun savePosition(p: PlayPosition)
}

@Database(entities = [DownloadRow::class, Bookmark::class, HistoryItem::class, PlayPosition::class], version = 1, exportSchema = false)
abstract class NovaDb : RoomDatabase() {
    abstract fun downloads(): DownloadDao
    abstract fun library(): LibraryDao

    companion object {
        fun create(context: Context): NovaDb = Room.databaseBuilder(context, NovaDb::class.java, "nova.db")
            .fallbackToDestructiveMigration().build()
    }
}

val NovaJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

class RoomTaskStore(private val dao: DownloadDao) : TaskStore {
    override suspend fun loadAll(): List<DTask> = dao.all().mapNotNull { runCatching { NovaJson.decodeFromString(DTask.serializer(), it.json) }.getOrNull() }
    override suspend fun save(task: DTask) = dao.put(DownloadRow(task.id, task.createdAt, NovaJson.encodeToString(DTask.serializer(), task)))
    override suspend fun delete(id: String) = dao.delete(id)
}
