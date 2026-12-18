package io.github.jimenezgarciaca.nav4android.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.media3.common.util.UnstableApi;

import io.github.jimenezgarciaca.nav4android.model.RecentSearch;
import io.github.jimenezgarciaca.nav4android.repository.SearchingRepository;
import io.github.jimenezgarciaca.nav4android.subsonic.models.SearchResult3;
import io.github.jimenezgarciaca.nav4android.ui.fragment.SearchFragment;

import java.util.ArrayList;
import java.util.List;

public class SearchViewModel extends AndroidViewModel {
    private static final String TAG = "SearchViewModel";

    private final SearchingRepository searchingRepository;

    public SearchViewModel(@NonNull Application application) {
        super(application);

        searchingRepository = new SearchingRepository();
    }

    public void setQuery(String query) {
        if (!query.isEmpty()) {
            insertNewSearch(query);
        }
    }

    @UnstableApi
    public LiveData<SearchResult3> search3(SearchFragment sf, String title) {
        return searchingRepository.search3(sf, title);
    }

    public void insertNewSearch(String search) {
        searchingRepository.insert(new RecentSearch(search, System.currentTimeMillis() / 1000L));
    }

    public void deleteRecentSearch(String search) {
        searchingRepository.delete(new RecentSearch(search, 0));
    }

    public LiveData<List<String>> getSearchSuggestion(String query) {
        return searchingRepository.getSuggestions(query);
    }

    public List<String> getRecentSearchSuggestion() {
        ArrayList<String> suggestions = new ArrayList<>();
        suggestions.addAll(searchingRepository.getRecentSearchSuggestion());

        return suggestions;
    }
}
