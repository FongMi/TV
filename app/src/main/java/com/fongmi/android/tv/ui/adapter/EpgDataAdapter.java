package com.fongmi.android.tv.ui.adapter;

import android.text.Layout;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.bean.EpgData;
import com.fongmi.android.tv.databinding.AdapterEpgDataBinding;

import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

public class EpgDataAdapter extends RecyclerView.Adapter<EpgDataAdapter.ViewHolder> {

    private final Consumer<EpgData> onClick;
    private List<EpgData> items = Collections.emptyList();
    private long catchupStart;
    private EpgData selected;

    public EpgDataAdapter(Consumer<EpgData> onClick) {
        this.onClick = onClick;
    }

    public static int getContentWidth(ViewGroup parent, List<EpgData> items) {
        AdapterEpgDataBinding row = inflateRow(parent);
        float titleWidth = 0;
        for (EpgData item : items) titleWidth = Math.max(titleWidth, Layout.getDesiredWidth(item.getTitle(), row.title.getPaint()));
        View view = row.getRoot();
        ViewGroup.MarginLayoutParams time = (ViewGroup.MarginLayoutParams) row.time.getLayoutParams();
        return view.getPaddingStart() + view.getPaddingEnd() + time.width + time.getMarginStart() + time.getMarginEnd() + (int) Math.ceil(titleWidth);
    }

    private static AdapterEpgDataBinding inflateRow(ViewGroup parent) {
        AdapterEpgDataBinding row = AdapterEpgDataBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false);
        ViewGroup.LayoutParams time = row.time.getLayoutParams();
        int padding = row.time.getCompoundPaddingLeft() + row.time.getCompoundPaddingRight();
        time.width = (int) Math.ceil(Layout.getDesiredWidth("88:88 ~ 88:88", row.time.getPaint())) + padding + 1;
        return row;
    }

    public void setPrograms(List<EpgData> next, long catchupStart, @Nullable EpgData selected) {
        DiffUtil.DiffResult diff = calculateDiff(next, catchupStart, selected);
        items = next;
        this.catchupStart = catchupStart;
        this.selected = selected;
        for (EpgData item : items) item.setSelected(selected);
        diff.dispatchUpdatesTo(this);
    }

    private DiffUtil.DiffResult calculateDiff(List<EpgData> next, long catchupStart, @Nullable EpgData selected) {
        List<EpgData> previous = items;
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
                return sameSelection && sameRangeLabel && oldItem.getStart().equals(newItem.getStart()) && oldItem.getEnd().equals(newItem.getEnd());
            }
        }, false);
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
        ViewHolder holder = new ViewHolder(inflateRow(parent));
        holder.itemView.setOnClickListener(view -> onClick(holder.getBindingAdapterPosition()));
        return holder;
    }

    private void onClick(int position) {
        if (position == RecyclerView.NO_POSITION) return;
        EpgData item = items.get(position);
        if (item.isFuture()) return;
        item.setSelected(selected);
        onClick.accept(item);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        EpgData item = items.get(position);
        holder.binding.time.setText(item.getClockRange());
        holder.binding.title.setText(item.getTitle());
        holder.binding.catchupRange.setVisibility(item.isOutsideCatchupRange(catchupStart) ? View.VISIBLE : View.GONE);
        holder.setSelected(item.equals(selected));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position, @NonNull List<Object> payloads) {
        if (!payloads.isEmpty() && payloads.stream().allMatch(Boolean.TRUE::equals)) holder.setSelected(items.get(position).equals(selected));
        else onBindViewHolder(holder, position);
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {

        private final AdapterEpgDataBinding binding;

        private ViewHolder(@NonNull AdapterEpgDataBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
            itemView.setOnFocusChangeListener((view, hasFocus) -> binding.title.setSelected(hasFocus || view.isSelected()));
        }

        private void setSelected(boolean selected) {
            itemView.setSelected(selected);
            binding.title.setSelected(selected || itemView.hasFocus());
        }
    }
}
