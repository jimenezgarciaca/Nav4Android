package io.github.jimenezgarciaca.nav4android.ui.dialog;

import android.app.Dialog;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.fragment.app.DialogFragment;
import androidx.lifecycle.ViewModelProvider;

import io.github.jimenezgarciaca.nav4android.R;
import io.github.jimenezgarciaca.nav4android.databinding.DialogRatingBinding;
import io.github.jimenezgarciaca.nav4android.subsonic.models.AlbumID3;
import io.github.jimenezgarciaca.nav4android.subsonic.models.Child;
import io.github.jimenezgarciaca.nav4android.util.Constants;
import io.github.jimenezgarciaca.nav4android.viewmodel.RatingViewModel;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

public class RatingDialog extends DialogFragment {
    private static final String TAG = "RatingDialog";

    private DialogRatingBinding bind;
    private RatingViewModel ratingViewModel;

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        bind = DialogRatingBinding.inflate(getLayoutInflater());
        // Viewmodel propio del diálogo: el de la actividad lo comparte el reproductor, que lo
        // cambiaba a la canción que suena y el diálogo acababa valorando otra cosa.
        ratingViewModel = new ViewModelProvider(this).get(RatingViewModel.class);

        setElementInfo();
        setRating();

        return new MaterialAlertDialogBuilder(requireActivity())
                .setView(bind.getRoot())
                .setTitle(R.string.rating_dialog_title)
                .setNegativeButton(R.string.rating_dialog_negative_button, (dialog, id) -> dialog.cancel())
                .setPositiveButton(R.string.rating_dialog_positive_button, (dialog, id) -> ratingViewModel.rate((int) bind.ratingBar.getRating()))
                .create();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
    }

    private void setElementInfo() {
        Bundle args = getArguments();
        if (args == null) return;

        Child song = args.getParcelable(Constants.TRACK_OBJECT);
        AlbumID3 album = args.getParcelable(Constants.ALBUM_OBJECT);
        if (song != null) {
            ratingViewModel.setSong(song);
        } else if (album != null) {
            ratingViewModel.setAlbum(album);
        }
    }

    // Se observa una sola vez, al crear el diálogo, y se toleran respuestas vacías.
    private void setRating() {
        if (ratingViewModel.getSong() != null) {
            ratingViewModel.getLiveSong().observe(this, song -> {
                if (bind != null && song != null) {
                    bind.ratingBar.setRating(song.getUserRating() != null ? song.getUserRating() : 0);
                }
            });
        } else if (ratingViewModel.getAlbum() != null) {
            ratingViewModel.getLiveAlbum().observe(this, album -> {
                if (bind != null && album != null) {
                    bind.ratingBar.setRating(album.getUserRating() != null ? album.getUserRating() : 0);
                }
            });
        }
    }
}
