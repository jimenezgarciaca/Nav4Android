package io.github.jimenezgarciaca.nav4android.database

import androidx.media3.common.util.UnstableApi
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.database.converter.DateConverters
import io.github.jimenezgarciaca.nav4android.database.converter.StringListConverter
import io.github.jimenezgarciaca.nav4android.database.dao.ChronologyDao
import io.github.jimenezgarciaca.nav4android.database.dao.DownloadDao
import io.github.jimenezgarciaca.nav4android.database.dao.FavoriteDao
import io.github.jimenezgarciaca.nav4android.database.dao.InternetRadioStationDao
import io.github.jimenezgarciaca.nav4android.database.dao.PinnedPlaylistDao
import io.github.jimenezgarciaca.nav4android.database.dao.PlaylistDao
import io.github.jimenezgarciaca.nav4android.database.dao.PlaylistSongDao
import io.github.jimenezgarciaca.nav4android.database.dao.QueueDao
import io.github.jimenezgarciaca.nav4android.database.dao.RecentSearchDao
import io.github.jimenezgarciaca.nav4android.database.dao.ServerDao
import io.github.jimenezgarciaca.nav4android.database.dao.SessionMediaItemDao
import io.github.jimenezgarciaca.nav4android.database.dao.SyncedPlaylistDao
import io.github.jimenezgarciaca.nav4android.model.Chronology
import io.github.jimenezgarciaca.nav4android.model.Download
import io.github.jimenezgarciaca.nav4android.model.Favorite
import io.github.jimenezgarciaca.nav4android.model.InternetRadioStationCache
import io.github.jimenezgarciaca.nav4android.model.PinnedPlaylist
import io.github.jimenezgarciaca.nav4android.model.PlaylistSong
import io.github.jimenezgarciaca.nav4android.model.Queue
import io.github.jimenezgarciaca.nav4android.model.RecentSearch
import io.github.jimenezgarciaca.nav4android.model.Server
import io.github.jimenezgarciaca.nav4android.model.SessionMediaItem
import io.github.jimenezgarciaca.nav4android.model.SyncedPlaylist
import io.github.jimenezgarciaca.nav4android.subsonic.models.Playlist

@UnstableApi
@Database(
    version = 26,
    entities = [
        Queue::class,
        Server::class,
        RecentSearch::class,
        Download::class,
        Chronology::class,
        Favorite::class,
        SessionMediaItem::class,
        Playlist::class,
        PinnedPlaylist::class,
        InternetRadioStationCache::class,
        PlaylistSong::class,
        SyncedPlaylist::class,
    ],
    autoMigrations = [
        AutoMigration(from = 10, to = 11),
        AutoMigration(from = 11, to = 12),
        AutoMigration(from = 12, to = 13),
        AutoMigration(from = 13, to = 14),
        AutoMigration(from = 14, to = 15),
        AutoMigration(from = 15, to = 16),
        AutoMigration(from = 16, to = 17),
        AutoMigration(from = 17, to = 18),
        AutoMigration(from = 18, to = 19),
        AutoMigration(from = 19, to = 20),
        AutoMigration(from = 20, to = 21),
        AutoMigration(from = 21, to = 22),
        AutoMigration(from = 22, to = 23),
        AutoMigration(from = 23, to = 24),
    ]
)
@TypeConverters(DateConverters::class, StringListConverter::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun queueDao(): QueueDao

    abstract fun serverDao(): ServerDao

    abstract fun recentSearchDao(): RecentSearchDao

    abstract fun downloadDao(): DownloadDao

    abstract fun chronologyDao(): ChronologyDao

    abstract fun favoriteDao(): FavoriteDao

    abstract fun sessionMediaItemDao(): SessionMediaItemDao

    abstract fun playlistDao(): PlaylistDao

    abstract fun pinnedPlaylistDao(): PinnedPlaylistDao

    abstract fun syncedPlaylistDao(): SyncedPlaylistDao

    abstract fun playlistSongDao(): PlaylistSongDao

    abstract fun internetRadioStationDao(): InternetRadioStationDao

    companion object {
        private const val DB_NAME = "tempo_db"

        // Nav4Android: se eliminan las letras y su caché.
        @JvmField
        val MIGRATION_24_25: Migration = object : Migration(24, 25) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS `lyrics_cache`")
            }
        }

        // Cola en tres partes: parte de cada elemento y su posición en el origen.
        @JvmField
        val MIGRATION_25_26: Migration = object : Migration(25, 26) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `queue` ADD COLUMN `section` TEXT")
                db.execSQL("ALTER TABLE `queue` ADD COLUMN `ctx_pos` INTEGER")
            }
        }

        @Volatile
        private var instance: AppDatabase? = null

        @JvmStatic
        @Synchronized
        fun getInstance(): AppDatabase {
            return instance ?: Room.databaseBuilder(App.getContext(), AppDatabase::class.java, DB_NAME)
                .addMigrations(MIGRATION_24_25, MIGRATION_25_26)
                .fallbackToDestructiveMigration(false)
                .build()
                .also { instance = it }
        }
    }
}
