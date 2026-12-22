package io.github.jimenezgarciaca.nav4android.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import io.github.jimenezgarciaca.nav4android.model.Server
import io.github.jimenezgarciaca.nav4android.repository.ServerRepository

class LoginViewModel(application: Application) : AndroidViewModel(application) {
    private val serverRepository = ServerRepository()

    /** Una sola consulta: la pantalla lo lee en cada redibujado. */
    val serverList: LiveData<List<Server>> by lazy { serverRepository.getLiveServer() }
}
