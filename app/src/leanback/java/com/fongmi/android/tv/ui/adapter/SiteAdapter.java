package com.fongmi.android.tv.ui.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.databinding.AdapterSiteBinding;
import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.List;

public class SiteAdapter extends RecyclerView.Adapter<SiteAdapter.ViewHolder> {

    private final OnClickListener listener;
    private final List<Site> mItems;
    private final boolean search;
    private final boolean change;

    public SiteAdapter(OnClickListener listener, boolean search, boolean change) {
        this.listener = listener;
        this.search = search;
        this.change = change;
        this.mItems = new ArrayList<>();
        for (Site site : VodConfig.get().getSites()) if (!site.isHide()) mItems.add(site);
    }

    public interface OnClickListener {

        void onItemClick(Site item);
    }

    public List<Site> getItems() {
        return mItems;
    }

    @Override
    public int getItemCount() {
        return mItems.size();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(AdapterSiteBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Site item = mItems.get(position);
        AdapterSiteBinding binding = holder.binding;
        boolean selectable = !search || change;
        binding.text.setText(item.getName());
        binding.text.setChecked(selectable && item.isSelected());
        binding.text.setEnabled(selectable);
        binding.text.setFocusableInTouchMode(selectable);
        binding.text.setFocusable(selectable);
        binding.text.setOnClickListener(view -> listener.onItemClick(item));
        bindAction(binding.search, search, item.isSearchable(), R.drawable.ic_action_search);
        bindAction(binding.change, change, item.isChangeable(), R.drawable.ic_site_change);
        binding.search.setOnClickListener(view -> toggleSearch(position, item));
        binding.change.setOnClickListener(view -> toggleChange(position, item));
        binding.search.setOnLongClickListener(view -> setAll(true, !item.isSearchable()));
        binding.change.setOnLongClickListener(view -> setAll(false, !item.isChangeable()));
    }

    private void bindAction(MaterialButton button, boolean visible, boolean checked, int icon) {
        button.setVisibility(visible ? View.VISIBLE : View.GONE);
        button.setChecked(checked);
        button.setIconResource(checked ? icon : R.drawable.ic_action_block);
    }

    private void toggleSearch(int position, Site item) {
        item.setSearchable(!item.isSearchable()).saveSettings();
        notifyItemChanged(position);
    }

    private void toggleChange(int position, Site item) {
        item.setChangeable(!item.isChangeable()).saveSettings();
        notifyItemChanged(position);
    }

    private boolean setAll(boolean search, boolean enabled) {
        for (Site item : mItems) {
            if (search) item.setSearchable(enabled);
            else item.setChangeable(enabled);
        }
        Site.saveSettings(mItems);
        notifyItemRangeChanged(0, getItemCount());
        return true;
    }

    public class ViewHolder extends RecyclerView.ViewHolder {

        private final AdapterSiteBinding binding;

        ViewHolder(@NonNull AdapterSiteBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
