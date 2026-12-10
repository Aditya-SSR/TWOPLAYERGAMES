package studio.touchline.football

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import studio.touchline.core.Frame

private val Context.preferenceStore by preferencesDataStore(name = "football")

data class Options(
    val sound: Boolean = true,
    val haptics: Boolean = true,
    val theme: String = "System",
    /** Keeps the rival moving through late snapshots on a two-phone match. See docs/NETWORKING.md. */
    val smoothing: Boolean = true,
)

@Entity(tableName = "match_results")
data class MatchResult(
    @PrimaryKey val id: String,
    val completedAt: Long,
    val mode: String,
    val greenScore: Int,
    val coralScore: Int,
    val winner: Int,
)

@Dao
interface ResultsDao {
    @Query("SELECT * FROM match_results ORDER BY completedAt DESC, id DESC LIMIT 50")
    fun recent(): Flow<List<MatchResult>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun record(result: MatchResult)
}

@Database(entities = [MatchResult::class], version = 1, exportSchema = false)
abstract class ResultsDatabase : RoomDatabase() {
    abstract fun results(): ResultsDao
}

class FootballApp : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile internal var latencyTrace: LatencyTrace? = null
    val nearby by lazy { NearbyLink(this) }

    internal fun finishTrace(trace: LatencyTrace) {
        if (latencyTrace !== trace) return
        latencyTrace = null
        trace.seal()
        scope.launch {
            runCatching { trace.export(cacheDir) }.onFailure {
                android.util.Log.e("TouchlineLatency", "Trace export failed", it)
            }
        }
    }
    private val database by lazy {
        Room.databaseBuilder(this, ResultsDatabase::class.java, "street-football.db").build()
    }
    val history by lazy { database.results().recent() }
    val options by lazy {
        preferenceStore.data.map { values ->
            Options(values[SOUND] ?: true, values[HAPTICS] ?: true, values[THEME] ?: "System", values[SMOOTHING] ?: true)
        }.stateIn(scope, SharingStarted.Eagerly, Options())
    }

    fun sound(value: Boolean) = scope.launch { preferenceStore.edit { it[SOUND] = value } }
    fun haptics(value: Boolean) = scope.launch { preferenceStore.edit { it[HAPTICS] = value } }
    fun theme(value: String) = scope.launch { preferenceStore.edit { it[THEME] = value } }
    fun smoothing(value: Boolean) = scope.launch { preferenceStore.edit { it[SMOOTHING] = value } }

    fun save(frame: Frame, mode: Mode) = scope.launch {
        database.results().record(MatchResult(
            frame.matchId, System.currentTimeMillis(), mode.name,
            frame.scores[0], frame.scores[1], frame.winner,
        ))
    }

    private companion object {
        val SOUND = booleanPreferencesKey("sound")
        val HAPTICS = booleanPreferencesKey("haptics")
        val THEME = stringPreferencesKey("theme")
        val SMOOTHING = booleanPreferencesKey("smoothing")
    }
}
