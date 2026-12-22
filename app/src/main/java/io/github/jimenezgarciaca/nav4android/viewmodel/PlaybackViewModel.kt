package io.github.jimenezgarciaca.nav4android.viewmodel

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel

class PlaybackViewModel : ViewModel() {
    private val _currentSongId = MutableLiveData<String?>(null)
    private val _currentMediaItemIndex = MutableLiveData(-1)
    private val _isPlaying = MutableLiveData(false)
    // True mientras suena una emisora (la cola de canciones queda guardada).
    private val _isRadio = MutableLiveData(false)

    val currentSongId: LiveData<String?> get() = _currentSongId
    val currentMediaItemIndex: LiveData<Int> get() = _currentMediaItemIndex
    @get:JvmName("getIsPlaying") val isPlaying: LiveData<Boolean> get() = _isPlaying
    @get:JvmName("getIsRadio") val isRadio: LiveData<Boolean> get() = _isRadio

    fun updateRadio(radio: Boolean) {
        if (_isRadio.value != radio) _isRadio.postValue(radio)
    }

    fun update(songId: String?, mediaItemIndex: Int, playing: Boolean) {
        if (_currentSongId.value != songId) _currentSongId.postValue(songId)
        _currentMediaItemIndex.postValue(mediaItemIndex)
        if (_isPlaying.value != playing) _isPlaying.postValue(playing)
    }

    fun update(songId: String?, playing: Boolean) = update(songId, -1, playing)

    fun clear() {
        _currentSongId.postValue(null)
        _currentMediaItemIndex.postValue(-1)
        _isPlaying.postValue(false)
        _isRadio.postValue(false)
    }
}
