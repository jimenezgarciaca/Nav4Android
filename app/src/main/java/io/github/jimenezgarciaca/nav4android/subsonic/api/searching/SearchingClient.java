package io.github.jimenezgarciaca.nav4android.subsonic.api.searching;

import android.util.Log;

import io.github.jimenezgarciaca.nav4android.subsonic.Subsonic;
import io.github.jimenezgarciaca.nav4android.subsonic.base.ApiResponse;
import io.github.jimenezgarciaca.nav4android.util.Preferences;

import retrofit2.Call;

public class SearchingClient {
    private static final String TAG = "BrowsingClient";

    private final Subsonic subsonic;
    private final SearchingService searchingService;

    public SearchingClient(Subsonic subsonic) {
        this.subsonic = subsonic;
        this.searchingService = subsonic.getRetrofit().create(SearchingService.class);
    }


    public Call<ApiResponse> search3(String query, int songCount, int songOffset, int albumCount, int albumOffset, int artistCount, int artistOffset) {
        Log.d(TAG, "search3()");
        return searchingService.search3(subsonic.getParams(), query, songCount, songOffset, albumCount, albumOffset, artistCount, artistOffset, Preferences.getActiveMusicFolderId());
    }
}
