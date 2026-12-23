package com.fongmi.android.tv.ui.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.bean.Epg;
import com.fongmi.android.tv.bean.EpgData;
import com.fongmi.android.tv.databinding.AdapterEpgDataBinding;
import com.fongmi.android.tv.utils.EpgLayout;

import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

public abstract class BaseEpgDataAdapter extends RecyclerView.Adapter<BaseEpgDataAdapter.ViewHolder> {

    private final Consumer<EpgData> onClick;
    private List<EpgData> items = Collections.emptyList();
    private LocalDate today;
    private long catchupStart;
    private EpgData selected;

    protected BaseEpgDataAdapter(Consumer<EpgData> onClick) {
        this.onClick = onClick;
    }

    public void setEpg(Epg epg, LocalDate today, long catchupStart, @Nullable EpgData selected) {
        List<EpgData> next = epg.getList();
        DiffUtil.DiffResult diff = calculateDiff(next, today, catchupStart, selected);
        this.items = next;
        this.today = today;
        this.catchupStart = catchupStart;
        this.selected = selected;
        for (EpgData item : items) item.setSelected(selected);
        diff.dispatchUpdatesTo(this);
    }

    private DiffUtil.DiffResult calculateDiff(List<EpgData> next, LocalDate today, long catchupStart, @Nullable EpgData selected) {
        List<EpgData> previous = items;
        boolean dateChanged = !today.equals(this.today);
        long previousStart = this.catchupStart;
        EpgData previousSelection = this.selected;
        return DiffUtil.calculateDiff(new DiffUtil.Callback() {
            @Override
            public int getOldListSize() {
                return previous.size();
            }

            @Override
            public int getNewListSize() {
                return next.size();
            }

            @Override
            public boolean areItemsTheSame(int oldPosition, int newPosition) {
                return previous.get(oldPosition).equals(next.get(newPosition));
            }

            @Override
            public boolean areContentsTheSame(int oldPosition, int newPosition) {
                EpgData oldItem = previous.get(oldPosition);
                EpgData newItem = next.get(newPosition);
                boolean sameSelection = oldItem.equals(previousSelection) == newItem.equals(selected);
                boolean sameRangeLabel = oldItem.isOutsideCatchupRange(previousStart) == newItem.isOutsideCatchupRange(catchupStart);
                return !dateChanged && sameSelection && sameRangeLabel && oldItem.getStart().equals(newItem.getStart()) && oldItem.getEnd().equals(newItem.getEnd());
            }
        }, false);
    }

    public void clear() {
        int size = items.size();
        items = Collections.emptyList();
        selected = null;
        if (size > 0) notifyItemRangeRemoved(0, size);
    }

    public void setSelected(@Nullable EpgData selected) {
        EpgData previous = this.selected;
        this.selected = selected;
        for (int i = 0; i < items.size(); i++) {
            EpgData item = items.get(i);
            boolean shouldSelect = item.equals(selected);
            item.setSelected(shouldSelect);
            if (item.equals(previous) != shouldSelect) notifyItemChanged(i, Boolean.TRUE);
        }
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ViewHolder holder = new ViewHolder(AdapterEpgDataBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        holder.itemView.setOnClickListener(view -> onClick(holder.getBindingAdapterPosition()));
        return holder;
    }

    private void onClick(int position) {
        if (position == RecyclerView.NO_POSITION) return;
        EpgData item = items.get(position);
        item.setSelected(selected);
        if (!item.isFuture()) onClick.accept(item);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        EpgData item = items.get(position);
        holder.binding.time.setText(EpgLayout.getTime(holder.itemView.getContext(), item, today));
        holder.binding.title.setText(item.getTitle());
        holder.binding.catchupRange.setVisibility(item.isOutsideCatchupRange(catchupStart) ? View.VISIBLE : View.GONE);
        holder.itemView.setSelected(item.equals(selected));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position, @NonNull List<Object> payloads) {
        if (!payloads.isEmpty() && payloads.stream().allMatch(Boolean.TRUE::equals)) holder.itemView.setSelected(items.get(position).equals(selected));
        else onBindViewHolder(holder, position);
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {

        final AdapterEpgDataBinding binding;

        ViewHolder(@NonNull AdapterEpgDataBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
