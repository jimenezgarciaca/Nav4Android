package io.github.jimenezgarciaca.nav4android.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import io.github.jimenezgarciaca.nav4android.repository.RadioRepository
import io.github.jimenezgarciaca.nav4android.subsonic.models.InternetRadioStation

class RadioViewModel(application: Application) : AndroidViewModel(application) {
    private val radioRepository = RadioRepository()
    private val internetRadioStations = MutableLiveData<List<InternetRadioStation>?>(null)

    fun getInternetRadioStations(owner: LifecycleOwner): LiveData<List<InternetRadioStation>?> {
        refreshInternetRadioStations(owner)
        return internetRadioStations
    }

    fun refreshInternetRadioStations(owner: LifecycleOwner) {
        radioRepository.getInternetRadioStations().observe(owner) { internetRadioStations.postValue(it) }
    }
}
