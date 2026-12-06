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
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "games")
data class GameEntity(
    @PrimaryKey val packageName: String,
    val title: String,
    val isUserAdded: Boolean = false,
    val isHidden: Boolean = false,
    val isPinnedWindow: Boolean = false,
    val customCoverUri: String? = null,
    val paletteIndex: Int = 0,
    val manualOrder: Int = 0,
    val lastPlayedMs: Long = 0L,
    val totalPlaytimeMinutes: Int = 0,
    val todayPlaytimeMinutes: Int = 0,
    val floatingBoundsCsv: String? = null // left,top,right,bottom
)

@Entity(tableName = "profiles")
data class ProfileEntity(
    @PrimaryKey val packageName: String, // "__GLOBAL__" for global defaults
    val useGlobalDefaults: Boolean = true,
    val resolutionPreset: String = "OFF", // "OFF" (Native default), "1440x3200@280", "1080x2400@320", "900x2000@260", "720x1600@240"
    val gameMode: Int = 2, // 1=Standard, 2=Performance, 3=Battery
    val downscaleFactor: Float = 1.0f, // 1.0, 0.85, 0.75, 0.6
    val fpsCap: Int = 0, // 0=Uncapped, 60, 90, 120
    val refreshRateLockHz: Int = 0, // 0=Auto, 60, 90, 120
    val dndEnabled: Boolean = false,
    val suppressHeadsUp: Boolean = false,
    val rotationLockLandscape: Boolean = true,
    val brightnessLock: Boolean = false,
    val touchGuardEdges: Boolean = false,
    val freeMemoryOnLaunch: Boolean = true,
    val wifiLowLatencyLock: Boolean = true,
    val sidebarEnabled: Boolean = true,
    val sidebarRightSide: Boolean = true,
    val sidebarHandleYFraction: Float = 0.35f,
    val hudEnabled: Boolean = false, // Stats overlay OFF by default
    val hudCompactLine: Boolean = true,
    val allowFloatingWindows: Boolean = true,
    val centerOverlayEnabled: Boolean = false
) {
    fun summaryTags(): List<String> {
        val list = mutableListOf<String>()
        if (resolutionPreset != "OFF") {
            list.add(resolutionPreset.substringBefore("@") + "p")
        } else {
            list.add("Native Res")
        }
        val modeLabel = when (gameMode) {
            2 -> "Perf Mode"
            3 -> "Eco Mode"
            else -> "Standard"
        }
        list.add(modeLabel)
        if (fpsCap > 0) list.add("${fpsCap} FPS")
        if (refreshRateLockHz > 0) list.add("${refreshRateLockHz}Hz")
        if (dndEnabled) list.add("DND")
        if (freeMemoryOnLaunch) list.add("RAM Boost")
        if (wifiLowLatencyLock) list.add("Low-Latency Wi-Fi")
        return list
    }
}

@Entity(tableName = "sessions")
data class SessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val gameTitle: String,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val durationMinutes: Int,
    val appliedProfileSummary: String
)

@Entity(tableName = "notes")
data class GameNoteEntity(
    @PrimaryKey val packageName: String,
    val content: String,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Dao
interface ArenaDao {
    @Query("SELECT * FROM games WHERE isHidden = 0 ORDER BY manualOrder ASC, title ASC")
    fun observeVisibleGames(): Flow<List<GameEntity>>

    @Query("SELECT * FROM games WHERE isPinnedWindow = 1 ORDER BY manualOrder ASC, title ASC")
    fun observePinnedWindowApps(): Flow<List<GameEntity>>

    @Query("SELECT * FROM games ORDER BY title ASC")
    fun observeAllGames(): Flow<List<GameEntity>>

    @Query("SELECT * FROM games WHERE packageName = :pkg LIMIT 1")
    suspend fun getGame(pkg: String): GameEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGame(game: GameEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertGamesIgnore(games: List<GameEntity>)

    @Query("SELECT * FROM profiles")
    fun observeAllProfiles(): Flow<List<ProfileEntity>>

    @Query("SELECT * FROM profiles WHERE packageName = :pkg LIMIT 1")
    suspend fun getProfile(pkg: String): ProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: ProfileEntity)

    @Query("UPDATE profiles SET useGlobalDefaults = 1 WHERE packageName != '__GLOBAL__'")
    suspend fun resetAllGameProfilesToGlobal()

    @Query("SELECT * FROM sessions ORDER BY startTimeMs DESC LIMIT 50")
    fun observeRecentSessions(): Flow<List<SessionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: SessionEntity): Long

    @Query("SELECT * FROM notes WHERE packageName = :pkg LIMIT 1")
    fun observeNote(pkg: String): Flow<GameNoteEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNote(note: GameNoteEntity)
}

@Database(
    entities = [GameEntity::class, ProfileEntity::class, SessionEntity::class, GameNoteEntity::class],
    version = 3,
    exportSchema = false
)
abstract class ArenaDatabase : RoomDatabase() {
    abstract fun dao(): ArenaDao

    companion object {
        @Volatile
        private var INSTANCE: ArenaDatabase? = null

        fun getInstance(context: Context): ArenaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ArenaDatabase::class.java,
                    "anyarena.db"
                ).fallbackToDestructiveMigration(dropAllTables = true).build().also { INSTANCE = it }
            }
        }
    }
}
