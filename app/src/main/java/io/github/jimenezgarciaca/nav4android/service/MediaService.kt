package io.github.jimenezgarciaca.nav4android.service

import androidx.media3.common.util.UnstableApi
import io.github.jimenezgarciaca.nav4android.repository.AutomotiveRepository

@UnstableApi
class MediaService : BaseMediaService() {
    private val automotiveRepository = AutomotiveRepository()

    override fun onCreate() {
        // Lo que mostró Android Auto en una sesión anterior ya no está en pantalla: si el
        // proceso murió sin releasePlayers, esas filas seguirían ahí días.
        automotiveRepository.deleteMetadata()
        super.onCreate()
    }

    override fun getMediaLibrarySessionCallback(): MediaLibrarySession.Callback {
        if (sessionCallback == null) {
            sessionCallback = MediaLibrarySessionCallback(baseContext, this, automotiveRepository)
        }
        return sessionCallback!!
    }

    override fun releasePlayers() {
        automotiveRepository.deleteMetadata()
        super.releasePlayers()
    }
}
