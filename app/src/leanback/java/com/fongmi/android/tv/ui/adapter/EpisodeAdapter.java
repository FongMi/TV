package com.fongmi.android.tv.ui.adapter;

import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.databinding.AdapterEpisodeBinding;
import com.fongmi.android.tv.utils.ResUtil;

import java.util.ArrayList;
import java.util.List;

public class EpisodeAdapter extends RecyclerView.Adapter<EpisodeAdapter.ViewHolder> {

    private final OnClickListener mListener;
    private final List<Episode> mItems;
    private final int maxWidth;
    private int nextFocusDown;
    private int nextFocusUp;
    private boolean verticalGrid;
    private int columnWidth;
    private int rowHeight;
    private int spanCount;

    public EpisodeAdapter(OnClickListener listener) {
        mListener = listener;
        mItems = new ArrayList<>();
        maxWidth = ResUtil.getScreenWidth() - ResUtil.dp2px(48);
        columnWidth = ViewGroup.LayoutParams.WRAP_CONTENT;
        rowHeight = ViewGroup.LayoutParams.WRAP_CONTENT;
        spanCount = 1;
    }

    public void addAll(List<Episode> items) {
        mItems.clear();
        mItems.addAll(items);
        notifyDataSetChanged();
    }

    public void clear() {
        mItems.clear();
        notifyDataSetChanged();
    }

    public int getPosition() {
        for (int i = 0; i < mItems.size(); i++) if (mItems.get(i).isSelected()) return i;
        return 0;
    }

    public Episode getActivated() {
        return mItems.isEmpty() ? new Episode() : mItems.get(getPosition());
    }

    public Episode getNext() {
        int current = getPosition();
        int max = getItemCount() - 1;
        current = ++current > max ? max : current;
        return mItems.get(current);
    }

    public Episode getPrev() {
        int current = getPosition();
        current = --current < 0 ? 0 : current;
        return mItems.get(current);
    }

    public void setLayout(boolean verticalGrid, int spanCount, int columnWidth, int rowHeight) {
        this.verticalGrid = verticalGrid;
        this.spanCount = Math.max(1, spanCount);
        this.columnWidth = columnWidth;
        this.rowHeight = rowHeight;
    }

    public void setNextFocusDown(int nextFocusDown) {
        this.nextFocusDown = nextFocusDown;
    }

    public void setNextFocusUp(int nextFocusUp) {
        this.nextFocusUp = nextFocusUp;
    }

    public void applyFocus(View view, int position) {
        boolean canExitUp = !verticalGrid || position < spanCount;
        boolean canExitDown = !verticalGrid || position + spanCount >= getItemCount();
        view.setNextFocusUpId(canExitUp && nextFocusUp != 0 ? nextFocusUp : View.NO_ID);
        view.setNextFocusDownId(canExitDown && nextFocusDown != 0 ? nextFocusDown : View.NO_ID);
    }

    @Override
    public int getItemCount() {
        return mItems.size();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(AdapterEpisodeBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Episode item = mItems.get(position);
        int targetWidth = verticalGrid ? columnWidth : ViewGroup.LayoutParams.WRAP_CONTENT;
        int targetHeight = verticalGrid && rowHeight > 0 ? rowHeight : ViewGroup.LayoutParams.WRAP_CONTENT;
        ViewGroup.LayoutParams params = holder.binding.text.getLayoutParams();
        if (params != null && (params.width != targetWidth || params.height != targetHeight)) {
            params.width = targetWidth;
            params.height = targetHeight;
            holder.binding.text.setLayoutParams(params);
        }
        holder.binding.text.setMaxWidth(verticalGrid && columnWidth > 0 ? columnWidth : maxWidth);
        holder.binding.text.setGravity(verticalGrid ? Gravity.START | Gravity.CENTER_VERTICAL : Gravity.CENTER);
        applyFocus(holder.binding.text, position);
        holder.binding.text.setSelected(item.isSelected());
        holder.binding.text.setText(item.getDesc().concat(item.getName()));
        holder.binding.getRoot().setOnClickListener(v -> mListener.onItemClick(item));
    }

    @Override
    public void onViewAttachedToWindow(@NonNull ViewHolder holder) {
        super.onViewAttachedToWindow(holder);
        int position = holder.getBindingAdapterPosition();
        if (position != RecyclerView.NO_POSITION) applyFocus(holder.binding.text, position);
    }

    public interface OnClickListener {

        void onItemClick(Episode item);
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {

        private final AdapterEpisodeBinding binding;

        ViewHolder(@NonNull AdapterEpisodeBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
