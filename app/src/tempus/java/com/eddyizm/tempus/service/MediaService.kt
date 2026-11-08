package com.eddyizm.tempus.service

import androidx.media3.common.util.UnstableApi
import com.eddyizm.tempus.repository.AutomotiveRepository

@UnstableApi
class MediaService : BaseMediaService() {
    private val automotiveRepository = AutomotiveRepository()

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
