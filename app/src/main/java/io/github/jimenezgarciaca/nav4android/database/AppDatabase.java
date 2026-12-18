package io.github.jimenezgarciaca.nav4android.database;

import androidx.annotation.NonNull;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.media3.common.util.UnstableApi;
import androidx.room.AutoMigration;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.TypeConverters;

import io.github.jimenezgarciaca.nav4android.App;
import io.github.jimenezgarciaca.nav4android.database.converter.DateConverters;
import io.github.jimenezgarciaca.nav4android.database.converter.StringListConverter;
import io.github.jimenezgarciaca.nav4android.database.dao.ChronologyDao;
import io.github.jimenezgarciaca.nav4android.database.dao.DownloadDao;
import io.github.jimenezgarciaca.nav4android.database.dao.FavoriteDao;
import io.github.jimenezgarciaca.nav4android.database.dao.InternetRadioStationDao;
import io.github.jimenezgarciaca.nav4android.database.dao.PinnedPlaylistDao;
import io.github.jimenezgarciaca.nav4android.database.dao.SyncedPlaylistDao;
import io.github.jimenezgarciaca.nav4android.database.dao.PlaylistDao;
import io.github.jimenezgarciaca.nav4android.database.dao.PlaylistSongDao;
import io.github.jimenezgarciaca.nav4android.database.dao.QueueDao;
import io.github.jimenezgarciaca.nav4android.database.dao.RecentSearchDao;
import io.github.jimenezgarciaca.nav4android.database.dao.ServerDao;
import io.github.jimenezgarciaca.nav4android.database.dao.SessionMediaItemDao;
import io.github.jimenezgarciaca.nav4android.model.Chronology;
import io.github.jimenezgarciaca.nav4android.model.Download;
import io.github.jimenezgarciaca.nav4android.model.Favorite;
import io.github.jimenezgarciaca.nav4android.model.InternetRadioStationCache;
import io.github.jimenezgarciaca.nav4android.model.PinnedPlaylist;
import io.github.jimenezgarciaca.nav4android.model.PlaylistSong;
import io.github.jimenezgarciaca.nav4android.model.Queue;
import io.github.jimenezgarciaca.nav4android.model.RecentSearch;
import io.github.jimenezgarciaca.nav4android.model.Server;
import io.github.jimenezgarciaca.nav4android.model.SessionMediaItem;
import io.github.jimenezgarciaca.nav4android.model.SyncedPlaylist;
import io.github.jimenezgarciaca.nav4android.subsonic.models.Playlist;

@UnstableApi
@Database(
        version = 26,
        entities = {
            Queue.class,
            Server.class,
            RecentSearch.class,
            Download.class,
            Chronology.class,
            Favorite.class,
            SessionMediaItem.class,
            Playlist.class,
            PinnedPlaylist.class,
            InternetRadioStationCache.class,
            PlaylistSong.class,
            SyncedPlaylist.class,
        },
        autoMigrations = {
                @AutoMigration(from = 10, to = 11),
                @AutoMigration(from = 11, to = 12),
                @AutoMigration(from = 12, to = 13),
                @AutoMigration(from = 13, to = 14),
                @AutoMigration(from = 14, to = 15),
                @AutoMigration(from = 15, to = 16),
                @AutoMigration(from = 16, to = 17),
                @AutoMigration(from = 17, to = 18),
                @AutoMigration(from = 18, to = 19),
                @AutoMigration(from = 19, to = 20),
                @AutoMigration(from = 20, to = 21),
                @AutoMigration(from = 21, to = 22),
                @AutoMigration(from = 22, to = 23),
                @AutoMigration(from = 23, to = 24),
        }
)
@TypeConverters({DateConverters.class, StringListConverter.class})
public abstract class AppDatabase extends RoomDatabase {
    private final static String DB_NAME = "tempo_db";

    // Nav4Android: se eliminan las letras y su caché.
    static final Migration MIGRATION_24_25 = new Migration(24, 25) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("DROP TABLE IF EXISTS `lyrics_cache`");
        }
    };

    // Cola en tres partes: parte de cada elemento y su posición en el origen.
    static final Migration MIGRATION_25_26 = new Migration(25, 26) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE `queue` ADD COLUMN `section` TEXT");
            db.execSQL("ALTER TABLE `queue` ADD COLUMN `ctx_pos` INTEGER");
        }
    };
    private static AppDatabase instance;

    public static synchronized AppDatabase getInstance() {
        if (instance == null) {
            instance = Room.databaseBuilder(App.getContext(), AppDatabase.class, DB_NAME)
                    .addMigrations(MIGRATION_24_25, MIGRATION_25_26)
                    .fallbackToDestructiveMigration()
                    .build();
        }

        return instance;
    }

    public abstract QueueDao queueDao();

    public abstract ServerDao serverDao();

    public abstract RecentSearchDao recentSearchDao();

    public abstract DownloadDao downloadDao();

    public abstract ChronologyDao chronologyDao();

    public abstract FavoriteDao favoriteDao();

    public abstract SessionMediaItemDao sessionMediaItemDao();

    public abstract PlaylistDao playlistDao();

    public abstract PinnedPlaylistDao pinnedPlaylistDao();

    public abstract SyncedPlaylistDao syncedPlaylistDao();

    public abstract PlaylistSongDao playlistSongDao();


    public abstract InternetRadioStationDao internetRadioStationDao();
}
