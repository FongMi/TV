package com.fongmi.android.tv.ui.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.AdapterArrayBinding;
import com.fongmi.android.tv.utils.ResUtil;

import java.util.ArrayList;
import java.util.List;

public class ArrayAdapter extends RecyclerView.Adapter<ArrayAdapter.ViewHolder> {

    private final OnClickListener mListener;
    private final List<String> mItems;
    private final String backward;
    private final String forward;
    private final String reverse;
    private int nextFocusDown;
    private int nextFocusUp;

    public ArrayAdapter(OnClickListener listener) {
        mListener = listener;
        mItems = new ArrayList<>();
        forward = ResUtil.getString(R.string.play_forward);
        reverse = ResUtil.getString(R.string.play_reverse);
        backward = ResUtil.getString(R.string.play_backward);
        nextFocusDown = R.id.part;
        nextFocusUp = R.id.episode;
    }

    public void addAll(List<String> items) {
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
        String text = mItems.get(position);
        holder.binding.text.setText(text);
        applyFocus(holder.binding.text);
        if (text.equals(reverse)) {
            holder.binding.text.setOnFocusChangeListener(null);
            holder.binding.getRoot().setOnClickListener(view -> mListener.onRevSort());
        } else if (text.equals(backward) || text.equals(forward)) {
            holder.binding.text.setOnFocusChangeListener(null);
            holder.binding.getRoot().setOnClickListener(view -> mListener.onRevPlay(holder.binding.text));
        } else {
            holder.binding.text.setOnFocusChangeListener((view, hasFocus) -> onRangeFocus(holder, hasFocus));
            holder.binding.getRoot().setOnClickListener(null);
        }
    }

    private void onRangeFocus(ViewHolder holder, boolean hasFocus) {
        if (!hasFocus) return;
        int position = holder.getBindingAdapterPosition();
        if (position > 1) mListener.onArrayFocus(position);
    }

    @Override
    public void onViewAttachedToWindow(@NonNull ViewHolder holder) {
        super.onViewAttachedToWindow(holder);
        applyFocus(holder.binding.text);
    }

    public interface OnClickListener {

        void onRevSort();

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
