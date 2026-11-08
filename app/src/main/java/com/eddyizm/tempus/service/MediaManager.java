package com.eddyizm.tempus.service;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;
import androidx.media3.session.SessionCommand;
import androidx.media3.session.SessionResult;

import com.eddyizm.tempus.interfaces.MediaIndexCallback;
import com.eddyizm.tempus.model.Chronology;
import com.eddyizm.tempus.model.Queue;
import com.eddyizm.tempus.repository.ChronologyRepository;
import com.eddyizm.tempus.App;
import com.eddyizm.tempus.R;
import com.eddyizm.tempus.repository.QueueRepository;
import com.eddyizm.tempus.repository.SimilarRadio;
import com.eddyizm.tempus.repository.SongRepository;
import com.eddyizm.tempus.subsonic.models.Child;
import com.eddyizm.tempus.subsonic.models.InternetRadioStation;
import com.eddyizm.tempus.util.Constants;
import com.eddyizm.tempus.util.MappingUtil;
import com.eddyizm.tempus.util.MusicUtil;
import com.eddyizm.tempus.util.ConnectionUtil;
import com.eddyizm.tempus.util.Preferences;
import com.eddyizm.tempus.viewmodel.PlaybackViewModel;
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

public class MediaManager {
    private static final String TAG = "MediaManager";
    private static WeakReference<MediaBrowser> attachedBrowserRef = new WeakReference<>(null);
    public static AtomicBoolean continuousPlayIsRunning = new AtomicBoolean(false);

    private static final ExecutorService backgroundExecutor = Executors.newSingleThreadExecutor();

    /**
     * Where a queue edit is applied: the service's own player, or a session controller.
     * The service returns null from livePlayer() once it is destroyed, so an edit that
     * arrives after that is dropped instead of reaching a released player.
     */
    public interface QueueTarget {
        @Nullable
        Player livePlayer();
    }

