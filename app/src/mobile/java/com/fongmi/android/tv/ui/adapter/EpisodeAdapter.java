package com.fongmi.android.tv.ui.adapter;

import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.media3.common.MediaMetadata;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.databinding.AdapterEpisodeGridBinding;
import com.fongmi.android.tv.databinding.AdapterEpisodeHoriBinding;
import com.fongmi.android.tv.ui.base.BaseEpisodeHolder;
import com.fongmi.android.tv.ui.base.ViewType;
import com.fongmi.android.tv.ui.holder.EpisodeGridHolder;
import com.fongmi.android.tv.ui.holder.EpisodeHoriHolder;

import java.util.ArrayList;
import java.util.List;

public class EpisodeAdapter extends RecyclerView.Adapter<BaseEpisodeHolder> {

    private final OnClickListener listener;
    private final List<Episode> mItems;
    private final EpisodeLabels labels = new EpisodeLabels();
    private final int viewType;
    private List<String> pageLabels;

    public EpisodeAdapter(OnClickListener listener, int viewType) {
        this(listener, viewType, new ArrayList<>(), null);
    }

    public EpisodeAdapter(OnClickListener listener, int viewType, ArrayList<Episode> items, List<String> pageLabels) {
        this.listener = listener;
        this.viewType = viewType;
        this.mItems = items;
        this.pageLabels = pageLabels;
        if (pageLabels == null) labels.update(mItems);
    }

    public interface OnClickListener {

        void onItemClick(Episode item);
    }

    public void addAll(List<Episode> items) {
        mItems.clear();
        mItems.addAll(items);
        pageLabels = null;
        labels.update(mItems);
        notifyDataSetChanged();
    }

    public boolean hasCompactNames() {
        return labels.hasCompactNames();
    }

    public String getLabel(int position) {
        return pageLabels == null ? labels.get(mItems.get(position)) : pageLabels.get(position);
    }

    public void bindPlaybackTitle(TextView title, TextView subtitle, MediaMetadata metadata, boolean push) {
        labels.bindPlaybackTitle(title, subtitle, metadata, mItems, push);
    }

    public int getPosition() {
        for (int i = 0; i < mItems.size(); i++) if (mItems.get(i).isSelected()) return i;
        return 0;
    }

    public int getPosition(Episode item) {
        return mItems.indexOf(item);
    }

    public Episode getActivated() {
        return mItems.get(getPosition());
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

    public List<Episode> getItems() {
        return mItems;
    }

    public boolean isEmpty() {
        return getItemCount() == 0;
    }

    @Override
    public int getItemCount() {
        return mItems.size();
    }

    @Override
    public int getItemViewType(int position) {
        return viewType;
    }

    @Override
    public void onBindViewHolder(@NonNull BaseEpisodeHolder holder, int position) {
        holder.initView(mItems.get(position), getLabel(position));
    }

    @NonNull
    @Override
    public BaseEpisodeHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == ViewType.HORI) return new EpisodeHoriHolder(AdapterEpisodeHoriBinding.inflate(inflater, parent, false), listener);
        return new EpisodeGridHolder(AdapterEpisodeGridBinding.inflate(inflater, parent, false), listener);
    }
}
