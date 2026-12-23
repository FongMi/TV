package com.fongmi.android.tv.ui.adapter;

import android.view.ViewGroup;

import androidx.annotation.NonNull;

import com.fongmi.android.tv.bean.EpgData;

public class EpgDataAdapter extends BaseEpgDataAdapter {

    private final OnClickListener mListener;

    public EpgDataAdapter(OnClickListener listener) {
        super(listener::onItemClick);
        mListener = listener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ViewHolder holder = super.onCreateViewHolder(parent, viewType);
        holder.binding.getRoot().setLeftListener(mListener::hideEpg);
        return holder;
    }

    public interface OnClickListener {

        void hideEpg();

        void onItemClick(EpgData item);
    }
}