    public static void registerPlaybackObserver(
            ListenableFuture<MediaBrowser> browserFuture,
            PlaybackViewModel playbackViewModel
    ) {
        if (browserFuture == null) return;

        Futures.addCallback(browserFuture, new FutureCallback<MediaBrowser>() {
            @Override
            public void onSuccess(MediaBrowser browser) {
                MediaBrowser current = attachedBrowserRef.get();
                if (current != browser) {
                    browser.addListener(new Player.Listener() {
                        @Override
                        public void onEvents(@NonNull Player player, @NonNull Player.Events events) {
                            if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)
                                    || events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED)
                                    || events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED)
                                    || events.contains(Player.EVENT_IS_PLAYING_CHANGED)
                                    || events.contains(Player.EVENT_POSITION_DISCONTINUITY)) {

                                String mediaId = player.getCurrentMediaItem() != null
                                        ? player.getCurrentMediaItem().mediaId
                                        : null;
                                int itemIndex = player.getCurrentMediaItemIndex();
                                boolean playing = player.isPlaying();

                                playbackViewModel.update(mediaId, itemIndex, playing);
                                playbackViewModel.updateRadio(QueueSections.isRadio(player.getCurrentMediaItem()));
                            }
                        }
                    });

                    String mediaId = browser.getCurrentMediaItem() != null
                            ? browser.getCurrentMediaItem().mediaId
                            : null;
                    int itemIndex = browser.getCurrentMediaItemIndex();
                    boolean playing = browser.isPlaying();
                    playbackViewModel.update(mediaId, itemIndex, playing);
                    playbackViewModel.updateRadio(QueueSections.isRadio(browser.getCurrentMediaItem()));

                    attachedBrowserRef = new WeakReference<>(browser);
                } else {
                    String mediaId = browser.getCurrentMediaItem() != null
                            ? browser.getCurrentMediaItem().mediaId
                            : null;
                    int itemIndex = browser.getCurrentMediaItemIndex();
                    boolean playing = browser.isPlaying();
                    playbackViewModel.update(mediaId, itemIndex, playing);
                    playbackViewModel.updateRadio(QueueSections.isRadio(browser.getCurrentMediaItem()));
                }
            }

            @Override
            public void onFailure(@NonNull Throwable t) {
                Log.e(TAG, "Failed to get MediaBrowser instance", t);
            }
        }, MoreExecutors.directExecutor());
    }

    public static void onBrowserReleased(@Nullable MediaBrowser released) {
        MediaBrowser attached = attachedBrowserRef.get();
        if (attached == released) {
            attachedBrowserRef.clear();
        }
    }

    public static void reset(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture) {
        if (mediaBrowserListenableFuture != null) {
            mediaBrowserListenableFuture.addListener(() -> {
                try {
                    if (mediaBrowserListenableFuture.isDone()) {
                        if (mediaBrowserListenableFuture.get().isPlaying()) {
                            mediaBrowserListenableFuture.get().pause();
                        }

                        mediaBrowserListenableFuture.get().stop();
                        mediaBrowserListenableFuture.get().clearMediaItems();
                        RadioQueueHolder.clear();
                        Preferences.setSimilarRadioSeed(null);
                        Preferences.setQueueContextTitle(null);
                        clearDatabase();
                    }
                } catch (ExecutionException | InterruptedException e) {
                    e.printStackTrace();
                }
            }, MoreExecutors.directExecutor());
        }
    }

    public static void hide(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture) {
        if (mediaBrowserListenableFuture != null) {
            mediaBrowserListenableFuture.addListener(() -> {
                try {
                    if (mediaBrowserListenableFuture.isDone()) {
                        if (mediaBrowserListenableFuture.get().isPlaying()) {
                            mediaBrowserListenableFuture.get().pause();
                        }
                    }
                } catch (ExecutionException | InterruptedException e) {
                    e.printStackTrace();
                }
            }, MoreExecutors.directExecutor());
        }
    }

    public static void check(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture) {
        if (mediaBrowserListenableFuture != null) {
            mediaBrowserListenableFuture.addListener(() -> {
                try {
                    if (mediaBrowserListenableFuture.isDone()) {
                        if (mediaBrowserListenableFuture.get().getMediaItemCount() < 1) {
                            // The service restores this same queue and waits for the pings first,
                            // and reaching a browser means that restore is already in flight.
                            if (ConnectionUtil.pingsOutstanding()) return;
                            if (getQueueRepository().count() >= 1) {
                                init(mediaBrowserListenableFuture);
                            }
                        }
                    }
                } catch (ExecutionException | InterruptedException e) {
                    e.printStackTrace();
                }
            }, MoreExecutors.directExecutor());
        }
    }

    // Restaura la cola guardada, ya ordenada y con sus partes.
    private static void init(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture) {
        try {
            final MediaBrowser browser = mediaBrowserListenableFuture.get();
            backgroundExecutor.execute(() -> {
                final List<MediaItem> items = QueueSections.mapStoredRows(getQueueRepository().getQueueRows());
                if (items.isEmpty()) return;
                final Queue lastPlayed = getQueueRepository().getLastPlayedMedia();
                final int found = lastPlayed != null
                        ? MappingUtil.indexOfMediaId(items, lastPlayed.getId())
                        : -1;

                final int index = found >= 0 ? found : 0;
                final long position = found >= 0 ? resumePosition(lastPlayed) : 0;

                new Handler(Looper.getMainLooper()).post(() -> {
                    // The user can start something while we map, and check() only
                    // tested this before the mapping began. Do not stomp their pick.
                    if (browser.getMediaItemCount() > 0) return;
                    browser.setMediaItems(items, index, position);
                    browser.prepare();
                });
            });
        } catch (ExecutionException | InterruptedException e) {
            e.printStackTrace();
        }
    }

    @OptIn(markerClass = UnstableApi.class)
    public static void startQueue(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, List<Child> media, int startIndex) {
        startQueue(mediaBrowserListenableFuture, media, startIndex, 0L);
    }

    /** Como startQueue, con el nombre del origen para la pantalla de cola ("Siguiente de: …"). */
    @OptIn(markerClass = UnstableApi.class)
    public static void startQueue(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, List<Child> media, int startIndex, @Nullable String contextTitle) {
        startQueue(mediaBrowserListenableFuture, media, startIndex, 0L, contextTitle);
    }

    @OptIn(markerClass = UnstableApi.class)
    public static void startQueue(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, List<Child> media, int startIndex, long startPositionMs) {
        startQueue(mediaBrowserListenableFuture, media, startIndex, startPositionMs, null);
    }

    /**
     * Empieza un origen nuevo (álbum, playlist, lista...). El servicio lo coloca en
     * onSetMediaItems conservando lo añadido a mano y el modo aleatorio (QueueOps), y escribe
     * la copia en la base de datos.
     */
    @OptIn(markerClass = UnstableApi.class)
    public static void startQueue(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, List<Child> media, int startIndex, long startPositionMs, @Nullable String contextTitle) {
        startQueue(mediaBrowserListenableFuture, media, startIndex, startPositionMs, contextTitle, null);
    }

    /**
     * Radio de música parecida (SimilarRadio) desde una canción, un álbum o un artista. Desde
     * una canción, [seedSong] suena primero. [onEmpty] se llama si no hay nada que reproducir.
     */
    @OptIn(markerClass = UnstableApi.class)
    public static void startSimilarRadio(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture,
                                         SimilarRadio.Seed seed,
                                         @Nullable Child seedSong,
                                         @Nullable Runnable onEmpty) {
        if (mediaBrowserListenableFuture == null || seed == null) return;
        SimilarRadio.first(seed, seedSong, Collections.emptySet(), songs -> {
            List<Child> playable = new ArrayList<>(songs);
            MusicUtil.ratingFilter(playable);
            if (playable.isEmpty()) {
                if (onEmpty != null) onEmpty.run();
                return;
            }
            String title = App.getContext().getString(R.string.similar_radio_title,
                    seed.getTitle() != null ? seed.getTitle() : "");
            startQueue(mediaBrowserListenableFuture, playable, 0, 0L, title, seed.encode());
        });
    }

    @OptIn(markerClass = UnstableApi.class)
    private static void startQueue(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, List<Child> media, int startIndex, long startPositionMs, @Nullable String contextTitle, @Nullable String radioSeed) {
        if (mediaBrowserListenableFuture == null || media == null || media.isEmpty()) return;
        withBrowser(mediaBrowserListenableFuture, browser ->
                // Map off the caller thread: getUri does a blocking DB lookup per song.
                backgroundExecutor.execute(() -> {
                    final List<MediaItem> items = new ArrayList<>(MappingUtil.mapMediaItems(media));
                    if (items.isEmpty()) return;
                    if (contextTitle != null) {
                        items.set(0, QueueSections.withContextTitle(items.get(0), contextTitle));
                    }
                    if (radioSeed != null) {
                        items.set(0, QueueSections.withRadioSeed(items.get(0), radioSeed));
                    }
                    final int start = Math.max(0, Math.min(startIndex, items.size() - 1));
                    new Handler(Looper.getMainLooper()).post(() -> {
                        browser.setMediaItems(items, start, startPositionMs);
                        browser.prepare();
                        browser.play();
                    });
                }));
    }

    public static void startQueue(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, Child media) {
        if (media == null) return;
        startQueue(mediaBrowserListenableFuture, Collections.singletonList(media), 0, 0L);
    }

    public static void playDownloadedMediaItem(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, MediaItem mediaItem) {
        if (mediaBrowserListenableFuture == null || mediaItem == null) return;
        withBrowser(mediaBrowserListenableFuture, browser -> {
            browser.setMediaItem(mediaItem);
            browser.prepare();
            browser.play();
        });
    }

    /** Las radios ocupan la lista entera; el servicio guarda la cola de canciones (RadioQueueHolder). */
    public static void startRadio(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, InternetRadioStation internetRadioStation) {
        if (mediaBrowserListenableFuture == null || internetRadioStation == null) return;
        withBrowser(mediaBrowserListenableFuture, browser -> {
            browser.setMediaItem(MappingUtil.mapInternetRadioStation(internetRadioStation));
            browser.prepare();
            browser.play();
        });
    }

    /** Vuelve a la cola de canciones que había antes de la radio; con index, desde esa canción. */
    public static void resumeSongQueue(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, int index) {
        Bundle args = new Bundle();
        args.putInt(Constants.QUEUE_ARG_INDEX, index);
        sendQueueCommand(mediaBrowserListenableFuture, Constants.CUSTOM_COMMAND_RESUME_SONG_QUEUE, args);
    }

    /**
     * Añade a mano: playImmediatelyAfter = "Reproducir a continuación" (justo detrás de lo que
     * suena); si no, "Añadir a la cola" (detrás de lo añadido a mano, antes del resto del origen).
     */
    public static void enqueue(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, List<Child> media, boolean playImmediatelyAfter) {
        if (mediaBrowserListenableFuture == null || media == null || media.isEmpty()) return;
        withBrowser(mediaBrowserListenableFuture, browser ->
                backgroundExecutor.execute(() -> {
                    final List<MediaItem> items = MappingUtil.mapMediaItems(media);
                    new Handler(Looper.getMainLooper()).post(() -> {
                        if (playImmediatelyAfter) {
                            QueueOps.playNext(browser, items);
                        } else {
                            QueueOps.addToQueue(browser, items);
                        }
                    });
                }));
    }

    public static void enqueue(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, Child media, boolean playImmediatelyAfter) {
        if (media == null) return;
        enqueue(mediaBrowserListenableFuture, Collections.singletonList(media), playImmediatelyAfter);
    }

    /** Amplía el origen desde el servicio (mezclas, reproducción continua). */
    @OptIn(markerClass = UnstableApi.class)
    public static void appendContext(QueueTarget queueTarget, List<Child> media) {
        Player player = queueTarget.livePlayer();
        if (player == null) {
            Log.d(TAG, "appendContext: queue target gone, dropping " + media.size() + " items");
            return;
        }
        QueueOps.insertContext(player, MappingUtil.mapMediaItems(media));
    }

    /** Radio de música parecida desde lo que suena (lo hace el servicio, igual que desde la notificación). */
    public static void instantMixFromCurrent(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture) {
        sendQueueCommand(mediaBrowserListenableFuture, Constants.CUSTOM_COMMAND_INSTANT_MIX_ON, Bundle.EMPTY);
    }

    /** Baraja una vez lo pendiente del origen, sin tocar lo añadido a mano. */
    public static void shuffleUpcoming(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture) {
        sendQueueCommand(mediaBrowserListenableFuture, Constants.CUSTOM_COMMAND_QUEUE_SHUFFLE_UPCOMING, Bundle.EMPTY);
    }

    /** Mueve un elemento; el servicio le asigna la parte que corresponde al sitio donde cae. */
    public static void move(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, int from, int to) {
        Bundle args = new Bundle();
        args.putInt(Constants.QUEUE_ARG_FROM, from);
        args.putInt(Constants.QUEUE_ARG_TO, to);
        sendQueueCommand(mediaBrowserListenableFuture, Constants.CUSTOM_COMMAND_QUEUE_MOVE, args);
    }

    @OptIn(markerClass = UnstableApi.class)
    public static void remove(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, int toRemove) {
        withBrowser(mediaBrowserListenableFuture, browser -> QueueOps.remove(browser, toRemove));
    }

    public static void removeRange(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, int fromItem, int toItem) {
        withBrowser(mediaBrowserListenableFuture, browser -> {
            int count = browser.getMediaItemCount();
            int from = Math.max(0, fromItem);
            int to = Math.min(count, toItem);
            if (from < to) browser.removeMediaItems(from, to);
        });
    }

    public static void removeRange(QueueTarget queueTarget, int fromItem, int toItem) {
        Player player = queueTarget.livePlayer();
        if (player == null) {
            Log.d(TAG, "removeRange: queue target gone");
            return;
        }
        int from = Math.max(0, fromItem);
        int to = Math.min(player.getMediaItemCount(), toItem);
        if (from < to) player.removeMediaItems(from, to);
    }

    private interface BrowserAction {
        void run(MediaBrowser browser);
    }

    private static void withBrowser(ListenableFuture<MediaBrowser> future, BrowserAction action) {
        if (future == null) return;
        future.addListener(() -> {
            try {
                if (future.isDone()) action.run(future.get());
            } catch (ExecutionException | InterruptedException e) {
                Log.e(TAG, "MediaBrowser unavailable", e);
            }
        }, MoreExecutors.directExecutor());
    }

    private static void sendQueueCommand(ListenableFuture<MediaBrowser> future, String action, Bundle args) {
        withBrowser(future, browser -> {
            ListenableFuture<SessionResult> result =
                    browser.sendCustomCommand(new SessionCommand(action, Bundle.EMPTY), args);
            Futures.addCallback(result, new FutureCallback<SessionResult>() {
                @Override
                public void onSuccess(SessionResult sessionResult) {
                    if (sessionResult.resultCode != SessionResult.RESULT_SUCCESS) {
                        Log.w(TAG, action + " rejected with code " + sessionResult.resultCode);
                    }
                }

                @Override
                public void onFailure(@NonNull Throwable t) {
                    Log.e(TAG, action + " failed", t);
                }
            }, MoreExecutors.directExecutor());
        });
    }

    public static void getCurrentIndex(ListenableFuture<MediaBrowser> mediaBrowserListenableFuture, MediaIndexCallback callback) {
        if (mediaBrowserListenableFuture != null) {
            mediaBrowserListenableFuture.addListener(() -> {
                try {
                    if (mediaBrowserListenableFuture.isDone()) {
                        callback.onRecovery(mediaBrowserListenableFuture.get().getCurrentMediaItemIndex());
                    }
                } catch (ExecutionException | InterruptedException e) {
                    e.printStackTrace();
                }
            }, MoreExecutors.directExecutor());
        }
    }

    public static void setLastPlayedTimestamp(MediaItem mediaItem) {
        if (mediaItem != null) getQueueRepository().setLastPlayedTimestamp(mediaItem.mediaId);
    }

    public static void setResumePoint(MediaItem mediaItem, long ms) {
        if (mediaItem == null) return;
        MediaMetadata metadata = mediaItem.mediaMetadata;
        String type = metadata.extras != null ? metadata.extras.getString("type") : null;
        long durationMs = (metadata.extras != null ? metadata.extras.getInt("duration") : 0) * 1000L;

        // Radio/video are live or non-addressable - never write a position for them.
        if (Constants.MEDIA_TYPE_RADIO.equals(type) || Constants.MEDIA_TYPE_VIDEO.equals(type)) {
            return;
        }

        // Queue-row restore (#1055): the position that brings a song back where it stopped on
        // the next play-from-queue. Applies to every ordinary track, short or long.
        getQueueRepository().setResumePoint(mediaItem.mediaId, ms);

        // DSub model: don't auto-bookmark radio/video; the durable Continue-listening surface
        // (store + server bookmark) is scoped to podcasts, audiobooks, and long music tracks
        // (>10 min). No position cutoff here - the point is re-persisted periodically during
        // playback (see BaseMediaService) and cleared when the track plays to completion.
        if (!isResumable(type, durationMs)) {
            return;
        }

        String title = metadata.title != null ? metadata.title.toString() : null;
        String album = metadata.albumTitle != null ? metadata.albumTitle.toString() : null;
        String artist = metadata.artist != null ? metadata.artist.toString() : null;
        String albumId = metadata.extras != null ? metadata.extras.getString("albumId") : null;
        String coverArtId = metadata.extras != null ? metadata.extras.getString("coverArtId") : null;
        Preferences.saveResumePoint(mediaItem.mediaId, ms, title, album, artist, albumId, coverArtId, type);
        // Mirror the resume point to the server bookmark so it syncs across devices.
        getQueueRepository().createServerBookmark(mediaItem.mediaId, ms);
    }

    static boolean isResumable(String type, long durationMs) {
        if (Constants.MEDIA_TYPE_PODCAST.equals(type) || Constants.MEDIA_TYPE_AUDIOBOOK.equals(type)) {
            return true;
        }
        // Only long music tracks; radio/video are live or not resumable.
        return Constants.MEDIA_TYPE_MUSIC.equals(type) && durationMs > 10L * 60L * 1000L;
    }

    /**
     * Clears the resume point + server bookmark for a song that played to completion, so a
     * fully-finished track no longer appears in "Continue listening".
     */
    public static void deleteResumePoint(MediaItem mediaItem) {
        if (mediaItem != null) {
            getQueueRepository().deleteServerBookmark(mediaItem.mediaId);
        }
    }

    /**
     * Saved resume position for a song, falling back to the legacy queue-row position
     * (playing_changed) so an upgrade from a pre-resume-point build keeps its spot.
     */
    public static long resumePosition(Queue lastPlayed) {
        long saved = Preferences.getResumePoint(lastPlayed.getId());
        return saved != 0 ? saved : Math.max(0L, lastPlayed.getPlayingChanged());
    }

    public static void scrobble(MediaItem mediaItem, boolean submission) {
        if (mediaItem != null && mediaItem.mediaMetadata.extras != null && Preferences.isScrobblingEnabled()) {
            getSongRepository().scrobble(mediaItem.mediaMetadata.extras.getString("id"), submission);
        }
    }

    // Last.fm rule: a play counts once it has passed half the track or 4 minutes, whichever comes first; never under 30 seconds.
    public static boolean meetsScrobbleThreshold(long positionMs, long durationMs) {
        if (durationMs <= 30_000L) return false;
        return positionMs >= Math.min(durationMs / 2, 240_000L);
    }

    @OptIn(markerClass = UnstableApi.class)
    public static void continuousPlay(MediaItem mediaItem,
                                      QueueTarget queueTarget) {
        continuousPlay(mediaItem, queueTarget, null);
    }
    @OptIn(markerClass = UnstableApi.class)
    public static void continuousPlay(MediaItem mediaItem,
                                      QueueTarget queueTarget,
                                      @Nullable Runnable onComplete) {
        if (continuousPlayIsRunning.get() || !Preferences.isInstantMixUsable()) {
            Log.d(TAG, "Continuous Play: already running");
            if (onComplete != null) onComplete.run();
            return;
        }
        Player player = queueTarget.livePlayer();
        if (player == null) {
            Log.d(TAG, "Continuous Play: queue target gone");
            if (onComplete != null) onComplete.run();
            return;
        }
        // Las radios por internet no se amplían, y la radio de música parecida se amplía sola
        // desde su semilla (BaseMediaService.maybeExtendSimilarRadio).
        if (QueueSections.isRadio(mediaItem) || Preferences.getSimilarRadioSeed() != null) {
            if (onComplete != null) onComplete.run();
            return;
        }
        Log.d(TAG, "Continuous Play");

        Preferences.setLastInstantMix();
        continuousPlayIsRunning.set(true);

        // keep only NUMBER_TRACKS_KEEP_IN_QUEUE items in queue before starting continuous play
        int numberOfTracksKeepInQueue = Preferences.getNumberOfTracksKeepInQueue();
        int currentIndex = player.getCurrentMediaItem() != null
                ? player.getCurrentMediaItemIndex()
                : 0;
        int firstToKeep = Math.max(0, currentIndex - numberOfTracksKeepInQueue);
        if (firstToKeep > 0) {
            Log.d(TAG, "Continuous Play: purging " + firstToKeep + " old items from queue");
            removeRange(queueTarget, 0, firstToKeep);
        }
        String trackId = mediaItem.mediaId;
        String artistId = mediaItem.mediaMetadata.extras != null
                ? mediaItem.mediaMetadata.extras.getString("artistId")
                : null;

        LiveData<List<Child>> instantMix =
                getSongRepository().getContinuousMix(trackId, artistId, 25);

        instantMix.observeForever(new Observer<List<Child>>() {
            @Override
            public void onChanged(List<Child> media) {
                instantMix.removeObserver(this);

                // Filter against current queue before deciding if we need fallback.
                // getSimilarSongs2 doesn't know what's already queued, so it may
                // return tracks we already have. Filter first, then decide.
                if (media != null && !media.isEmpty()) {
                    List<Child> filtered = dedupAgainstQueue(media, queueTarget);
                    if (!filtered.isEmpty()) {
                        Log.d(TAG, "Continuous Play: adding " + filtered.size() + " similar tracks");
                        appendContext(queueTarget, filtered);
                        continuousPlayIsRunning.set(false);
                        return;
                    }
                }

                if (Preferences.isFallbackToRandomTracksEnabled()) {
                    Log.w(TAG, "Continuous Play: no new similar tracks, falling back to random songs");
                    LiveData<List<Child>> randomSongs = getSongRepository().getRandomSample(25, null, null);
                    randomSongs.observeForever(new Observer<List<Child>>() {
                        @Override
                        public void onChanged(List<Child> random) {
                            randomSongs.removeObserver(this);
                            if (random != null && !random.isEmpty()) {
                                List<Child> filtered = dedupAgainstQueue(random, queueTarget);
                                if (!filtered.isEmpty()) {
                                    Log.d(TAG, "Continuous Play: adding " + filtered.size() + " random tracks");
                                    appendContext(queueTarget, filtered);
                                } else {
                                    Log.w(TAG, "Continuous Play: random tracks already in queue");
                                }
                            } else {
                                Log.w(TAG, "Continuous Play: random fallback also empty");
                            }
                            continuousPlayIsRunning.set(false);
                        }
                    });
                } else {
                    Log.w(TAG, "Continuous Play: no new similar tracks, random fallback disabled");
                    continuousPlayIsRunning.set(false);
                }
            }
        });
    }

    private static List<Child> dedupAgainstQueue(List<Child> candidates,
                                                  QueueTarget queueTarget) {
        Player player = queueTarget.livePlayer();
        if (player == null) return new ArrayList<>(candidates);

        Set<String> currentIds = new HashSet<>();
        for (int i = 0; i < player.getMediaItemCount(); i++) {
            currentIds.add(player.getMediaItemAt(i).mediaId);
        }

        return candidates.stream()
                .filter(child -> !currentIds.contains(child.getId()))
                .collect(Collectors.toList());
    }

    public static void saveChronology(MediaItem mediaItem) {
        if (mediaItem != null) {
            getChronologyRepository().insert(new Chronology(mediaItem));
        }
    }

    private static QueueRepository getQueueRepository() {
        return new QueueRepository();
    }

    private static SongRepository getSongRepository() {
        return new SongRepository();
    }

    private static ChronologyRepository getChronologyRepository() {
        return new ChronologyRepository();
    }

    public static void clearDatabase() {
        getQueueRepository().deleteAll();
    }
}
