package io.github.jimenezgarciaca.nav4android.ui.home;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import io.github.jimenezgarciaca.nav4android.R;
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3;

/** Elemento del inicio: acceso rápido, álbum de una fila o mezcla. */
public final class HomeItem {
    public enum Kind { FAVORITES, ALBUM, MIX_FAVORITES, MIX_DISCOVERY, MIX_ARTIST }

    @NonNull public final Kind kind;
    @NonNull public final String title;
    @Nullable public final String subtitle;
    @Nullable public final String coverArtId;
    @Nullable public final AlbumID3 album;
    @Nullable public final String artistId;
    @Nullable public final String artistName;

    private HomeItem(@NonNull Kind kind, @NonNull String title, @Nullable String subtitle,
                     @Nullable String coverArtId, @Nullable AlbumID3 album,
                     @Nullable String artistId, @Nullable String artistName) {
        this.kind = kind;
        this.title = title;
        this.subtitle = subtitle;
        this.coverArtId = coverArtId;
        this.album = album;
        this.artistId = artistId;
        this.artistName = artistName;
    }

    public static HomeItem favorites(@NonNull String title) {
        return new HomeItem(Kind.FAVORITES, title, null, null, null, null, null);
    }

    public static HomeItem album(@NonNull AlbumID3 album) {
        String name = album.getName() != null ? album.getName() : "";
        return new HomeItem(Kind.ALBUM, name, album.getArtist(), album.getCoverArtId(), album, null, null);
    }

    public static HomeItem mix(@NonNull Kind kind, @NonNull String title, @Nullable String subtitle) {
        return new HomeItem(kind, title, subtitle, null, null, null, null);
    }

    public static HomeItem artistMix(@NonNull String title, @Nullable String subtitle, @Nullable String coverArtId,
                                     @NonNull String artistId, @Nullable String artistName) {
        return new HomeItem(Kind.MIX_ARTIST, title, subtitle, coverArtId, null, artistId, artistName);
    }

    /** Fondo e icono de los elementos sin carátula (favoritos y descubrimiento); 0 si tiene carátula. */
    @DrawableRes
    public int backgroundRes() {
        switch (kind) {
            case FAVORITES:
            case MIX_FAVORITES:
                return R.drawable.bg_home_mix_favorites;
            case MIX_DISCOVERY:
                return R.drawable.bg_home_mix_discovery;
            default:
                return 0;
        }
    }

    @DrawableRes
    public int iconRes() {
        switch (kind) {
            case FAVORITES:
            case MIX_FAVORITES:
                return R.drawable.ic_favorite;
            case MIX_DISCOVERY:
                return R.drawable.ic_shuffle;
            default:
                return 0;
        }
    }

    public interface Listener {
        void onHomeItemClick(@NonNull HomeItem item);

        void onHomeItemLongClick(@NonNull HomeItem item);
    }
}
