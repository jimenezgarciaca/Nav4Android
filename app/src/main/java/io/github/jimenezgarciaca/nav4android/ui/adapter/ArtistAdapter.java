package io.github.jimenezgarciaca.nav4android.ui.adapter;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.media3.common.util.UnstableApi;
import androidx.recyclerview.widget.RecyclerView;

import io.github.jimenezgarciaca.nav4android.databinding.ItemLibraryArtistBinding;
import io.github.jimenezgarciaca.nav4android.glide.CustomGlideRequest;
import io.github.jimenezgarciaca.nav4android.interfaces.ClickCallback;
import io.github.jimenezgarciaca.nav4android.subsonic.models.ArtistID3;
import io.github.jimenezgarciaca.nav4android.util.Constants;
import io.github.jimenezgarciaca.nav4android.util.MusicUtil;
import io.github.jimenezgarciaca.nav4android.util.TileSizeManager;

import java.util.Collections;
import java.util.List;

@UnstableApi
public class ArtistAdapter extends RecyclerView.Adapter<ArtistAdapter.ViewHolder> implements StandardViewTypeAdapter {
    private final ClickCallback click;
    private final boolean mix;
    private final boolean bestOf;

    private int sizePx = 400;
    private List<ArtistID3> artists;

    public ArtistAdapter(ClickCallback click, Boolean mix, Boolean bestOf) {
        this.click = click;
        this.mix = mix;
        this.bestOf = bestOf;
        this.artists = Collections.emptyList();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemLibraryArtistBinding view = ItemLibraryArtistBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false);

        TileSizeManager.getInstance().calculateTileSize(parent.getContext());
        sizePx = TileSizeManager.getInstance().getTileSizePx(parent.getContext());

        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(ViewHolder holder, int position) {
        ViewGroup.LayoutParams lp = holder.item.artistCoverImageView.getLayoutParams();
        lp.width = sizePx;
        lp.height = sizePx;
        holder.item.artistCoverImageView.setLayoutParams(lp);

        ArtistID3 artist = artists.get(position);

        holder.item.artistNameLabel.setText(artist.getName());

        CustomGlideRequest.Builder
                .from(holder.itemView.getContext(), artist.getCoverArtId(), CustomGlideRequest.ResourceType.Artist)
                .build()
                .into(holder.item.artistCoverImageView);
    }

    @Override
    public int getItemCount() {
        return artists.size();
    }

    public ArtistID3 getItem(int position) {
        return artists.get(position);
    }

    public void setItems(List<ArtistID3> artists) {
        this.artists = artists;
        notifyDataSetChanged();
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    public class ViewHolder extends RecyclerView.ViewHolder {
        ItemLibraryArtistBinding item;

        ViewHolder(ItemLibraryArtistBinding item) {
            super(item.getRoot());

            this.item = item;

            item.artistNameLabel.setSelected(true);

            itemView.setOnClickListener(v -> onClick());
            itemView.setOnLongClickListener(v -> onLongClick());
        }

        public void onClick() {
            int position = getBindingAdapterPosition();
            if (position == RecyclerView.NO_POSITION) return;
            Bundle bundle = new Bundle();
            bundle.putParcelable(Constants.ARTIST_OBJECT, artists.get(position).strippedForNav());
            bundle.putBoolean(Constants.MEDIA_MIX, mix);
            bundle.putBoolean(Constants.MEDIA_BEST_OF, bestOf);

            click.onArtistClick(bundle);
        }

        public boolean onLongClick() {
            int position = getBindingAdapterPosition();
            if (position == RecyclerView.NO_POSITION) return true;
            Bundle bundle = new Bundle();
            bundle.putParcelable(Constants.ARTIST_OBJECT, artists.get(position).strippedForNav());

            click.onArtistLongClick(bundle);

            return true;
        }
    }
}
