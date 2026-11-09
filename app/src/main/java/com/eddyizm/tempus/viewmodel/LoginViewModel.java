package com.eddyizm.tempus.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;

import com.eddyizm.tempus.model.Server;
import com.eddyizm.tempus.repository.ServerRepository;

import java.util.List;

public class LoginViewModel extends AndroidViewModel {
    private final ServerRepository serverRepository;

    public LoginViewModel(@NonNull Application application) {
        super(application);

        serverRepository = new ServerRepository();
    }

    public LiveData<List<Server>> getServerList() {
        return serverRepository.getLiveServer();
    }
}
