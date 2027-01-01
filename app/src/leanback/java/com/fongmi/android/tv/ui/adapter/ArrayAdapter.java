package com.fongmi.android.tv.ui.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.AdapterArrayBinding;
import com.fongmi.android.tv.setting.Setting;

import java.util.ArrayList;
import java.util.List;

public class ArrayAdapter extends RecyclerView.Adapter<ArrayAdapter.ViewHolder> {

    private final OnClickListener mListener;
    private final List<Item> mItems;
    private int nextFocusDown;
    private int nextFocusUp;

    public ArrayAdapter(OnClickListener listener) {
        mListener = listener;
        mItems = new ArrayList<>();
        nextFocusDown = R.id.part;
        nextFocusUp = R.id.episode;
    }

    public void addAll(List<Item> items) {
        mItems.clear();
        mItems.addAll(items);
        notifyDataSetChanged();
    }

    public void clear() {
        mItems.clear();
        notifyDataSetChanged();
    }

    public void setNextFocusDown(int nextFocusDown) {
        this.nextFocusDown = nextFocusDown;
    }

    public void setNextFocusUp(int nextFocusUp) {
        this.nextFocusUp = nextFocusUp;
    }

    public void applyFocus(View view) {
        view.setNextFocusUpId(nextFocusUp != 0 ? nextFocusUp : View.NO_ID);
        view.setNextFocusDownId(nextFocusDown != 0 ? nextFocusDown : View.NO_ID);
    }

    @Override
    public int getItemCount() {
        return mItems.size();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(AdapterArrayBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Item item = mItems.get(position);
        TextView text = holder.binding.text;
        text.setId(item.action() == Action.NAMES ? R.id.episodeNames : R.id.text);
        if (item.action() == Action.NAMES) {
            bindNamesIcon(text);
        } else {
            boolean reverse = item.action() == Action.REVERSE;
            text.setText(reverse ? null : item.title());
            text.setContentDescription(reverse ? item.title() : null);
            ViewCompat.setStateDescription(text, null);
            text.setCompoundDrawablesRelativeWithIntrinsicBounds(reverse ? R.drawable.ic_action_reverse : 0, 0, 0, 0);
        }
        applyFocus(text);
        text.setOnFocusChangeListener(null);
        switch (item.action()) {
            case REVERSE -> text.setOnClickListener(view -> mListener.onRevSort());
            case NAMES -> text.setOnClickListener(view -> {
                mListener.onEpisodeNames();
                bindNamesIcon(text);
            });
            case PLAY_ORDER -> text.setOnClickListener(view -> mListener.onRevPlay(text));
            case RANGE -> {
                text.setOnClickListener(null);
                text.setOnFocusChangeListener((view, hasFocus) -> {
                    if (hasFocus && holder.getBindingAdapterPosition() != RecyclerView.NO_POSITION) mListener.onArrayFocus(item.firstEpisode());
                });
            }
        }
    }

    private void bindNamesIcon(TextView text) {
        boolean compact = Setting.isCompactEpisodeNames();
        int icon = compact ? R.drawable.ic_action_episode_names_compact : R.drawable.ic_action_episode_names_original;
        int action = compact ? R.string.episode_names_original : R.string.episode_names_compact;
        int mode = compact ? R.string.episode_names_compact : R.string.episode_names_original;
        text.setText(null);
        text.setContentDescription(text.getContext().getString(action));
        ViewCompat.setStateDescription(text, text.getContext().getString(R.string.episode_names_state, text.getContext().getString(mode)));
        text.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
    }

    @Override
    public void onViewAttachedToWindow(@NonNull ViewHolder holder) {
        super.onViewAttachedToWindow(holder);
        applyFocus(holder.binding.text);
    }

    public enum Action { REVERSE, NAMES, PLAY_ORDER, RANGE }

    public record Item(Action action, String title, int firstEpisode) {

        public Item(Action action, String title) {
            this(action, title, 0);
        }
    }

    public interface OnClickListener {

        void onRevSort();
        void onEpisodeNames();

        void onRevPlay(TextView view);

        void onArrayFocus(int position);
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {

        private final AdapterArrayBinding binding;

        ViewHolder(@NonNull AdapterArrayBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
