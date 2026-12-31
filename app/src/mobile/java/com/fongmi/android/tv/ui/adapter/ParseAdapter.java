package com.fongmi.android.tv.ui.adapter;

import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Parse;

import java.util.List;

public class ParseAdapter extends RecyclerView.Adapter<ParseAdapter.ViewHolder> {

    private final OnClickListener listener;
    private final List<Parse> mItems;

    public ParseAdapter(OnClickListener listener) {
        this.mItems = VodConfig.get().getParses();
        this.listener = listener;
    }

    public interface OnClickListener {

        void onItemClick(Parse item);
    }

    public int getPosition() {
        for (int i = 0; i < mItems.size(); i++) if (mItems.get(i).isSelected()) return i;
        return 0;
    }

    public String getLabel(int position) {
        return mItems.get(position).getName();
    }

    @Override
    public int getItemCount() {
        return mItems.size();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        boolean vertical = parent instanceof RecyclerView list && list.getLayoutManager().canScrollVertically();
        int layout = vertical ? R.layout.adapter_parse_list : R.layout.adapter_parse;
        TextView text = (TextView) LayoutInflater.from(parent.getContext()).inflate(layout, parent, false);
        return new ViewHolder(text);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Parse item = mItems.get(position);
        holder.text.setText(getLabel(position));
        holder.text.setSelected(item.isSelected());
        holder.text.setOnClickListener(v -> listener.onItemClick(item));
    }

    public class ViewHolder extends RecyclerView.ViewHolder {

        private final TextView text;

        ViewHolder(@NonNull TextView text) {
            super(text);
            this.text = text;
        }
    }
}
