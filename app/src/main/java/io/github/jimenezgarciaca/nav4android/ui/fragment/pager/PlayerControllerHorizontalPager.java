package io.github.jimenezgarciaca.nav4android.ui.fragment.pager;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.fragment.app.Fragment;
import androidx.media3.common.util.UnstableApi;
import androidx.viewpager2.adapter.FragmentStateAdapter;

import io.github.jimenezgarciaca.nav4android.ui.fragment.PlayerCoverFragment;

@OptIn(markerClass = UnstableApi.class)
public class PlayerControllerHorizontalPager extends FragmentStateAdapter {
    private static final String TAG = "PlayerControllerHorizontalPager";

    public PlayerControllerHorizontalPager(@NonNull Fragment fragment) {
        super(fragment);
    }

    @NonNull
    @Override
    public Fragment createFragment(int position) {
        return new PlayerCoverFragment();
    }

    @Override
    public int getItemCount() {
        return 1;
    }
}