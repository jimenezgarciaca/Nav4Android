package io.github.jimenezgarciaca.nav4android.navigation;

import androidx.annotation.NonNull;

import io.github.jimenezgarciaca.nav4android.viewmodel.MainViewModel;
import com.google.android.material.bottomsheet.BottomSheetBehavior;

public class BottomSheetController {

    BottomSheetHelper helper;

    public BottomSheetController(@NonNull BottomSheetHelper bottomSheetPlayerHelper) {
        this.helper = bottomSheetPlayerHelper;
    }

    public void expand() {
        helper.expand();
    }

    public boolean isExpanded() {
        return helper.isExpanded();
    }

    public void setStateInPeek(boolean isVisible) {
        helper.setStateInPeek(isVisible);
    }

    public void setVisibility(boolean visibility) {
        helper.setVisibility(visibility);
    }

    public void addCallback(BottomSheetBehavior.BottomSheetCallback callback) {
        helper.addCallback(callback);
    }

    public void replaceFragment(int playerBottomSheet) {
        helper.replaceFragment(playerBottomSheet);
    }

    public void checkAfterStateChanged(MainViewModel mainViewModel) {
        helper.checkAfterStateChanged(mainViewModel);
    }

    public void collapseDelayed() {
        helper.collapseDelayed();
    }

    public void setDraggable(Boolean isDraggable) {
        helper.setDraggable(isDraggable);
    }

    public void animate(float slideOffset) {
        helper.animate(slideOffset);
    }

    public void setPeekHeight(int peekHeight, float displayDensity) {
        helper.setPeekHeight(peekHeight, displayDensity);
    }
}
