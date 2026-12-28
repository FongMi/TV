package com.fongmi.android.tv.ui.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.StringRes;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.LiveConfig;
import com.fongmi.android.tv.bean.Live;
import com.fongmi.android.tv.databinding.AdapterLiveBinding;
import com.fongmi.android.tv.utils.ResUtil;

import java.util.List;
import java.util.function.Consumer;

public class LiveAdapter extends RecyclerView.Adapter<LiveAdapter.ViewHolder> {

    private final OnClickListener listener;
    private final Consumer<Live> onSelect;
    private final List<Live> mItems;

    public LiveAdapter(OnClickListener listener) {
        this(listener::onItemClick, listener);
    }

    public LiveAdapter(Consumer<Live> onSelect) {
        this(onSelect, null);
    }

    private LiveAdapter(Consumer<Live> onSelect, OnClickListener listener) {
        this.listener = listener;
        this.onSelect = onSelect;
        this.mItems = LiveConfig.get().getLives();
    }

    public interface OnClickListener {

        void onItemClick(Live item);

        void onBootClick(int position, Live item);

        void onPassClick(int position, Live item);

        boolean onBootLongClick(Live item);

        boolean onPassLongClick(Live item);
    }

    @Override
    public int getItemCount() {
        return mItems.size();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(AdapterLiveBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Live item = mItems.get(position);
        holder.binding.text.setText(item.getName());
        holder.binding.text.setSelected(item.isSelected());
        holder.binding.boot.setIconResource(item.getBootIcon());
        holder.binding.pass.setIconResource(item.getPassIcon());
        holder.binding.boot.setChecked(item.isBoot());
        holder.binding.pass.setChecked(!item.isPass());
        holder.binding.boot.setContentDescription(getActionDescription(R.string.dialog_action_live_boot, item.isBoot()));
        holder.binding.pass.setContentDescription(getActionDescription(R.string.dialog_action_live_password, !item.isPass()));
        holder.binding.boot.setVisibility(listener == null ? View.GONE : View.VISIBLE);
        holder.binding.pass.setVisibility(listener == null ? View.GONE : View.VISIBLE);
        holder.binding.text.setOnClickListener(v -> onSelect.accept(item));
        if (listener == null) return;
        holder.binding.boot.setOnClickListener(v -> listener.onBootClick(position, item));
        holder.binding.pass.setOnClickListener(v -> listener.onPassClick(position, item));
        holder.binding.boot.setOnLongClickListener(v -> listener.onBootLongClick(item));
        holder.binding.pass.setOnLongClickListener(v -> listener.onPassLongClick(item));
    }

    private static String getActionDescription(@StringRes int action, boolean enabled) {
        return ResUtil.getString(R.string.dialog_action_toggle_hint, ResUtil.getString(action), ResUtil.getString(enabled ? R.string.setting_on : R.string.setting_off));
    }

    public class ViewHolder extends RecyclerView.ViewHolder {

        private final AdapterLiveBinding binding;

        ViewHolder(@NonNull AdapterLiveBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
