package com.fongmi.android.tv.ui.dialog;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.databinding.DialogSiteBinding;
import com.fongmi.android.tv.impl.SiteListener;
import com.fongmi.android.tv.ui.adapter.SiteAdapter;
import com.fongmi.android.tv.ui.custom.SpaceItemDecoration;
import com.fongmi.android.tv.utils.Notify;

import java.util.List;

public class SiteDialog extends SettingsSheet implements SiteAdapter.OnClickListener {

    private static final String TAG = "sites";

    private DialogSiteBinding binding;
    private SiteAdapter adapter;

    public static SiteDialog create() {
        SiteDialog dialog = new SiteDialog();
        dialog.setArguments(new Bundle());
        return dialog;
    }

    public SiteDialog search() {
        requireArguments().putBoolean("search", true);
        return this;
    }

    public SiteDialog change() {
        requireArguments().putBoolean("change", true);
        return this;
    }

    public void show(Fragment fragment) {
        FragmentManager manager = fragment.getChildFragmentManager();
        if (!manager.isStateSaved() && manager.findFragmentByTag(TAG) == null) showNow(manager, TAG);
    }

    @Override
    protected int getSideSheetWidth(View host) {
        Bundle arguments = getArguments();
        if (arguments == null || !arguments.getBoolean("search") && !arguments.getBoolean("change")) return ListSheetWidth.get(host, binding.recycler, index -> adapter.getItems().get(index).getName());
        return ListSheetWidth.getRowWidth(binding.recycler, adapter, super.getSideSheetWidth(host));
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogSiteBinding.inflate(inflater, container, false);
    }

    @Override
    protected boolean limitsHeightToHalf() {
        return true;
    }

    @Override
    protected boolean fillsMaxHeight() {
        return false;
    }

    @Override
    protected void initView() {
        Bundle arguments = getArguments();
        adapter = new SiteAdapter(this);
        binding.recycler.setAdapter(adapter);
        if (arguments != null) adapter.search(arguments.getBoolean("search")).change(arguments.getBoolean("change"));
        binding.recycler.setItemAnimator(null);
        binding.recycler.addItemDecoration(new SpaceItemDecoration(binding.recycler, R.dimen.dialog_source_list_spacing));
        binding.recycler.scrollToPosition(VodConfig.getHomeIndex());
    }

    @Override
    public void onTextClick(Site item) {
        if (getParentFragment() instanceof SiteListener listener) listener.setSite(item);
        dismiss();
    }

    @Override
    public void onSearchClick(int position, Site item) {
        item.setSearchable(!item.isSearchable()).saveSettings();
        adapter.notifyItemChanged(position);
    }

    @Override
    public void onChangeClick(int position, Site item) {
        item.setChangeable(!item.isChangeable()).saveSettings();
        adapter.notifyItemChanged(position);
    }

    @Override
    public boolean onSearchLongClick(Site item) {
        boolean result = !item.isSearchable();
        List<Site> sites = adapter.getItems();
        sites.forEach(site -> site.setSearchable(result));
        Site.saveSettings(sites);
        adapter.notifyItemRangeChanged(0, adapter.getItemCount());
        Notify.show(getString(R.string.dialog_action_bulk_result, getString(R.string.dialog_action_site_search), getString(result ? R.string.setting_on : R.string.setting_off)));
        return true;
    }

    @Override
    public boolean onChangeLongClick(Site item) {
        boolean result = !item.isChangeable();
        List<Site> sites = adapter.getItems();
        sites.forEach(site -> site.setChangeable(result));
        Site.saveSettings(sites);
        adapter.notifyItemRangeChanged(0, adapter.getItemCount());
        Notify.show(getString(R.string.dialog_action_bulk_result, getString(R.string.dialog_action_site_change), getString(result ? R.string.setting_on : R.string.setting_off)));
        return true;
    }

    @Override
    public void onStart() {
        super.onStart();
        if (adapter.getItemCount() == 0) dismiss();
    }
}
