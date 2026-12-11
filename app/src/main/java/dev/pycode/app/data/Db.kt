package dev.pycode.app.data

import android.content.Context
import androidx.room.*

@Entity(tableName = "settings") data class SettingRow(@PrimaryKey val k: String, val v: String)
@Entity(tableName = "recent_files") data class RecentFile(@PrimaryKey val ref: String, val name: String, val openedAt: Long)
@Entity(tableName = "projects") data class ProjectMeta(@PrimaryKey val name: String, val entry: String, val createdAt: Long, val lastOpened: Long)

@Dao interface SettingsDao {
    @Query("SELECT * FROM settings") fun all(): List<SettingRow>
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun put(r: SettingRow)
    @Query("DELETE FROM settings WHERE k = :k") fun remove(k: String)
}

@Dao interface RecentDao {
    @Query("SELECT * FROM recent_files ORDER BY openedAt DESC LIMIT 30") fun list(): List<RecentFile>
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun put(r: RecentFile)
    @Query("DELETE FROM recent_files WHERE ref = :ref") fun remove(ref: String)
    @Query("DELETE FROM recent_files") fun clear()
}

@Dao interface ProjectDao {
    @Query("SELECT * FROM projects ORDER BY lastOpened DESC") fun list(): List<ProjectMeta>
    @Query("SELECT * FROM projects WHERE name = :n") fun get(n: String): ProjectMeta?
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun put(p: ProjectMeta)
    @Query("DELETE FROM projects WHERE name = :n") fun remove(n: String)
}

@Database(entities = [SettingRow::class, RecentFile::class, ProjectMeta::class], version = 1, exportSchema = false)
abstract class AppDb : RoomDatabase() {
    abstract fun settings(): SettingsDao
    abstract fun recent(): RecentDao
    abstract fun projects(): ProjectDao

    companion object {
        @Volatile private var inst: AppDb? = null
        fun get(c: Context): AppDb = inst ?: synchronized(this) {
            inst ?: Room.databaseBuilder(c.applicationContext, AppDb::class.java, "pycode.db")
                .allowMainThreadQueries().build().also { inst = it }
        }
    }
}
