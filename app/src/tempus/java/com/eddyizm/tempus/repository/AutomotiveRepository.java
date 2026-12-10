package com.eddyizm.tempus.repository;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.util.Log;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.LibraryResult;
import androidx.media3.session.MediaConstants;
import androidx.media3.session.SessionError;

import com.eddyizm.tempus.App;
import com.eddyizm.tempus.BuildConfig;
import com.eddyizm.tempus.R;
import com.eddyizm.tempus.database.AppDatabase;
import com.eddyizm.tempus.database.dao.ChronologyDao;
import com.eddyizm.tempus.database.dao.SessionMediaItemDao;
import com.eddyizm.tempus.model.Chronology;
import com.eddyizm.tempus.model.Download;
import com.eddyizm.tempus.model.InternetRadioStationCache;
import com.eddyizm.tempus.model.SessionMediaItem;
import com.eddyizm.tempus.provider.AlbumArtContentProvider;
import com.eddyizm.tempus.subsonic.base.ApiResponse;
import com.eddyizm.tempus.subsonic.models.AlbumID3;
import com.eddyizm.tempus.subsonic.models.AlbumWithSongsID3;
import com.eddyizm.tempus.subsonic.models.ArtistID3;
import com.eddyizm.tempus.subsonic.models.ArtistWithAlbumsID3;
import com.eddyizm.tempus.subsonic.models.Child;
import com.eddyizm.tempus.subsonic.models.DiscTitle;
import com.eddyizm.tempus.subsonic.models.Genre;
import com.eddyizm.tempus.subsonic.models.IndexID3;
import com.eddyizm.tempus.subsonic.models.InternetRadioStation;
import com.eddyizm.tempus.subsonic.models.Playlist;
import com.eddyizm.tempus.subsonic.models.ResponseStatus;
import com.eddyizm.tempus.subsonic.models.SearchResult3;
import com.eddyizm.tempus.subsonic.models.SubsonicResponse;
import com.eddyizm.tempus.util.ConstantsAA;
import com.eddyizm.tempus.util.MappingUtil;
import com.google.common.collect.ImmutableList;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.SettableFuture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

@UnstableApi
public class AutomotiveRepository {
    private static final String TAG = "AutomotiveRepository";

    // Tope de cada petición de Android Auto: sin él, con el servidor caído cada pantalla espera
    // la conexión y la lectura completas (20 s + 30 s) antes de mostrar el error.
    private static final long CALL_TIMEOUT_SECONDS = 15;

    // Canciones para "Ok Google, pon …".
    private static final int VOICE_SEARCH_SONGS = 50;

    // Las respuestas de Retrofit llegan al hilo principal y mapear canciones consulta las
    // descargas de cada una: el mapeo y las lecturas de la base de datos se hacen aquí.
    private static final ExecutorService mappingExecutor = Executors.newSingleThreadExecutor();

    // Un solo hilo para la tabla de la sesión: el borrado al arrancar va antes que las
    // inserciones, y cada lectura ve lo insertado antes que ella.
    private static final ExecutorService sessionDbExecutor = Executors.newSingleThreadExecutor();

    // Marca de cada lista en la tabla de la sesión. Siempre creciente, para que dos listas
    // guardadas en el mismo milisegundo no se mezclen.
    private static final AtomicLong lastTimestamp = new AtomicLong();

    private final SessionMediaItemDao sessionMediaItemDao = AppDatabase.getInstance().sessionMediaItemDao();
    private final ChronologyDao chronologyDao = AppDatabase.getInstance().chronologyDao();

    public final MadeForYouBuilder madeForYouBuilder = new MadeForYouBuilder(this);

    // ─────────────────────────────────────────────────────────────
    // Respuestas
    // ─────────────────────────────────────────────────────────────

    /**
     * Respuesta de Subsonic para Android Auto. Todo camino termina el futuro (si no, Android Auto
     * se queda cargando): fallo de red, excepción; error del servidor, resultado de error
     * ({@link #onServerError}); y una excepción al procesar la respuesta, excepción.
     */
    private abstract static class BrowseCallback implements Callback<ApiResponse> {
        private final SettableFuture<LibraryResult<ImmutableList<MediaItem>>> target;

        BrowseCallback(SettableFuture<LibraryResult<ImmutableList<MediaItem>>> target) {
            this.target = target;
        }

        abstract void onOk(@NonNull SubsonicResponse response);

        void onServerError() {
            target.set(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE));
        }

