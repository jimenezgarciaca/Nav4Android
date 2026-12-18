package io.github.jimenezgarciaca.nav4android.ui.home;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import io.github.jimenezgarciaca.nav4android.databinding.ItemHomeCardBinding;
import com.bumptech.glide.Glide;
import io.github.jimenezgarciaca.nav4android.glide.CustomGlideRequest;

import java.util.ArrayList;
import java.util.List;

/** Fila horizontal de tarjetas del inicio (álbumes o mezclas). */
public class HomeCardAdapter extends RecyclerView.Adapter<HomeCardAdapter.ViewHolder> {
    private final HomeItem.Listener listener;
    private List<HomeItem> items = new ArrayList<>();

    public HomeCardAdapter(HomeItem.Listener listener) {
        this.listener = listener;
    }

    public void setItems(List<HomeItem> items) {
        this.items = new ArrayList<>(items);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(ItemHomeCardBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        HomeItem item = items.get(position);
        holder.bind.cardTitle.setText(item.title);
        holder.bind.cardSubtitle.setText(item.subtitle);
        holder.bind.cardSubtitle.setVisibility(item.subtitle == null || item.subtitle.isEmpty() ? View.GONE : View.VISIBLE);
        // Los álbumes llevan una línea de artista; las mezclas, dos de descripción.
        holder.bind.cardSubtitle.setMaxLines(item.kind == HomeItem.Kind.ALBUM ? 1 : 2);

        if (item.backgroundRes() != 0) {
            // Si la vista reciclada tenía una carátula en carga, que no llegue después y la tape.
            Glide.with(holder.itemView).clear(holder.bind.cardCover);
            holder.bind.cardCover.setImageResource(item.backgroundRes());
            holder.bind.cardIcon.setImageResource(item.iconRes());
            holder.bind.cardIcon.setVisibility(View.VISIBLE);
        } else {
            holder.bind.cardIcon.setVisibility(View.GONE);
            CustomGlideRequest.Builder
                    .from(holder.itemView.getContext(), item.coverArtId, CustomGlideRequest.ResourceType.Album)
                    .build()
                    .into(holder.bind.cardCover);
        }

        holder.itemView.setOnClickListener(v -> listener.onHomeItemClick(item));
        holder.itemView.setOnLongClickListener(v -> {
            listener.onHomeItemLongClick(item);
            return true;
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final ItemHomeCardBinding bind;

        ViewHolder(ItemHomeCardBinding bind) {
            super(bind.getRoot());
            this.bind = bind;
        }
    }
}
