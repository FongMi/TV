package com.fongmi.android.tv.ui.adapter;

import androidx.recyclerview.widget.DiffUtil;

import com.fongmi.android.tv.bean.Channel;

import java.util.List;

final class ChannelDiffCallback extends DiffUtil.Callback {

    private final List<Channel> previous;
    private final List<Channel> next;

    private ChannelDiffCallback(List<Channel> previous, List<Channel> next) {
        this.previous = previous;
        this.next = next;
    }

    static DiffUtil.DiffResult calculate(List<Channel> previous, List<Channel> next) {
        return DiffUtil.calculateDiff(new ChannelDiffCallback(previous, next));
    }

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
        return previous.get(oldPosition) == next.get(newPosition);
    }
}
