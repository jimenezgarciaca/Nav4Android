package io.github.jimenezgarciaca.nav4android.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import io.github.jimenezgarciaca.nav4android.repository.QueueRepository
import io.github.jimenezgarciaca.nav4android.repository.SystemRepository
import io.github.jimenezgarciaca.nav4android.subsonic.models.SubsonicResponse
import io.github.jimenezgarciaca.nav4android.subsonic.models.OpenSubsonicExtension
import io.github.jimenezgarciaca.nav4android.util.Preferences

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val systemRepository = SystemRepository()
    private val _activeMusicFolderId = MutableLiveData<String?>(Preferences.getActiveMusicFolderId())

    /**
     * Avisa de que ha cambiado la biblioteca activa. Quien lo observa debe leer Preferences: el id
     * emitido puede estar desfasado tras cambiar de servidor, porque la elección se guarda por servidor.
     */
    val activeMusicFolderId: LiveData<String?> get() = _activeMusicFolderId

    fun setActiveMusicFolderId(musicFolderId: String?) {
        Preferences.setActiveMusicFolderId(musicFolderId)
        // Se relee para que el valor centinela de «todas» llegue como el null que devuelve Preferences.
        _activeMusicFolderId.value = Preferences.getActiveMusicFolderId()
    }

    val isQueueLoaded: Boolean get() = QueueRepository().count() != 0

    fun ping(): LiveData<SubsonicResponse?> = systemRepository.ping()

    val openSubsonicExtensions: LiveData<List<OpenSubsonicExtension>?> get() = systemRepository.getOpenSubsonicExtensions()
}
