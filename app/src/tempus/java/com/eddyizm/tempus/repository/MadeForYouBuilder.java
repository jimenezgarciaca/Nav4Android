package com.eddyizm.tempus.repository;

import static com.eddyizm.tempus.service.MediaManager.appendContext;
import static com.eddyizm.tempus.util.Preferences.getServerId;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;
import androidx.media3.common.util.Log;
import androidx.media3.common.util.UnstableApi;

import com.eddyizm.tempus.App;
import com.eddyizm.tempus.database.AppDatabase;
import com.eddyizm.tempus.database.dao.ChronologyDao;
import com.eddyizm.tempus.model.Chronology;
import com.eddyizm.tempus.service.MediaManager;
import com.eddyizm.tempus.subsonic.base.ApiResponse;
import com.eddyizm.tempus.subsonic.models.AlbumID3;
import com.eddyizm.tempus.subsonic.models.ArtistID3;
import com.eddyizm.tempus.subsonic.models.Child;
import com.eddyizm.tempus.util.ConstantsAA;
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;
import com.google.common.util.concurrent.SettableFuture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

@UnstableApi
public class MadeForYouBuilder {

    private static final String TAG = "MadeForYouBuilder";
    private final AutomotiveRepository repository;
    private final ChronologyDao chronologyDao = AppDatabase.getInstance().chronologyDao();
    private final AtomicBoolean isRunning = new AtomicBoolean(false);
    private final Random random = new Random();
    private enum MixStep { RECENT, STARRED_ARTIST }
    private static final int MAX_CYCLES = 100; // safetyBreak

    public MadeForYouBuilder(AutomotiveRepository repository) {
        this.repository = repository;
    }

    private static List<AlbumID3> albumsOf(Response<ApiResponse> response) {
        if (response.isSuccessful()
                && response.body() != null
                && response.body().getSubsonicResponse().getAlbumList2() != null
                && response.body().getSubsonicResponse().getAlbumList2().getAlbums() != null) {
            return new ArrayList<>(response.body().getSubsonicResponse().getAlbumList2().getAlbums());
        }
        return new ArrayList<>();
    }

    /**
     * Builds the rest of the MadeForYou mix in background and enqueues it.
     * Called from TracksChangedExtension.handle() when only the first track of the mix is queued
     * and the current item has parent_id starting with AA_MADE_FOR_YOU_SOURCE.
     *
     * @param mixType       AA_QUICKMIX_ID, AA_MYMIX_ID or AA_DISCOVERYMIX_ID
     * @param usedTrackId   The ID of the first track already playing, to avoid duplicate
     * @param count         Total number of tracks to add (INSTANT_MIX_MAX_TRACKS - 1)
     * @param queueTarget   Where the finished mix is added to the queue
     */
    public void buildAndEnqueue(
            String mixType,
            String usedTrackId,
            int count,
            MediaManager.QueueTarget queueTarget) {

        if (!isRunning.compareAndSet(false, true)) {
            Log.d(TAG, mixType + " Build already running, skipping");
            return;
        }

        Log.d(TAG, mixType + " Building remaining " + count + " tracks");

        // QUICK_MIX : only recent albums needed
        if (mixType.equals(ConstantsAA.QUICKMIX_ID)) {
            App.getSubsonicClientInstance(false)
                    .getAlbumSongListClient()
                    .getAlbumList2("recent", ConstantsAA.NUMBER_OF_RECENT_ALBUMS_FOR_MIX, 0, null, null)
                    .enqueue(new Callback<ApiResponse>() {
                        @Override
                        public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                            List<AlbumID3> recentAlbums = albumsOf(response);
                            Log.d(TAG, mixType + " recent albums loaded: " + recentAlbums.size());

                            if (recentAlbums.isEmpty()) {
                                Log.w(TAG, mixType + " no recent albums");
                                fallbackToRandomSongs(count, usedTrackId, queueTarget);
                                return;
                            }

                            Set<String> usedTrackIds = new HashSet<>();
                            usedTrackIds.add(usedTrackId);
                            Collections.shuffle(recentAlbums, random);

                            runMixStep(1,
                                    recentAlbums, Collections.emptyList(),
                                    0, 0,
                                    new ArrayList<>(), usedTrackIds,
                                    count, mixType, Collections.emptySet(), queueTarget);
                        }

                        @Override
                        public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {
                            Log.e(TAG, mixType + " network failure: " + t.getMessage());
                            isRunning.set(false);
                        }
                    });
            return;
        }

