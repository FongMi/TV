package com.fongmi.android.tv.ui.adapter;

import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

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
    private final int defaultMaxWidth;
    private int maxWidth;
    private int nextFocusDown;
    private int nextFocusUp;
    private boolean verticalGrid;
    private int rowHeight;
    private int spanCount;
    private int version;

    public EpisodeAdapter(OnClickListener listener) {
        mListener = listener;
        mItems = new ArrayList<>();
        defaultMaxWidth = ResUtil.getScreenWidth() - ResUtil.dp2px(48);
        maxWidth = defaultMaxWidth;
        rowHeight = ViewGroup.LayoutParams.WRAP_CONTENT;
        spanCount = 1;
    }

    public void addAll(List<Episode> items) {
        version++;
        if (mItems != items) {
            mItems.clear();
            mItems.addAll(items);
        }
        notifyDataSetChanged();
    }

    public void clear() {
        version++;
        mItems.clear();
        notifyDataSetChanged();
    }

    public int getVersion() {
        return version;
    }

    public List<Episode> getItems() {
        return mItems;
    }

    public int findSelectedPosition() {
        for (int i = 0; i < mItems.size(); i++) if (mItems.get(i).isSelected()) return i;
        return -1;
    }

    public int getPosition() {
        int selected = findSelectedPosition();
        return selected >= 0 ? selected : 0;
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

    public void setLayout(boolean verticalGrid, int spanCount, int rowHeight, int maxWidth) {
        this.verticalGrid = verticalGrid;
        this.spanCount = Math.max(1, spanCount);
        this.rowHeight = rowHeight;
        this.maxWidth = maxWidth > 0 ? maxWidth : defaultMaxWidth;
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

    public void applyLayout(View view) {
        int targetWidth = verticalGrid ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT;
        int targetHeight = verticalGrid && rowHeight > 0 ? rowHeight : ViewGroup.LayoutParams.WRAP_CONTENT;
        ViewGroup.LayoutParams params = view.getLayoutParams();
        if (params != null && (params.width != targetWidth || params.height != targetHeight)) {
            params.width = targetWidth;
            params.height = targetHeight;
            view.setLayoutParams(params);
        }
        if (view instanceof TextView textView) {
            textView.setMaxWidth(verticalGrid ? Integer.MAX_VALUE : maxWidth);
            textView.setGravity(verticalGrid ? Gravity.START | Gravity.CENTER_VERTICAL : Gravity.CENTER);
        }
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
        applyLayout(holder.binding.text);
        applyFocus(holder.binding.text, position);
        holder.binding.text.setSelected(item.isSelected());
        holder.binding.text.setText(item.getDesc().concat(item.getName()));
        holder.binding.getRoot().setOnClickListener(v -> mListener.onItemClick(item));
    }

    @Override
    public void onViewAttachedToWindow(@NonNull ViewHolder holder) {
        super.onViewAttachedToWindow(holder);
        applyLayout(holder.binding.text);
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
