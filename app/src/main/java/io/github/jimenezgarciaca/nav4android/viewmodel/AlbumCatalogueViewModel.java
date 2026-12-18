package io.github.jimenezgarciaca.nav4android.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import io.github.jimenezgarciaca.nav4android.App;
import io.github.jimenezgarciaca.nav4android.interfaces.MediaCallback;
import io.github.jimenezgarciaca.nav4android.subsonic.base.ApiResponse;
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3;

import java.util.ArrayList;
import java.util.List;

import retrofit2.Call;
import retrofit2.Callback;

public class AlbumCatalogueViewModel extends AndroidViewModel {
    private final MutableLiveData<List<AlbumID3>> albumList = new MutableLiveData<>(new ArrayList<>());
    private final MutableLiveData<Boolean> loading = new MutableLiveData<>(true);

    private int page = 0;
    private Status status = Status.STOPPED;

    // Estado de la pantalla que se conserva al volver atrás: texto del filtro y el orden
    // aleatorio ya barajado (antes se perdía el filtro y se volvía a barajar).
    public String filterQuery = "";
    public List<AlbumID3> randomOrder;
    private List<AlbumID3> randomSource;
    private int randomSourceSize = -1;

    /** Orden aleatorio estable: se baraja una vez por lista recibida y no en cada vuelta. */
    public List<AlbumID3> randomOrderFor(List<AlbumID3> source) {
        // La carga por páginas reutiliza la misma lista y la va llenando: hay que mirar también
        // el tamaño, o se queda barajada la primera lectura (vacía).
        if (randomOrder == null || randomSource != source || source.size() < randomSourceSize) {
            randomOrder = new java.util.ArrayList<>(source);
            java.util.Collections.shuffle(randomOrder);
        } else if (source.size() > randomSourceSize) {
            // Lo ya mostrado no se mueve; lo nuevo se baraja y va detrás.
            List<AlbumID3> added = new java.util.ArrayList<>(source.subList(randomSourceSize, source.size()));
            java.util.Collections.shuffle(added);
            randomOrder.addAll(added);
        }
        randomSource = source;
        randomSourceSize = source.size();
        return randomOrder;
    }

    /** Vuelve a barajar (al elegir de nuevo "Aleatorio" en el menú de orden). */
    public void resetRandomOrder() {
        randomOrder = null;
        randomSourceSize = -1;
    }

    public AlbumCatalogueViewModel(@NonNull Application application) {
        super(application);
    }

    public LiveData<List<AlbumID3>> getAlbumList() {
        return albumList;
    }

    public LiveData<Boolean> getLoadingStatus() {
        return loading;
    }

    public void loadAlbums() {
        page = 0;
        status = Status.RUNNING;
        albumList.setValue(new ArrayList<>());
        loadAlbums(500);
    }

    public void stopLoading() {
        status = Status.STOPPED;
    }

    private void loadAlbums(int size) {
        retrieveAlbums(new MediaCallback() {
            @Override
            public void onError(Exception exception) {
            }

            @Override
            public void onLoadMedia(List<?> media) {
                if (status == Status.STOPPED) {
                    loading.setValue(false);
                    return;
                }

                List<AlbumID3> liveAlbum = albumList.getValue();

                liveAlbum.addAll((List<AlbumID3>) media);
                albumList.setValue(liveAlbum);

                if (media.size() == size) {
                    loadAlbums(size);
                    loading.setValue(true);
                } else {
                    status = Status.STOPPED;
                    loading.setValue(false);
                }
            }
        }, size, size * page++);
    }


    private void retrieveAlbums(MediaCallback callback, int size, int offset) {
        App.getSubsonicClientInstance(false)
                .getAlbumSongListClient()
                .getAlbumList2("alphabeticalByName", size, offset, null, null)
                .enqueue(new Callback<ApiResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<ApiResponse> call, @NonNull retrofit2.Response<ApiResponse> response) {
                        if (response.isSuccessful() && response.body() != null && response.body().getSubsonicResponse().getAlbumList2() != null && response.body().getSubsonicResponse().getAlbumList2().getAlbums() != null) {
                            List<AlbumID3> albumList = new ArrayList<>(response.body().getSubsonicResponse().getAlbumList2().getAlbums());
                            callback.onLoadMedia(albumList);
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<ApiResponse> call, @NonNull Throwable t) {
                        callback.onError(new Exception(t.getMessage()));
                    }
                });
    }

    private enum Status {
        RUNNING,
        STOPPED
    }
}