        // MY_MIX and DISCOVERY_MIX : fetch recent albums, starred artists and recent track IDs in parallel
        SettableFuture<List<AlbumID3>> recentAlbumsFuture = SettableFuture.create();
        SettableFuture<List<ArtistID3>> starredArtistsFuture = SettableFuture.create();
        SettableFuture<Set<String>> recentTrackIdsFuture = SettableFuture.create();

        App.getSubsonicClientInstance(false)
                .getAlbumSongListClient()
                .getAlbumList2("recent", ConstantsAA.NUMBER_OF_RECENT_ALBUMS_FOR_MIX, 0, null, null)
                .enqueue(new Callback<ApiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                        recentAlbumsFuture.set(albumsOf(response));
                    }
                    @Override
                    public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {
                        Log.e(TAG, mixType + " Failed to fetch recent albums: " + t.getMessage());
                        recentAlbumsFuture.set(Collections.emptyList());
                    }
                });

        App.getSubsonicClientInstance(false)
                .getAlbumSongListClient()
                .getStarred2()
                .enqueue(new Callback<ApiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                        if (response.isSuccessful()
                                && response.body() != null
                                && response.body().getSubsonicResponse().getStarred2() != null
                                && response.body().getSubsonicResponse().getStarred2().getArtists() != null) {
                            starredArtistsFuture.set(response.body().getSubsonicResponse().getStarred2().getArtists());
                        } else {
                            starredArtistsFuture.set(Collections.emptyList());
                        }
                    }
                    @Override
                    public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {
                        Log.e(TAG, mixType + " Failed to fetch starred: " + t.getMessage());
                        starredArtistsFuture.set(Collections.emptyList());
                    }
                });

        // Load recent track IDs for Discovery Mix filtering. El observador se quita del mismo
        // LiveData que se observa: quitarlo de otro lo dejaba registrado para siempre.
        final LiveData<List<Chronology>> lastPlayed =
                chronologyDao.getLastPlayed(getServerId(), ConstantsAA.NUMBER_OF_RECENT_TRACKS_FOR_MIX);
        lastPlayed.observeForever(new Observer<List<Chronology>>() {
            @Override
            public void onChanged(List<Chronology> chronology) {
                lastPlayed.removeObserver(this);
                Set<String> ids = new HashSet<>();
                if (chronology != null) {
                    for (Chronology c : chronology) ids.add(c.getId());
                }
                recentTrackIdsFuture.set(ids);
            }
        });

        ListenableFuture<Void> phase1Future = Futures.whenAllSucceed(
                recentAlbumsFuture, starredArtistsFuture, recentTrackIdsFuture).call(() -> {

            List<AlbumID3> recentAlbums = new ArrayList<>(Futures.getDone(recentAlbumsFuture));
            List<ArtistID3> starredArtists = new ArrayList<>(Futures.getDone(starredArtistsFuture));

            Set<String> recentTracks = Futures.getDone(recentTrackIdsFuture);

            Log.d(TAG, mixType + " recent=" + recentAlbums.size()
                    + " starredArtists=" + starredArtists.size()
                    + " recentTracks=" + recentTracks.size());

            if (recentAlbums.isEmpty() && starredArtists.isEmpty()) {
                Log.w(TAG, mixType + " No context available, falling back to random songs");
                fallbackToRandomSongs(count, usedTrackId, queueTarget);
                return null;
            }

            Set<String> usedTrackIds = new HashSet<>();
            usedTrackIds.add(usedTrackId);

            Collections.shuffle(recentAlbums, random);
            Collections.shuffle(starredArtists, random);

            runMixStep(1,
                    recentAlbums, starredArtists,
                    0, 0,
                    new ArrayList<>(), usedTrackIds,
                    count, mixType, recentTracks, queueTarget);

            return null;
        }, MoreExecutors.directExecutor());

        Futures.addCallback(phase1Future, new FutureCallback<Void>() {
            @Override public void onSuccess(Void result) {}
            @Override public void onFailure(@NonNull Throwable t) {
                Log.e(TAG, mixType + " Phase 1 error: " + t.getMessage());
                isRunning.set(false);
            }
        }, MoreExecutors.directExecutor());
    }

    /**
     * Returns the next MixStep based on current cycleIndex and mode, and reshuffles
     * source lists when a cycle completes.

     * QUICK_MIX:     cycle of 2 — recent[0], recent[1], then reshuffle
     * MY_MIX:        cycle of 4 — recent, starred artist × 2, then reshuffle
     * DISCOVERY_MIX: same cycle as MY_MIX, similar songs handled separately
     */
    private MixStep getNextStep(
            int cycleIndex,
            String mixType,
            List<AlbumID3> recentAlbums,
            List<ArtistID3> starredArtists) {

        if (mixType.equals(ConstantsAA.QUICKMIX_ID)) {
            // cycle of 2: recent[0] → recent[1] → shuffle → repeat
            if (cycleIndex % 2 == 0) {
                Log.d(TAG, mixType + " Shuffle collections");
                Collections.shuffle(recentAlbums, random);
            }
            return MixStep.RECENT;
        }

        // MY_MIX and DISCOVERY_MIX: cycle of 4
        // Recent → STARRED → Recent → STARRED → shuffle → repeat
        int posInCycle = cycleIndex % 4;
        if (posInCycle == 0) {
            Log.d(TAG, mixType + " Shuffle collections");
            Collections.shuffle(recentAlbums, random);
            Collections.shuffle(starredArtists, random);
        }
        return (posInCycle == 0 || posInCycle == 2) ? MixStep.RECENT : MixStep.STARRED_ARTIST;
    }

    /**
     * Recursively builds the MadeForYou mix by cycling through steps based on the selected mode.
     * When complete, adds the mix to the queue.

     * Recursion depth is bounded by count.
     */
    private void runMixStep(
            int cycleIndex,
            List<AlbumID3> recentAlbums,
            List<ArtistID3> starredArtists,
            int recentIdx, int starredArtistIdx,
            List<Child> mixTracks, Set<String> usedTrackIds,
            int count, String mixType,
            Set<String> recentTrackIds,
            MediaManager.QueueTarget queueTarget) {

        if (mixTracks.size() >= count) {
            enqueueMix(mixTracks, mixType, queueTarget);
            return;
        }

        if (cycleIndex > MAX_CYCLES) {
            Log.w(TAG, mixType + " Safety break reached, finalizing with " + mixTracks.size() + " tracks");
            enqueueMix(mixTracks, mixType, queueTarget);
            return;
        }

        MixStep currentStep = getNextStep(cycleIndex, mixType, recentAlbums, starredArtists);

        switch (currentStep) {
            case RECENT:
                if (!recentAlbums.isEmpty()) {
                    AlbumID3 album = recentAlbums.get(recentIdx % recentAlbums.size());
                    Log.d(TAG, mixType + " Step RECENT cycle=" + cycleIndex + ": " + album.getName());
                    fetchTrackThenSimilar(album.getId(), MixStep.RECENT,
                            cycleIndex + 1,
                            recentAlbums, starredArtists,
                            recentIdx + 1, starredArtistIdx,
                            mixTracks, usedTrackIds, count, mixType,
                            recentTrackIds, queueTarget);
                } else {
                    Log.d(TAG, mixType + " Step RECENT: no recent albums, skipping");
                    runMixStep(cycleIndex + 1,
                            recentAlbums, starredArtists,
                            recentIdx, starredArtistIdx,
                            mixTracks, usedTrackIds, count, mixType,
                            recentTrackIds, queueTarget);
                }
                break;

            case STARRED_ARTIST:
                if (!starredArtists.isEmpty()) {
                    ArtistID3 artist = starredArtists.get(starredArtistIdx % starredArtists.size());
                    Log.d(TAG, mixType + " Step STARRED_ARTIST cycle=" + cycleIndex + ": " + artist.getName());
                    App.getSubsonicClientInstance(false)
                            .getBrowsingClient()
                            .getArtist(artist.getId())
                            .enqueue(new Callback<ApiResponse>() {
                                @Override
                                public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                                    List<AlbumID3> artistAlbums = null;
                                    if (response.isSuccessful()
                                            && response.body() != null
                                            && response.body().getSubsonicResponse().getArtist() != null) {
                                        artistAlbums = response.body().getSubsonicResponse().getArtist().getAlbums();
                                    }
                                    if (artistAlbums != null && !artistAlbums.isEmpty()) {
                                        AlbumID3 album = artistAlbums.get(random.nextInt(artistAlbums.size()));
                                        Log.d(TAG, mixType + " Artist " + artist.getName() + " albums " + album.getName());
                                        fetchTrackThenSimilar(album.getId(), MixStep.STARRED_ARTIST,
                                                cycleIndex + 1,
                                                recentAlbums, starredArtists,
                                                recentIdx, starredArtistIdx + 1,
                                                mixTracks, usedTrackIds, count, mixType,
                                                recentTrackIds, queueTarget);
                                    } else {
                                        Log.w(TAG, mixType + " Artist " + artist.getName() + " returned no albums, skipping");
                                        runMixStep(cycleIndex + 1,
                                                recentAlbums, starredArtists,
                                                recentIdx, starredArtistIdx + 1,
                                                mixTracks, usedTrackIds, count, mixType,
                                                recentTrackIds, queueTarget);
                                    }
                                }
                                @Override
                                public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {
                                    Log.e(TAG, mixType + " Failed to fetch artist albums: " + t.getMessage());
                                    runMixStep(cycleIndex + 1,
                                            recentAlbums, starredArtists,
                                            recentIdx, starredArtistIdx + 1,
                                            mixTracks, usedTrackIds, count, mixType,
                                            recentTrackIds, queueTarget);
                                }
                            });
                } else {
                    Log.d(TAG, mixType + " Step STARRED_ARTIST: no starred artists, skipping");
                    runMixStep(cycleIndex + 1,
                            recentAlbums, starredArtists,
                            recentIdx, starredArtistIdx,
                            mixTracks, usedTrackIds, count, mixType,
                            recentTrackIds, queueTarget);
                }
                break;
        }
    }

    /**
     * Fetches tracks from an album, picks one unused track, adds it to the mix,
     * then attempts to fetch one similar song (DISCOVERY_MIX only) before continuing.

     * @param albumId   Album to fetch tracks from
     * @param fromStep  The step that triggered this fetch, for the log
     * @param mixType   Controls whether similar songs are fetched after each track
     */
    private void fetchTrackThenSimilar(
            String albumId,
            MixStep fromStep,
            int cycleIndex,
            List<AlbumID3> recentAlbums,
            List<ArtistID3> starredArtists,
            int recentIdx, int starredArtistIdx,
            List<Child> mixTracks, Set<String> usedTrackIds,
            int count, String mixType,
            Set<String> recentTrackIds,
            MediaManager.QueueTarget queueTarget) {

        App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getAlbum(albumId)
                .enqueue(new Callback<ApiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                        String songIdForSimilar = null;

                        if (response.isSuccessful()
                                && response.body() != null
                                && response.body().getSubsonicResponse().getAlbum() != null
                                && response.body().getSubsonicResponse().getAlbum().getSongs() != null) {

                            List<Child> songs = new ArrayList<>(response.body().getSubsonicResponse().getAlbum().getSongs());
                            Collections.shuffle(songs, random);

                            for (Child candidate : songs) {
                                if (!usedTrackIds.contains(candidate.getId())) {
                                    mixTracks.add(candidate);
                                    usedTrackIds.add(candidate.getId());
                                    songIdForSimilar = candidate.getId();
                                    Log.d(TAG, mixType + " Added " + fromStep + " / track ["
                                            + mixTracks.size() + "/" + count + "] " + candidate.getTitle());
                                    break;
                                }
                            }
                        } else {
                            Log.w(TAG, mixType + " Album " + albumId + " skipped (empty or failed)");
                        }

                        if (mixTracks.size() >= count) {
                            enqueueMix(mixTracks, mixType, queueTarget);
                            return;
                        }

                        // Similar songs only for DISCOVERY_MIX
                        handleSimilarSongs(songIdForSimilar,
                                cycleIndex,
                                recentAlbums, starredArtists,
                                recentIdx, starredArtistIdx,
                                mixTracks, usedTrackIds, count, mixType,
                                recentTrackIds, queueTarget);
                    }

                    @Override
                    public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {
                        Log.e(TAG, mixType + " Album fetch failed for " + albumId + ": " + t.getMessage());
                        runMixStep(cycleIndex,
                                recentAlbums, starredArtists,
                                recentIdx, starredArtistIdx,
                                mixTracks, usedTrackIds, count, mixType,
                                recentTrackIds, queueTarget);
                    }
                });
    }

    /**
     * Attempts to fetch one similar song (DISCOVERY_MIX only) and add it to the mix,
     * then continues the mix cycle.
     *
     * @param songIdForSimilar  The song ID to base the similar search on, null if no track was added
     */
    private void handleSimilarSongs(
            String songIdForSimilar,
            int cycleIndex,
            List<AlbumID3> recentAlbums,
            List<ArtistID3> starredArtists,
            int recentIdx, int starredArtistIdx,
            List<Child> mixTracks, Set<String> usedTrackIds,
            int count, String mixType,
            Set<String> recentTrackIds,
            MediaManager.QueueTarget queueTarget) {

        if (!mixType.equals(ConstantsAA.DISCOVERYMIX_ID) || songIdForSimilar == null) {
            runMixStep(cycleIndex,
                    recentAlbums, starredArtists,
                    recentIdx, starredArtistIdx,
                    mixTracks, usedTrackIds, count, mixType,
                    recentTrackIds, queueTarget);
            return;
        }

        final String finalSongId = songIdForSimilar;
        App.getSubsonicClientInstance(false)
                .getBrowsingClient()
                .getSimilarSongs(finalSongId, 10)
                .enqueue(new Callback<ApiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                        if (response.isSuccessful()
                                && response.body() != null
                                && response.body().getSubsonicResponse().getSimilarSongs() != null
                                && response.body().getSubsonicResponse().getSimilarSongs().getSongs() != null) {

                            List<Child> similar = new ArrayList<>(
                                    response.body().getSubsonicResponse().getSimilarSongs().getSongs());
                            Collections.shuffle(similar, random);
                            for (Child candidate : similar) {
                                if (!usedTrackIds.contains(candidate.getId())
                                        && !recentTrackIds.contains(candidate.getId())) {
                                    mixTracks.add(candidate);
                                    usedTrackIds.add(candidate.getId());
                                    Log.d(TAG, mixType + " Added similar track ["
                                            + mixTracks.size() + "/" + count + "] " + candidate.getTitle());
                                    break;
                                }
                            }
                        } else {
                            Log.d(TAG, mixType + " No similar songs for song " + finalSongId);
                        }

                        if (mixTracks.size() >= count) {
                            enqueueMix(mixTracks, mixType, queueTarget);
                            return;
                        }

                        runMixStep(cycleIndex,
                                recentAlbums, starredArtists,
                                recentIdx, starredArtistIdx,
                                mixTracks, usedTrackIds, count, mixType,
                                recentTrackIds, queueTarget);
                    }

                    @Override
                    public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {
                        Log.e(TAG, mixType + " Similar songs fetch failed: " + t.getMessage());
                        runMixStep(cycleIndex,
                                recentAlbums, starredArtists,
                                recentIdx, starredArtistIdx,
                                mixTracks, usedTrackIds, count, mixType,
                                recentTrackIds, queueTarget);
                    }
                });
    }

    /**
     * Fallback when no context is available — enqueues random songs directly.
     */
    private void fallbackToRandomSongs(
            int count,
            String usedTrackId,
            MediaManager.QueueTarget queueTarget) {

        App.getSubsonicClientInstance(false)
                .getAlbumSongListClient()
                .getRandomSongs(count, null, null)
                .enqueue(new Callback<ApiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ApiResponse> call, @NonNull Response<ApiResponse> response) {
                        if (response.isSuccessful()
                                && response.body() != null
                                && response.body().getSubsonicResponse().getRandomSongs() != null
                                && response.body().getSubsonicResponse().getRandomSongs().getSongs() != null) {

                            List<Child> songs = new ArrayList<>(response.body().getSubsonicResponse().getRandomSongs().getSongs());
                            // exclude already playing track
                            songs.removeIf(child -> child == null || usedTrackId.equals(child.getId()));

                            Log.d(TAG, "Fallback random songs: " + songs.size());
                            repository.setChildrenMetadata(songs);
                            appendContext(queueTarget, songs);
                        } else {
                            Log.w(TAG, "Fallback random songs failed");
                        }
                        isRunning.set(false);
                    }

                    @Override
                    public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {
                        Log.e(TAG, "Fallback random songs network failure: " + t.getMessage());
                        isRunning.set(false);
                    }
                });
    }

    /**
     * Enqueues complete mix
     */
    private void enqueueMix(
            List<Child> mixTracks,
            String mixType,
            MediaManager.QueueTarget queueTarget) {
        Log.d(TAG, mixType + " complete with " + mixTracks.size() + " tracks, enqueuing");

        if(mixType.equals(ConstantsAA.DISCOVERYMIX_ID))
            Collections.shuffle(mixTracks, random);

        repository.setChildrenMetadata(mixTracks);
        appendContext(queueTarget, mixTracks);

        isRunning.set(false);
    }
}