        @Override
        public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
            try {
                SubsonicResponse subsonicResponse = okResponseOrNull(response);
                if (subsonicResponse != null) {
                    onOk(subsonicResponse);
                } else {
                    onServerError();
                }
            } catch (RuntimeException e) {
                Log.e(TAG, "Respuesta de Subsonic no procesada", e);
                target.setException(e);
            }
        }

        @Override
        public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {
            target.setException(t);
        }
    }

    // Las peticiones de Android Auto, con su tope de tiempo.
    private static Call<ApiResponse> withTimeout(Call<ApiResponse> call) {
        // timeout() construye la petición en el acto: sin sesión (u = null) Retrofit lanza aquí,
        // en el hilo de Media3, y se caería la app. Así el fallo llega por onFailure al encolar.
        try {
            call.timeout().timeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (RuntimeException e) {
            Log.w(TAG, "Sin tope de tiempo para la petición: " + e.getMessage());
        }
        return call;
    }

    private static SubsonicResponse getSubsonicResponseOrNull(Response<ApiResponse> response) {
        try {
            return response.body() != null ? response.body().getSubsonicResponse() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    // Respuesta válida o null (error HTTP, cuerpo vacío o status "failed"). Una respuesta válida
    // sin la lista es una lista vacía: Subsonic omite las listas sin elementos.
    @Nullable
    private static SubsonicResponse okResponseOrNull(Response<ApiResponse> response) {
        if (!response.isSuccessful()) return null;
        SubsonicResponse subsonicResponse = getSubsonicResponseOrNull(response);
        if (subsonicResponse == null || ResponseStatus.FAILED.equals(subsonicResponse.getStatus())) return null;
        return subsonicResponse;
    }

    private static <T> List<T> orEmpty(@Nullable List<T> list) {
        return list != null ? list : Collections.emptyList();
    }

    private static <T> List<T> firstItems(List<T> list, int max) {
        return new ArrayList<>(list.subList(0, Math.min(max, list.size())));
    }

    private static LibraryResult<ImmutableList<MediaItem>> itemsResult(List<MediaItem> mediaItems) {
        return LibraryResult.ofItemList(ImmutableList.copyOf(mediaItems), null);
    }

    // ─────────────────────────────────────────────────────────────
    // Elementos
    // ─────────────────────────────────────────────────────────────

    private static String getString(int resId) {
        return App.getContext().getString(resId);
    }

    private static Uri iconUri(int resId) {
        return Uri.parse("android.resource://" + BuildConfig.APPLICATION_ID + "/" + resId);
    }

    // Rejilla para lo que hay dentro (álbumes y artistas).
    private static Bundle gridStyleExtras() {
        Bundle extras = new Bundle();
        extras.putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM);
        extras.putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM);
        return extras;
    }

    private MediaItem createFunction(String title, String id, Uri artworkUri) {
        MediaMetadata mediaMetadata = new MediaMetadata.Builder()
                .setTitle(title)
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .setArtworkUri(artworkUri)
                .setExtras(gridStyleExtras())
                .build();

        return new MediaItem.Builder()
                .setMediaId(id)
                .setMediaMetadata(mediaMetadata)
                .setUri("")
                .build();
    }

    private MediaItem createArtist(String artistName, String id, String artistCoverArtId) {
        Uri artworkUri = (artistCoverArtId != null && !artistCoverArtId.isEmpty())
                ? AlbumArtContentProvider.contentUri(artistCoverArtId)
                : iconUri(R.drawable.ic_aa_artists);

        MediaMetadata mediaMetadata = new MediaMetadata.Builder()
                .setTitle(artistName)
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_ARTIST)
                .setArtworkUri(artworkUri)
                .setExtras(gridStyleExtras())
                .build();

        return new MediaItem.Builder()
                .setMediaId(id)
                .setMediaMetadata(mediaMetadata)
                .setUri("")
                .build();
    }

    private MediaItem createAlbum(String albumName, String artistName, String genre, String id, boolean isPlayable, String albumCoverArtId) {
        Uri artworkUri = (albumCoverArtId != null && !albumCoverArtId.isEmpty())
                ? AlbumArtContentProvider.contentUri(albumCoverArtId)
                : iconUri(R.drawable.ic_aa_albums);

        MediaMetadata mediaMetadata = new MediaMetadata.Builder()
                .setTitle(albumName)
                .setAlbumTitle(albumName)
                .setArtist(artistName)
                .setGenre(genre)
                .setIsBrowsable(!isPlayable)
                .setIsPlayable(isPlayable)
                .setMediaType(MediaMetadata.MEDIA_TYPE_ALBUM)
                .setArtworkUri(artworkUri)
                .build();

        return new MediaItem.Builder()
                .setMediaId(id)
                .setMediaMetadata(mediaMetadata)
                .setUri("")
                .build();
    }

    private List<MediaItem> createAlbums(List<AlbumID3> albums, String prefix) {
        List<MediaItem> mediaItems = new ArrayList<>();
        for (AlbumID3 album : albums) {
            mediaItems.add(createAlbum(album.getName(), album.getArtist(), album.getGenre(), prefix + album.getId(), false, album.getCoverArtId()));
        }
        return mediaItems;
    }

    // Una canción que no se puede mapear no impide mostrar el resto.
    private static List<MediaItem> mapSongs(List<Child> songs, @Nullable String parentId) {
        List<MediaItem> mediaItems = new ArrayList<>(songs.size());
        for (Child song : songs) {
            try {
                mediaItems.add(parentId != null ? MappingUtil.mapMediaItem(song, parentId) : MappingUtil.mapMediaItem(song));
            } catch (RuntimeException e) {
                Log.w(TAG, "Canción omitida: " + (song != null ? song.getId() : "null"));
            }
        }
        return mediaItems;
    }

    // Canciones de una lista de Android Auto: se guardan en la tabla de la sesión (para
    // reconstruir la lista al tocar una) y se mapean fuera del hilo principal.
    private void setSongs(SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future, List<Child> songs) {
        setSongs(future, songs, false, null);
    }

    private void setSongs(SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future, List<Child> songs, boolean groupByDisc, @Nullable List<DiscTitle> discTitles) {
        mappingExecutor.execute(() -> {
            try {
                future.set(songsResult(songs, groupByDisc, discTitles));
            } catch (RuntimeException e) {
                future.setException(e);
            }
        });
    }

    private LibraryResult<ImmutableList<MediaItem>> songsResult(List<Child> songs, boolean groupByDisc, @Nullable List<DiscTitle> discTitles) {
        setChildrenMetadata(songs);
        List<MediaItem> mediaItems = mapSongs(songs, ConstantsAA.QUEUE_CACHED_SOURCE);
        if (groupByDisc) setMultiDiscTitleGrouping(App.getContext(), discTitles, mediaItems);
        return itemsResult(mediaItems);
    }

    // ─────────────────────────────────────────────────────────────
    // Listas
    // ─────────────────────────────────────────────────────────────

    public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> getAlbums(String prefix, String type, int size, boolean isRootCall) {
        final SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future = SettableFuture.create();

        withTimeout(App.getSubsonicClientInstance(false)
                .getAlbumSongListClient()
                .getAlbumList2(type, Math.min(size, ConstantsAA.MAX_ITEMS), 0, null, null))
                .enqueue(new BrowseCallback(future) {
                    @Override
                    void onOk(@NonNull SubsonicResponse response) {
                        List<AlbumID3> albums = response.getAlbumList2() != null
                                ? orEmpty(response.getAlbumList2().getAlbums())
                                : Collections.<AlbumID3>emptyList();

                        // Vista por artista: el artista hace de título y el álbum de subtítulo.
                        boolean byArtist = "alphabeticalByArtist".equals(type);
                        List<MediaItem> mediaItems = new ArrayList<>();
                        if (isRootCall) {
                            mediaItems.add(createFunction(getString(R.string.aa_starred_albums), ConstantsAA.JUMP_TO_STARRED_ALBUMS_ID, iconUri(R.drawable.ic_aa_star_album)));
                        }
                        for (AlbumID3 album : albums) {
                            mediaItems.add(createAlbum(
                                    byArtist ? album.getArtist() : album.getName(),
                                    byArtist ? album.getName() : album.getArtist(),
                                    album.getGenre(),
                                    prefix + album.getId(),
                                    false,
                                    album.getCoverArtId()));
                        }

                        future.set(itemsResult(mediaItems));
                    }
                });

        return future;
    }

    public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> getArtists(String prefix, boolean isRootCall) {
        final SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future = SettableFuture.create();

        withTimeout(App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getArtists())
                .enqueue(new BrowseCallback(future) {
                    @Override
                    void onOk(@NonNull SubsonicResponse response) {
                        List<IndexID3> indices = response.getArtists() != null
                                ? orEmpty(response.getArtists().getIndices())
                                : Collections.<IndexID3>emptyList();

                        List<MediaItem> mediaItems = new ArrayList<>();
                        if (isRootCall) {
                            mediaItems.add(createFunction(getString(R.string.aa_starred_artists), ConstantsAA.JUMP_TO_STARRED_ARTISTS_ID, iconUri(R.drawable.ic_aa_artists)));
                        }
                        mediaItems.add(createFunction(getString(R.string.aa_view_by_albums), ConstantsAA.ARTISTS_BY_ALBUMS_ID, iconUri(R.drawable.ic_aa_albums)));

                        int artistCount = 0;
                        for (IndexID3 index : indices) {
                            for (ArtistID3 artist : orEmpty(index.getArtists())) {
                                if (artistCount >= ConstantsAA.MAX_ITEMS) break;
                                mediaItems.add(createArtist(artist.getName(), prefix + artist.getId(), artist.getCoverArtId()));
                                artistCount++;
                            }
                        }

                        future.set(itemsResult(mediaItems));
                    }
                });

        return future;
    }

    public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> getStarredSongs() {
        final SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future = SettableFuture.create();

        withTimeout(App.getSubsonicClientInstance(false)
                .getAlbumSongListClient()
                .getStarred2())
                .enqueue(new BrowseCallback(future) {
                    @Override
                    void onOk(@NonNull SubsonicResponse response) {
                        List<Child> songs = response.getStarred2() != null
                                ? orEmpty(response.getStarred2().getSongs())
                                : Collections.<Child>emptyList();
                        setSongs(future, firstItems(songs, ConstantsAA.MAX_ITEMS));
                    }
                });

        return future;
    }

    public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> getRandomSongs(int count) {
        final SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future = SettableFuture.create();

        withTimeout(App.getSubsonicClientInstance(false)
                .getAlbumSongListClient()
                .getRandomSongs(count, null, null))
                .enqueue(new BrowseCallback(future) {
                    @Override
                    void onOk(@NonNull SubsonicResponse response) {
                        List<Child> songs = response.getRandomSongs() != null
                                ? orEmpty(response.getRandomSongs().getSongs())
                                : Collections.<Child>emptyList();
                        setSongs(future, songs);
                    }
                });

        return future;
    }

    public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> getRecentlyPlayedSongs(String server, int count) {
        final SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future = SettableFuture.create();

        // El observador se quita del mismo LiveData que se observa: cada llamada a la consulta
        // crea uno nuevo, y quitarlo de otro lo dejaba registrado para siempre.
        final LiveData<List<Chronology>> lastPlayed = chronologyDao.getLastPlayed(server, count);
        lastPlayed.observeForever(new Observer<List<Chronology>>() {
            @Override
            public void onChanged(List<Chronology> chronology) {
                lastPlayed.removeObserver(this);
                List<Child> songs = new ArrayList<>();
                if (chronology != null) songs.addAll(chronology);
                setSongs(future, songs);
            }
        });

        return future;
    }

    public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> getDownloadedSongs() {
        final SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future = SettableFuture.create();

        mappingExecutor.execute(() -> {
            try {
                List<Download> downloads = AppDatabase.getInstance().downloadDao().getAllSync();
                List<Child> songs = new ArrayList<>();
                if (downloads != null) songs.addAll(firstItems(downloads, ConstantsAA.MAX_ITEMS));
                future.set(songsResult(songs, false, null));
            } catch (Exception e) {
                future.setException(e);
            }
        });

        return future;
    }

    public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> getStarredAlbums(String prefix, boolean isRootCall) {
        final SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future = SettableFuture.create();

        withTimeout(App.getSubsonicClientInstance(false)
                .getAlbumSongListClient()
                .getStarred2())
                .enqueue(new BrowseCallback(future) {
                    @Override
                    void onOk(@NonNull SubsonicResponse response) {
                        List<AlbumID3> albums = response.getStarred2() != null
                                ? orEmpty(response.getStarred2().getAlbums())
                                : Collections.<AlbumID3>emptyList();

                        List<MediaItem> mediaItems = createAlbums(firstItems(albums, ConstantsAA.MAX_ITEMS), prefix);
                        if (isRootCall) {
                            mediaItems.add(0, createFunction(getString(R.string.aa_albums), ConstantsAA.JUMP_TO_ALBUMS_ID, iconUri(R.drawable.ic_aa_albums)));
                        }

                        future.set(itemsResult(mediaItems));
                    }
                });

        return future;
    }

    public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> getStarredArtists(String prefix, boolean isRootCall) {
        final SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future = SettableFuture.create();

        withTimeout(App.getSubsonicClientInstance(false)
                .getAlbumSongListClient()
                .getStarred2())
                .enqueue(new BrowseCallback(future) {
                    @Override
                    void onOk(@NonNull SubsonicResponse response) {
                        List<ArtistID3> artists = firstItems(response.getStarred2() != null
                                ? orEmpty(response.getStarred2().getArtists())
                                : Collections.<ArtistID3>emptyList(), ConstantsAA.MAX_ITEMS);
                        artists.sort((a1, a2) -> {
                            String name1 = a1.getName() != null ? a1.getName() : "";
                            String name2 = a2.getName() != null ? a2.getName() : "";
                            return name1.compareToIgnoreCase(name2);
                        });

                        List<MediaItem> mediaItems = new ArrayList<>();
                        if (isRootCall) {
                            mediaItems.add(createFunction(getString(R.string.aa_artists), ConstantsAA.JUMP_TO_ARTISTS_ID, iconUri(R.drawable.ic_aa_artists)));
                        }
                        for (ArtistID3 artist : artists) {
                            mediaItems.add(createArtist(artist.getName(), prefix + artist.getId(), artist.getCoverArtId()));
                        }

                        future.set(itemsResult(mediaItems));
                    }
                });

        return future;
    }

    public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> getPlaylists(String prefix) {
        final SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future = SettableFuture.create();

        withTimeout(App.getSubsonicClientInstance(false)
                .getPlaylistClient()
                .getPlaylists())
                .enqueue(new BrowseCallback(future) {
                    @Override
                    void onOk(@NonNull SubsonicResponse response) {
                        List<Playlist> playlists = response.getPlaylists() != null
                                ? orEmpty(response.getPlaylists().getPlaylists())
                                : Collections.<Playlist>emptyList();

                        List<MediaItem> mediaItems = new ArrayList<>();
                        for (Playlist playlist : firstItems(playlists, ConstantsAA.MAX_ITEMS)) {
                            String coverId = playlist.getCoverArtId();
                            Uri artworkUri = (coverId != null && !coverId.isEmpty())
                                    ? AlbumArtContentProvider.contentUri(coverId)
                                    : iconUri(R.drawable.ic_aa_playlist);

                            MediaMetadata mediaMetadata = new MediaMetadata.Builder()
                                    .setTitle(playlist.getName())
                                    .setIsBrowsable(true)
                                    .setIsPlayable(false)
                                    .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
                                    .setArtworkUri(artworkUri)
                                    .build();

                            mediaItems.add(new MediaItem.Builder()
                                    .setMediaId(prefix + playlist.getId())
                                    .setMediaMetadata(mediaMetadata)
                                    .setUri("")
                                    .build());
                        }

                        future.set(itemsResult(mediaItems));
                    }
                });

        return future;
    }

    public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> getInternetRadioStations() {
        final SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future = SettableFuture.create();

        withTimeout(App.getSubsonicClientInstance(false)
                .getInternetRadioClient()
                .getInternetRadioStations())
                .enqueue(new Callback<ApiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                        // Las emisoras del servidor son opcionales: un servidor sin emisoras omite la
                        // lista, y las añadidas en el móvil se muestran siempre (#810).
                        List<InternetRadioStation> serverStations = new ArrayList<>();
                        SubsonicResponse subsonicResponse = okResponseOrNull(response);
                        if (subsonicResponse != null && subsonicResponse.getInternetRadioStations() != null) {
                            serverStations.addAll(orEmpty(subsonicResponse.getInternetRadioStations().getInternetRadioStations()));
                        }
                        setRadioStations(future, serverStations, null);
                    }

                    @Override
                    public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {
                        // Sin servidor siguen las emisoras añadidas en el móvil.
                        setRadioStations(future, Collections.emptyList(), t);
                    }
                });

        return future;
    }

    private void setRadioStations(SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future, List<InternetRadioStation> serverStations, @Nullable Throwable serverError) {
        mappingExecutor.execute(() -> {
            try {
                List<InternetRadioStation> localStations = new ArrayList<>();
                for (InternetRadioStationCache cache : AppDatabase.getInstance().internetRadioStationDao().getLocal()) {
                    localStations.add(cache.toInternetRadioStation());
                }
                if (serverError != null && localStations.isEmpty()) {
                    future.setException(serverError);
                    return;
                }

                List<InternetRadioStation> radioStations = mergeAndSortRadioStations(serverStations, localStations);
                List<MediaItem> mediaItems = new ArrayList<>();
                for (InternetRadioStation radioStation : radioStations) {
                    try {
                        mediaItems.add(MappingUtil.mapInternetRadioStation(radioStation));
                    } catch (RuntimeException e) {
                        // Una emisora sin dirección no impide mostrar el resto.
                        Log.w(TAG, "Emisora omitida: " + radioStation.getId());
                    }
                }

                setInternetRadioStationsMetadata(radioStations);

                future.set(itemsResult(mediaItems));
            } catch (RuntimeException e) {
                future.setException(e);
            }
        });
    }

    // Merge the server's internet radios with the user's locally-added ones, sorted by name
    // (case-insensitive, null names first). Pulled out so the #810 behavior, locals always
    // included even when the server returns none, is covered by a unit test.
    static List<InternetRadioStation> mergeAndSortRadioStations(
            List<InternetRadioStation> serverStations,
            List<InternetRadioStation> localStations) {
        List<InternetRadioStation> merged = new ArrayList<>();
        if (serverStations != null) merged.addAll(serverStations);
        if (localStations != null) merged.addAll(localStations);
        merged.sort(java.util.Comparator.comparing(
                station -> station.getName() == null ? "" : station.getName(),
                String.CASE_INSENSITIVE_ORDER));
        return merged;
    }

    public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> getAlbumTracks(String id) {
        final SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future = SettableFuture.create();

        withTimeout(App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getAlbum(id))
                .enqueue(new BrowseCallback(future) {
                    @Override
                    void onOk(@NonNull SubsonicResponse response) {
                        AlbumWithSongsID3 album = response.getAlbum();
                        if (album == null) {
                            setSongs(future, Collections.emptyList());
                            return;
                        }
                        setSongs(future, orEmpty(album.getSongs()), true, album.getDiscTitles());
                    }
                });

        return future;
    }

    static void setMultiDiscTitleGrouping(Context context, List<DiscTitle> discTitles, List<MediaItem> mediaItems) {
        Map<Integer, String> discTitleMap = getMultiDiscTitles(context, discTitles, mediaItems);

        if (discTitleMap.isEmpty()) {
            return;
        }

        for (int i = 0; i < mediaItems.size(); i++) {
            var mediaItem = mediaItems.get(i);
            var disc = mediaItem.mediaMetadata.discNumber;

            if (disc == null) {
                continue;
            }

            Bundle extras = mediaItem.mediaMetadata.extras == null ? new Bundle() : new Bundle(mediaItem.mediaMetadata.extras);

            extras.putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, discTitleMap.get(disc));

            var metadata = mediaItem.mediaMetadata.buildUpon().setExtras(extras).build();

            mediaItems.set(i, mediaItem.buildUpon().setMediaMetadata(metadata).build());
        }
    }

    static Map<Integer, String> getMultiDiscTitles(Context context, List<DiscTitle> discTitles, List<MediaItem> mediaItems) {
        var discs = mediaItems.stream()
                .map(it -> it.mediaMetadata.discNumber)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());

        if (discs.size() < 2) {
            return Collections.emptyMap();
        }

        Map<Integer, String> discTitleMap = new HashMap<>();

        if (discTitles != null && !discTitles.isEmpty()) {
            discTitles.forEach(it -> {
                var disc = it.getDisc();
                var title = it.getTitle();

                if (disc == null || title == null || title.isBlank()) {
                    return;
                }

                var discTitle = context.getString(R.string.disc_titlefull, disc.toString(), title);

                discTitleMap.put(disc, discTitle);
            });
        }

        discs.forEach(disc -> discTitleMap.computeIfAbsent(disc, it -> context.getString(R.string.disc_titleless, it.toString())));

        return discTitleMap;
    }

    public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> getArtistAlbum(String prefix, String id) {
        final SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future = SettableFuture.create();

        withTimeout(App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getArtist(id))
                .enqueue(new BrowseCallback(future) {
                    @Override
                    void onOk(@NonNull SubsonicResponse response) {
                        ArtistWithAlbumsID3 artist = response.getArtist();
                        List<AlbumID3> albums = artist != null ? orEmpty(artist.getAlbums()) : Collections.<AlbumID3>emptyList();

                        List<MediaItem> mediaItems = createAlbums(albums, prefix);

                        // Arriba, dos filas que suenan: la radio del artista (música parecida, se
                        // llena con otros) y sus canciones al azar. Después, sus álbumes.
                        if (artist != null) {
                            String name = artist.getName() != null ? artist.getName() : "";
                            mediaItems.add(0, createAction(
                                    App.getContext().getString(R.string.home_mix_artist_title, name),
                                    name,
                                    ConstantsAA.INSTANTMIX_SOURCE + "[" + SimilarRadio.BATCH + "]" + id,
                                    iconUri(R.drawable.ic_aa_action_radio),
                                    true));
                            mediaItems.add(1, createAction(
                                    getString(R.string.aa_shuffle),
                                    null,
                                    ConstantsAA.SHUFFLE_ARTIST + id,
                                    iconUri(R.drawable.ic_aa_action_shuffle),
                                    true));
                        }

                        future.set(itemsResult(mediaItems));
                    }
                });

        return future;
    }

    public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> getPlaylistSongs(String id) {
        final SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future = SettableFuture.create();

        withTimeout(App.getSubsonicClientInstance(false)
                .getPlaylistClient()
                .getPlaylist(id))
                .enqueue(new BrowseCallback(future) {
                    @Override
                    void onOk(@NonNull SubsonicResponse response) {
                        List<Child> tracks = response.getPlaylist() != null
                                ? orEmpty(response.getPlaylist().getEntries())
                                : Collections.<Child>emptyList();
                        setSongs(future, firstItems(tracks, ConstantsAA.MAX_ITEMS));
                    }
                });

        return future;
    }

    // ─────────────────────────────────────────────────────────────
    // Mezclas (Quick, My, Discovery): la primera canción; el resto lo añade MadeForYouBuilder
    // ─────────────────────────────────────────────────────────────

    public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> getMadeForYou(String mixType, int count) {
        final SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future = SettableFuture.create();

        withTimeout(App.getSubsonicClientInstance(false)
                .getAlbumSongListClient()
                .getAlbumList2("recent", ConstantsAA.NUMBER_OF_RECENT_ALBUMS_FOR_MIX, 0, null, null))
                .enqueue(new BrowseCallback(future) {
                    @Override
                    void onOk(@NonNull SubsonicResponse response) {
                        List<AlbumID3> recentAlbums = response.getAlbumList2() != null
                                ? orEmpty(response.getAlbumList2().getAlbums())
                                : Collections.<AlbumID3>emptyList();
                        Log.d(TAG, "MadeForYou: recent albums loaded: " + recentAlbums.size());

                        if (recentAlbums.isEmpty()) {
                            Log.w(TAG, "MadeForYou: No recent albums, falling back to random song");
                            fallbackToFirstRandomSong(mixType, count, future);
                            return;
                        }

                        AlbumID3 firstAlbum = recentAlbums.get(new Random().nextInt(recentAlbums.size()));
                        withTimeout(App.getSubsonicClientInstance(false)
                                .getBrowsingClient()
                                .getAlbum(firstAlbum.getId()))
                                .enqueue(new BrowseCallback(future) {
                                    @Override
                                    void onOk(@NonNull SubsonicResponse albumResponse) {
                                        List<Child> songs = albumResponse.getAlbum() != null
                                                ? orEmpty(albumResponse.getAlbum().getSongs())
                                                : Collections.<Child>emptyList();
                                        if (songs.isEmpty()) {
                                            Log.w(TAG, "MadeForYou: Empty first album, falling back to random song");
                                            fallbackToFirstRandomSong(mixType, count, future);
                                            return;
                                        }
                                        setMixFirstTrack(future, songs.get(new Random().nextInt(songs.size())), mixType, count);
                                    }

                                    @Override
                                    void onServerError() {
                                        Log.e(TAG, "MadeForYou: Failed to fetch first album");
                                        fallbackToFirstRandomSong(mixType, count, future);
                                    }
                                });
                    }

                    @Override
                    void onServerError() {
                        Log.w(TAG, "MadeForYou: Recent albums failed, falling back to random songs");
                        fallbackToFirstRandomSong(mixType, count, future);
                    }
                });

        return future;
    }

    private void fallbackToFirstRandomSong(
            String mixType,
            int count,
            SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future) {

        withTimeout(App.getSubsonicClientInstance(false)
                .getAlbumSongListClient()
                .getRandomSongs(1, null, null))
                .enqueue(new BrowseCallback(future) {
                    @Override
                    void onOk(@NonNull SubsonicResponse response) {
                        List<Child> songs = response.getRandomSongs() != null
                                ? orEmpty(response.getRandomSongs().getSongs())
                                : Collections.<Child>emptyList();
                        if (songs.isEmpty()) {
                            future.set(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE));
                            return;
                        }
                        setMixFirstTrack(future, songs.get(0), mixType, count);
                    }
                });
    }

    private void setMixFirstTrack(SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future, Child firstTrack, String mixType, int count) {
        Log.d(TAG, "MadeForYou: First track: " + firstTrack.getTitle());
        setChildrenMetadata(Collections.singletonList(firstTrack));
        // parent_id lleva el tipo de mezcla para que TracksChangedExtension la complete.
        MediaItem mediaItem = MappingUtil.mapMediaItem(firstTrack,
                ConstantsAA.MADE_FOR_YOU_SOURCE + "[" + count + "]" + mixType);
        future.set(LibraryResult.ofItemList(ImmutableList.of(mediaItem), null));
    }

    // ─────────────────────────────────────────────────────────────
    // Inicio, Biblioteca y filas de acción
    // ─────────────────────────────────────────────────────────────

    // Pantallas que necesitan varias peticiones: se hacen seguidas en este hilo.
    private static final ExecutorService browseExecutor = Executors.newSingleThreadExecutor();

    // Clave de Android Auto para el estilo de un solo elemento (lista o cuadrícula).
    private static final String CONTENT_STYLE_SINGLE_ITEM = "android.media.browse.CONTENT_STYLE_SINGLE_ITEM_HINT";

    private static Bundle extrasOf(MediaItem item) {
        return item.mediaMetadata.extras != null ? new Bundle(item.mediaMetadata.extras) : new Bundle();
    }

    private static MediaItem withExtras(MediaItem item, Bundle extras) {
        return item.buildUpon().setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(extras).build()).build();
    }

    /** Pone el elemento bajo un título de grupo (los del mismo título deben ir seguidos). */
    static MediaItem withGroup(MediaItem item, String title) {
        Bundle extras = extrasOf(item);
        extras.putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, title);
        return withExtras(item, extras);
    }

    private static MediaItem asListRow(MediaItem item) {
        Bundle extras = extrasOf(item);
        extras.putInt(CONTENT_STYLE_SINGLE_ITEM, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM);
        return withExtras(item, extras);
    }

    /** Elemento que suena al tocarlo; lo resuelve MediaLibrarySessionCallback por su id. */
    private MediaItem createAction(String title, @Nullable String subtitle, String id, Uri artworkUri, boolean listRow) {
        MediaMetadata mediaMetadata = new MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(subtitle)
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
                .setArtworkUri(artworkUri)
                .build();
        MediaItem item = new MediaItem.Builder()
                .setMediaId(id)
                .setMediaMetadata(mediaMetadata)
                .setUri("")
                .build();
        return listRow ? asListRow(item) : item;
    }

    /**
     * Antepone a una lista de canciones las filas "Reproducir" (si hay id) y "Aleatorio". Las filas
     * no llevan dirección: no entran en la lista guardada para reproducir desde una canción.
     */
    public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> withActions(
            ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> songs,
            @Nullable String playId,
            String shuffleId) {
        return com.google.common.util.concurrent.Futures.transform(songs, result -> {
            if (result == null || result.value == null || result.value.isEmpty()) return result;
            List<MediaItem> items = new ArrayList<>();
            if (playId != null) {
                items.add(createAction(getString(R.string.aa_play), null, playId, iconUri(R.drawable.ic_aa_action_play), true));
            }
            items.add(createAction(getString(R.string.aa_shuffle), null, shuffleId, iconUri(R.drawable.ic_aa_action_shuffle), true));
            items.addAll(result.value);
            return LibraryResult.ofItemList(ImmutableList.copyOf(items), result.params);
        }, com.google.common.util.concurrent.MoreExecutors.directExecutor());
    }

    // Petición síncrona (solo fuera del hilo principal): respuesta válida o null.
    @Nullable
    private static SubsonicResponse fetch(Call<ApiResponse> call) {
        try {
            return okResponseOrNull(withTimeout(call).execute());
        } catch (Exception e) {
            Log.w(TAG, "Petición fallida: " + e.getMessage());
            return null;
        }
    }

    private static List<AlbumID3> albumList(String type, int size) {
        SubsonicResponse response = fetch(App.getSubsonicClientInstance(false)
                .getAlbumSongListClient()
                .getAlbumList2(type, size, 0, null, null));
        if (response == null) return null;
        return response.getAlbumList2() != null ? orEmpty(response.getAlbumList2().getAlbums()) : Collections.emptyList();
    }

    /**
     * Inicio, con las secciones del inicio del móvil: Seguir escuchando, Tus mezclas y Añadido
     * recientemente. Todo suena al tocarlo. Una sección que falla se omite; si fallan todas, error.
     */
    public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> getHome() {
        final SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future = SettableFuture.create();
        browseExecutor.execute(() -> {
            try {
                List<AlbumID3> recent = albumList("recent", ConstantsAA.HOME_ALBUMS_PER_SECTION);
                List<AlbumID3> frequent = albumList("frequent", ConstantsAA.NUMBER_OF_DISPLAYED_ALBUMS);
                List<AlbumID3> newest = albumList("newest", ConstantsAA.HOME_ALBUMS_PER_SECTION);
                if (recent == null && frequent == null && newest == null) {
                    future.setException(new IllegalStateException("Inicio: el servidor no responde"));
                    return;
                }

                List<MediaItem> items = new ArrayList<>();
                String continueTitle = getString(R.string.aa_continue_listening);
                for (AlbumID3 album : orEmpty(recent)) {
                    items.add(withGroup(playableAlbum(album), continueTitle));
                }

                String mixesTitle = getString(R.string.home_section_mixes);
                items.add(withGroup(createAction(getString(R.string.home_mix_favorites_title), null,
                        ConstantsAA.SHUFFLE_STARRED, iconUri(R.drawable.ic_aa_lib_favorites), false), mixesTitle));
                items.add(withGroup(createAction(getString(R.string.home_mix_discovery_title), null,
                        ConstantsAA.MIX_DISCOVERY, iconUri(R.drawable.ic_aa_mix_discovery), false), mixesTitle));
                for (AlbumID3 album : artistMixSources(frequent, recent)) {
                    String artist = album.getArtist() != null ? album.getArtist() : "";
                    items.add(withGroup(createAction(
                            App.getContext().getString(R.string.home_mix_artist_title, artist),
                            artist,
                            ConstantsAA.INSTANTMIX_SOURCE + "[" + SimilarRadio.BATCH + "]" + album.getArtistId(),
                            coverOrIcon(album.getCoverArtId(), R.drawable.ic_aa_artists),
                            false), mixesTitle));
                }

                String newestTitle = getString(R.string.home_title_recently_added);
                for (AlbumID3 album : orEmpty(newest)) {
                    items.add(withGroup(playableAlbum(album), newestTitle));
                }

                future.set(itemsResult(items));
            } catch (Exception e) {
                future.setException(e);
            }
        });
        return future;
    }

    private MediaItem playableAlbum(AlbumID3 album) {
        return createAlbum(album.getName(), album.getArtist(), album.getGenre(),
                ConstantsAA.PLAY_ALBUM + album.getId(), true, album.getCoverArtId());
    }

    private static Uri coverOrIcon(@Nullable String coverArtId, int iconRes) {
        return (coverArtId != null && !coverArtId.isEmpty())
                ? AlbumArtContentProvider.contentUri(coverArtId)
                : iconUri(iconRes);
    }

    // Un álbum por artista, de los más escuchados y luego de los recientes, sin recopilatorios
    // (mismo criterio que el inicio del móvil).
    static List<AlbumID3> artistMixSources(@Nullable List<AlbumID3> frequent, @Nullable List<AlbumID3> recent) {
        List<AlbumID3> picked = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (List<AlbumID3> source : java.util.Arrays.asList(frequent, recent)) {
            if (source == null) continue;
            for (AlbumID3 album : source) {
                if (picked.size() >= ConstantsAA.HOME_ARTIST_MIXES) return picked;
                String artistId = album.getArtistId();
                if (artistId == null || artistId.isEmpty()) continue;
                if (Boolean.TRUE.equals(album.isCompilation()) || SimilarRadio.isVariousArtists(album.getArtist())) continue;
                if (seen.add(artistId)) picked.add(album);
            }
        }
        return picked;
    }

    /** Letra de grupo de un nombre: primera letra sin tilde, en mayúscula; si no es letra, "#". */
    static String groupLetter(@Nullable String name) {
        if (name == null || name.isEmpty()) return "#";
        String first = java.text.Normalizer.normalize(name.substring(0, 1), java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
        if (first.isEmpty() || !Character.isLetter(first.charAt(0))) return "#";
        return first.toUpperCase(java.util.Locale.ROOT);
    }

    private static String sortKey(AlbumID3 album) {
        String key = album.getSortName() != null && !album.getSortName().isEmpty() ? album.getSortName() : album.getName();
        return key != null ? key : "";
    }

    /** Artistas: favoritos arriba y después todos, agrupados por la letra del servidor. */
    public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> getArtistsGrouped(String prefix) {
        final SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future = SettableFuture.create();
        browseExecutor.execute(() -> {
            try {
                SubsonicResponse starred = fetch(App.getSubsonicClientInstance(false).getAlbumSongListClient().getStarred2());
                SubsonicResponse all = fetch(App.getSubsonicClientInstance(false).getBrowsingClient().getArtists());
                if (all == null) {
                    future.set(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE));
                    return;
                }

                List<MediaItem> items = new ArrayList<>();
                List<ArtistID3> favorites = new ArrayList<>(starred != null && starred.getStarred2() != null
                        ? orEmpty(starred.getStarred2().getArtists()) : Collections.<ArtistID3>emptyList());
                favorites.sort((a, b) -> String.valueOf(a.getName()).compareToIgnoreCase(String.valueOf(b.getName())));
                String favoritesTitle = getString(R.string.aa_favorites_group);
                for (ArtistID3 artist : firstItems(favorites, ConstantsAA.MAX_ITEMS)) {
                    items.add(withGroup(createArtist(artist.getName(), prefix + artist.getId(), artist.getCoverArtId()), favoritesTitle));
                }

                int count = 0;
                List<IndexID3> indices = all.getArtists() != null ? orEmpty(all.getArtists().getIndices()) : Collections.<IndexID3>emptyList();
                for (IndexID3 index : indices) {
                    for (ArtistID3 artist : orEmpty(index.getArtists())) {
                        if (count++ >= ConstantsAA.MAX_ITEMS) break;
                        // La letra la da el servidor (ya ordena y agrupa, con sus artículos ignorados).
                        String letter = index.getName() != null && !index.getName().isEmpty()
                                ? index.getName() : groupLetter(artist.getName());
                        items.add(withGroup(createArtist(artist.getName(), prefix + artist.getId(), artist.getCoverArtId()),
                                letter));
                    }
                }
                future.set(itemsResult(items));
            } catch (Exception e) {
                future.setException(e);
            }
        });
        return future;
    }

    /** Álbumes: favoritos arriba y después todos de la A a la Z, agrupados por letra. */
    public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> getAlbumsGrouped(String prefix) {
        final SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future = SettableFuture.create();
        browseExecutor.execute(() -> {
            try {
                SubsonicResponse starred = fetch(App.getSubsonicClientInstance(false).getAlbumSongListClient().getStarred2());
                List<AlbumID3> all = albumList("alphabeticalByName", ConstantsAA.MAX_ITEMS);
                if (all == null) {
                    future.set(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE));
                    return;
                }

                List<MediaItem> items = new ArrayList<>();
                List<AlbumID3> favorites = starred != null && starred.getStarred2() != null
                        ? orEmpty(starred.getStarred2().getAlbums()) : Collections.<AlbumID3>emptyList();
                String favoritesTitle = getString(R.string.aa_favorites_group);
                for (MediaItem item : createAlbums(firstItems(favorites, ConstantsAA.MAX_ITEMS), prefix)) {
                    items.add(withGroup(item, favoritesTitle));
                }
                // Android Auto solo agrupa elementos seguidos: se ordena por letra y nombre aquí, por
                // si el orden del servidor (artículos, nombre de ordenación) separa una letra.
                List<AlbumID3> sorted = new ArrayList<>(all);
                sorted.sort((a, b) -> {
                    int byLetter = groupLetter(sortKey(a)).compareTo(groupLetter(sortKey(b)));
                    return byLetter != 0 ? byLetter : sortKey(a).compareToIgnoreCase(sortKey(b));
                });
                for (AlbumID3 album : sorted) {
                    items.add(withGroup(createAlbum(album.getName(), album.getArtist(), album.getGenre(),
                            prefix + album.getId(), false, album.getCoverArtId()), groupLetter(sortKey(album))));
                }
                future.set(itemsResult(items));
            } catch (Exception e) {
                future.setException(e);
            }
        });
        return future;
    }

    /** Canciones de un artista (hasta 20 álbumes), para su "Aleatorio". */
    public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> getArtistSongs(String artistId) {
        final SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future = SettableFuture.create();
        browseExecutor.execute(() -> {
            try {
                SubsonicResponse response = fetch(App.getSubsonicClientInstance(false).getBrowsingClient().getArtist(artistId));
                ArtistWithAlbumsID3 artist = response != null ? response.getArtist() : null;
                if (artist == null) {
                    future.set(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE));
                    return;
                }
                List<Child> songs = new ArrayList<>();
                for (AlbumID3 album : firstItems(orEmpty(artist.getAlbums()), ConstantsAA.ARTIST_SHUFFLE_MAX_ALBUMS)) {
                    SubsonicResponse albumResponse = fetch(App.getSubsonicClientInstance(false).getBrowsingClient().getAlbum(album.getId()));
                    if (albumResponse != null && albumResponse.getAlbum() != null) {
                        songs.addAll(orEmpty(albumResponse.getAlbum().getSongs()));
                    }
                }
                future.set(songsResult(firstItems(songs, ConstantsAA.MAX_ITEMS), false, null));
            } catch (Exception e) {
                future.setException(e);
            }
        });
        return future;
    }

    // ─────────────────────────────────────────────────────────────
    // Búsqueda
    // ─────────────────────────────────────────────────────────────

    public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> search(String query, String albumPrefix, String artistPrefix) {
        final SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future = SettableFuture.create();

        withTimeout(App.getSubsonicClientInstance(false)
                .getSearchingClient()
                .search3(query, 20, 0, 20, 0, 20, 0))
                .enqueue(new BrowseCallback(future) {
                    @Override
                    void onOk(@NonNull SubsonicResponse response) {
                        SearchResult3 result = response.getSearchResult3();
                        mappingExecutor.execute(() -> {
                            try {
                                List<MediaItem> mediaItems = new ArrayList<>();
                                if (result != null) {
                                    for (ArtistID3 artist : orEmpty(result.getArtists())) {
                                        mediaItems.add(createArtist(artist.getName(), artistPrefix + artist.getId(), artist.getCoverArtId()));
                                    }
                                    mediaItems.addAll(createAlbums(orEmpty(result.getAlbums()), albumPrefix));
                                    List<Child> songs = orEmpty(result.getSongs());
                                    setChildrenMetadata(songs);
                                    mediaItems.addAll(mapSongs(songs, null));
                                }
                                future.set(itemsResult(mediaItems));
                            } catch (RuntimeException e) {
                                future.setException(e);
                            }
                        });
                    }
                });

        return future;
    }

    /** Canciones para "Ok Google, pon …". */
    public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> searchSongs(String query) {
        final SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future = SettableFuture.create();

        withTimeout(App.getSubsonicClientInstance(false)
                .getSearchingClient()
                .search3(query, VOICE_SEARCH_SONGS, 0, 0, 0, 0, 0))
                .enqueue(new BrowseCallback(future) {
                    @Override
                    void onOk(@NonNull SubsonicResponse response) {
                        List<Child> songs = response.getSearchResult3() != null
                                ? orEmpty(response.getSearchResult3().getSongs())
                                : Collections.<Child>emptyList();
                        setSongs(future, songs);
                    }
                });

        return future;
    }

    // ─────────────────────────────────────────────────────────────
    // Géneros
    // ─────────────────────────────────────────────────────────────

    public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> getGenres(String prefix) {
        final SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future = SettableFuture.create();

        withTimeout(App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getGenres())
                .enqueue(new BrowseCallback(future) {
                    @Override
                    void onOk(@NonNull SubsonicResponse response) {
                        List<Genre> genres = new ArrayList<>(response.getGenres() != null
                                ? orEmpty(response.getGenres().getGenres())
                                : Collections.<Genre>emptyList());
                        genres.sort((g1, g2) -> {
                            String name1 = g1.getGenre() != null ? g1.getGenre() : "";
                            String name2 = g2.getGenre() != null ? g2.getGenre() : "";
                            return name1.compareToIgnoreCase(name2);
                        });

                        List<MediaItem> mediaItems = new ArrayList<>();
                        // Cada género suena al tocarlo: canciones suyas al azar.
                        for (Genre genre : genres) {
                            if (genre.getGenre() == null || genre.getGenre().isEmpty()) continue;
                            mediaItems.add(createAction(genre.getGenre(), null, prefix + genre.getGenre(),
                                    iconUri(R.drawable.ic_aa_action_shuffle), true));
                        }

                        future.set(itemsResult(mediaItems));
                    }
                });

        return future;
    }

    public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> getSongsByGenre(String genre, int count) {
        final SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future = SettableFuture.create();

        withTimeout(App.getSubsonicClientInstance(false)
                .getAlbumSongListClient()
                .getSongsByGenre(genre, count, 0))
                .enqueue(new BrowseCallback(future) {
                    @Override
                    void onOk(@NonNull SubsonicResponse response) {
                        List<Child> songs = response.getSongsByGenre() != null
                                ? orEmpty(response.getSongsByGenre().getSongs())
                                : Collections.<Child>emptyList();
                        setSongs(future, songs);
                    }
                });

        return future;
    }

    // ─────────────────────────────────────────────────────────────
    // Tabla de la sesión: lo mostrado en Android Auto, para resolver lo que se toca
    // ─────────────────────────────────────────────────────────────

    private static long nextTimestamp() {
        return lastTimestamp.updateAndGet(previous -> Math.max(previous + 1, System.currentTimeMillis()));
    }

    @OptIn(markerClass = UnstableApi.class)
    public void setChildrenMetadata(List<Child> children) {
        long timestamp = nextTimestamp();
        List<SessionMediaItem> sessionMediaItems = new ArrayList<>();

        for (Child child : children) {
            if (child == null) continue;
            SessionMediaItem sessionMediaItem = new SessionMediaItem(child);
            sessionMediaItem.setTimestamp(timestamp);
            sessionMediaItems.add(sessionMediaItem);
        }

        insertAll(sessionMediaItems);
    }

    @OptIn(markerClass = UnstableApi.class)
    public void setInternetRadioStationsMetadata(List<InternetRadioStation> internetRadioStations) {
        long timestamp = nextTimestamp();
        List<SessionMediaItem> sessionMediaItems = new ArrayList<>();

        for (InternetRadioStation internetRadioStation : internetRadioStations) {
            SessionMediaItem sessionMediaItem = new SessionMediaItem(internetRadioStation);
            sessionMediaItem.setTimestamp(timestamp);
            sessionMediaItems.add(sessionMediaItem);
        }

        insertAll(sessionMediaItems);
    }

    private void insertAll(List<SessionMediaItem> sessionMediaItems) {
        if (sessionMediaItems.isEmpty()) return;
        sessionDbExecutor.execute(() -> {
            try {
                sessionMediaItemDao.insertAll(sessionMediaItems);
            } catch (RuntimeException e) {
                Log.w(TAG, "No se pudo guardar la lista de la sesión: " + e.getMessage());
            }
        });
    }

    // Bloquea hasta tener la fila: no se llama desde el hilo principal.
    @Nullable
    public SessionMediaItem getSessionMediaItem(String id) {
        Callable<SessionMediaItem> query = () -> sessionMediaItemDao.get(id);
        return querySession(query);
    }

    // La lista guardada con esa marca, en su orden. No se llama desde el hilo principal.
    public List<MediaItem> getMetadatas(long timestamp) {
        Callable<List<SessionMediaItem>> query = () -> sessionMediaItemDao.get(timestamp);
        List<SessionMediaItem> sessionMediaItems = querySession(query);
        List<MediaItem> mediaItems = new ArrayList<>();
        if (sessionMediaItems == null) return mediaItems;

        for (SessionMediaItem sessionMediaItem : sessionMediaItems) {
            try {
                mediaItems.add(sessionMediaItem.getMediaItem());
            } catch (RuntimeException e) {
                Log.w(TAG, "Fila de la sesión omitida: " + sessionMediaItem.getId());
            }
        }

        return mediaItems;
    }

    @Nullable
    private static <T> T querySession(Callable<T> query) {
        try {
            return sessionDbExecutor.submit(query).get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (ExecutionException e) {
            Log.w(TAG, "Consulta de la sesión fallida: " + e.getMessage());
            return null;
        }
    }

    public void deleteMetadata() {
        sessionDbExecutor.execute(() -> {
            try {
                sessionMediaItemDao.deleteAll();
            } catch (RuntimeException e) {
                Log.w(TAG, "No se pudo vaciar la tabla de la sesión: " + e.getMessage());
            }
        });
    }
}
