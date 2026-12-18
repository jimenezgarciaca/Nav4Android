package io.github.jimenezgarciaca.nav4android.ui.home;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import io.github.jimenezgarciaca.nav4android.databinding.ItemHomeQuickAccessBinding;
import com.bumptech.glide.Glide;
import io.github.jimenezgarciaca.nav4android.glide.CustomGlideRequest;

import java.util.ArrayList;
import java.util.List;

/** Cuadrícula de accesos rápidos del inicio. */
public class HomeQuickAccessAdapter extends RecyclerView.Adapter<HomeQuickAccessAdapter.ViewHolder> {
    private final HomeItem.Listener listener;
    private List<HomeItem> items = new ArrayList<>();

    public HomeQuickAccessAdapter(HomeItem.Listener listener) {
        this.listener = listener;
    }

    public void setItems(List<HomeItem> items) {
        this.items = new ArrayList<>(items);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(ItemHomeQuickAccessBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        HomeItem item = items.get(position);
        holder.bind.quickTitle.setText(item.title);

        if (item.backgroundRes() != 0) {
            // Si la vista reciclada tenía una carátula en carga, que no llegue después y la tape.
            Glide.with(holder.itemView).clear(holder.bind.quickCover);
            holder.bind.quickCover.setImageResource(item.backgroundRes());
            holder.bind.quickIcon.setImageResource(item.iconRes());
            holder.bind.quickIcon.setVisibility(View.VISIBLE);
        } else {
            holder.bind.quickIcon.setVisibility(View.GONE);
            CustomGlideRequest.Builder
                    .from(holder.itemView.getContext(), item.coverArtId, CustomGlideRequest.ResourceType.Album)
                    .build()
                    .into(holder.bind.quickCover);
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
        final ItemHomeQuickAccessBinding bind;

        ViewHolder(ItemHomeQuickAccessBinding bind) {
            super(bind.getRoot());
            this.bind = bind;
        }
    }
}
