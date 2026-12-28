package com.fongmi.android.tv.ui.adapter;

import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.media3.common.MediaMetadata;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.utils.ResUtil;

import java.util.ArrayList;
import java.util.List;

public class EpisodeAdapter extends RecyclerView.Adapter<EpisodeAdapter.ViewHolder> {

    private final OnClickListener mListener;
    private final List<Episode> mItems;
    private final int defaultMaxWidth;
    private final boolean fullWidth;
    private final EpisodeLabels labels = new EpisodeLabels();
    private int maxWidth;
    private int nextFocusDown;
    private int nextFocusUp;
    private int rowHeight;
    private int columns;

    public EpisodeAdapter(OnClickListener listener) {
        this(listener, false);
    }

    public EpisodeAdapter(OnClickListener listener, boolean fullWidth) {
        mListener = listener;
        this.fullWidth = fullWidth;
        mItems = new ArrayList<>();
        defaultMaxWidth = ResUtil.getScreenWidth() - ResUtil.dp2px(48);
        maxWidth = defaultMaxWidth;
        rowHeight = ViewGroup.LayoutParams.WRAP_CONTENT;
        columns = 1;
    }

    public void addAll(List<Episode> items) {
        if (mItems != items) {
            mItems.clear();
            mItems.addAll(items);
        }
        labels.update(mItems);
        notifyDataSetChanged();
    }

    public boolean hasCompactNames() {
        return labels.hasCompactNames();
    }

    public String getLabel(Episode item) {
        return labels.get(item);
    }

    public void bindPlaybackTitle(TextView title, TextView subtitle, MediaMetadata metadata, boolean push) {
        labels.bindPlaybackTitle(title, subtitle, metadata, mItems, push);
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

    public void setLayout(int columns, int rowHeight, int maxWidth) {
        this.columns = columns;
        this.rowHeight = rowHeight;
        this.maxWidth = maxWidth > 0 ? maxWidth : defaultMaxWidth;
    }

    public void setNextFocusDown(int nextFocusDown) {
        this.nextFocusDown = nextFocusDown;
    }

    public void setNextFocusUp(int nextFocusUp) {
        this.nextFocusUp = nextFocusUp;
    }

    private boolean isGrid() {
        return columns > 1;
    }

    public int getHorizontalPosition(int position, boolean forward) {
        int next = position + (forward ? 1 : -1);
        if (next < 0 || next >= getItemCount() || (isGrid() && position / columns != next / columns)) return RecyclerView.NO_POSITION;
        return next;
    }

    public int getVerticalPosition(int position, boolean down) {
        int next = position + (down ? columns : -columns);
        return isGrid() && next >= 0 && next < getItemCount() ? next : RecyclerView.NO_POSITION;
    }

    public void applyFocus(View view, int position) {
        boolean rtl = view.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        view.setNextFocusLeftId(isGrid() && getHorizontalPosition(position, rtl) == RecyclerView.NO_POSITION ? view.getId() : View.NO_ID);
        view.setNextFocusRightId(isGrid() && getHorizontalPosition(position, !rtl) == RecyclerView.NO_POSITION ? view.getId() : View.NO_ID);
        view.setNextFocusUpId(getVerticalPosition(position, false) == RecyclerView.NO_POSITION && nextFocusUp != 0 ? nextFocusUp : View.NO_ID);
        view.setNextFocusDownId(getVerticalPosition(position, true) == RecyclerView.NO_POSITION && nextFocusDown != 0 ? nextFocusDown : View.NO_ID);
    }

    public void applyLayout(View view) {
        int targetWidth = isGrid() || fullWidth ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT;
        int targetHeight = isGrid() && rowHeight > 0 ? rowHeight : ViewGroup.LayoutParams.WRAP_CONTENT;
        ViewGroup.LayoutParams params = view.getLayoutParams();
        if (params != null && (params.width != targetWidth || params.height != targetHeight)) {
            params.width = targetWidth;
            params.height = targetHeight;
            view.setLayoutParams(params);
        }
        if (view instanceof TextView textView) {
            textView.setMaxWidth(isGrid() ? Integer.MAX_VALUE : maxWidth);
            textView.setGravity(isGrid() ? Gravity.START | Gravity.CENTER_VERTICAL : Gravity.CENTER);
        }
    }

    @Override
    public int getItemCount() {
        return mItems.size();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        int layout = fullWidth ? R.layout.adapter_playback_choice : R.layout.adapter_episode;
        return new ViewHolder((TextView) LayoutInflater.from(parent.getContext()).inflate(layout, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Episode item = mItems.get(position);
        applyLayout(holder.text);
        applyFocus(holder.text, position);
        holder.text.setSelected(item.isSelected());
        holder.text.setText(getLabel(item));
        holder.text.setOnClickListener(v -> mListener.onItemClick(item));
    }

    @Override
    public void onViewAttachedToWindow(@NonNull ViewHolder holder) {
        super.onViewAttachedToWindow(holder);
        applyLayout(holder.text);
        int position = holder.getBindingAdapterPosition();
        if (position != RecyclerView.NO_POSITION) applyFocus(holder.text, position);
    }

    public interface OnClickListener {

        void onItemClick(Episode item);
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {

        private final TextView text;

        ViewHolder(@NonNull TextView text) {
            super(text);
            this.text = text;
        }
    }
}
