package io.github.jimenezgarciaca.nav4android.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;

import io.github.jimenezgarciaca.nav4android.model.Server;
import io.github.jimenezgarciaca.nav4android.repository.ServerRepository;

import java.util.List;

public class LoginViewModel extends AndroidViewModel {
    private final ServerRepository serverRepository;

    public LoginViewModel(@NonNull Application application) {
        super(application);

        serverRepository = new ServerRepository();
    }

    private LiveData<List<Server>> serverList;

    public LiveData<List<Server>> getServerList() {
        if (serverList == null) serverList = serverRepository.getLiveServer();
        return serverList;
    }
}
