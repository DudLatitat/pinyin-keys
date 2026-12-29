package com.pinyinkeys.ime.saved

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
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/**
 * One saved sentence. Kept deliberately simple so it's easy to export later.
 * `chunksJson` is the breakdown as JSON (a list of {hanzi, pinyin, role}).
 */
@Entity(tableName = "saved_sentences")
data class SavedSentence(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val en: String,
    val hanzi: String,
    val pinyin: String,
    val chunksJson: String,
    /** Milliseconds since 1970 (System.currentTimeMillis()). */
    val savedAt: Long,
)

/**
 * One cached translation, word breakdown, or "Why?" explanation (L2 cache).
 * Payload is AES-256-GCM encrypted using an Android Keystore key; indexed by [lastUsedAt]
 * for smooth LRU eviction (no more 5,000-entry cliff wipes).
 */
@Entity(
    tableName = "cached_entries",
    indices = [Index(value = ["lastUsedAt"])],
)
data class CachedEntry(
    @PrimaryKey val cacheKey: String,
    val payload: String,
    val lastUsedAt: Long,
)

/** Room turns these annotated functions into SQL at build time. */
@Dao
interface SavedSentenceDao {
    @Insert
    suspend fun insert(s: SavedSentence)

    @Query("DELETE FROM saved_sentences WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT COUNT(*) > 0 FROM saved_sentences WHERE en = :en AND hanzi = :hanzi")
    suspend fun exists(en: String, hanzi: String): Boolean

    /** A Flow re-emits the list whenever the table changes, so the screen updates by itself. */
    @Query("SELECT * FROM saved_sentences ORDER BY savedAt DESC")
    fun all(): Flow<List<SavedSentence>>
}

/** Synchronous DAO for background-thread L2 translation cache lookups & LRU pruning. */
@Dao
interface CacheDao {
    @Query("SELECT * FROM cached_entries WHERE cacheKey = :key LIMIT 1")
    fun get(key: String): CachedEntry?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(entry: CachedEntry)

    @Query("UPDATE cached_entries SET lastUsedAt = :now WHERE cacheKey = :key")
    fun touch(key: String, now: Long)

    @Query("SELECT COUNT(*) FROM cached_entries")
    fun count(): Int

    @Query("DELETE FROM cached_entries WHERE cacheKey IN (SELECT cacheKey FROM cached_entries ORDER BY lastUsedAt ASC LIMIT :limit)")
    fun evictOldest(limit: Int)

    @Query("DELETE FROM cached_entries")
    fun clearAll()
}

/** The database file lives in the app's private storage and is excluded from backups. */
@Database(entities = [SavedSentence::class, CachedEntry::class], version = 2, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun saved(): SavedSentenceDao
    abstract fun cache(): CacheDao

    companion object {
        @Volatile private var instance: AppDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cached_entries` (
                        `cacheKey` TEXT NOT NULL,
                        `payload` TEXT NOT NULL,
                        `lastUsedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`cacheKey`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_cached_entries_lastUsedAt` ON `cached_entries` (`lastUsedAt`)",
                )
            }
        }

        /** One shared instance: the keyboard and the app screen both use it. */
        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "pinyin_keys.db")
                .addMigrations(MIGRATION_1_2)
                .build().also { instance = it }
        }
    }
}
