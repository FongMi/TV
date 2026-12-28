package com.fongmi.android.tv.ui.dialog;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.databinding.DialogSiteBinding;
import com.fongmi.android.tv.impl.SiteListener;
import com.fongmi.android.tv.ui.adapter.SiteAdapter;
import com.fongmi.android.tv.ui.custom.DialogRowLayoutManager;
import com.fongmi.android.tv.ui.custom.SpaceItemDecoration;

public class SiteDialog extends BaseSideSheetDialog implements SiteAdapter.OnClickListener {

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

    public SiteDialog action() {
        requireArguments().putBoolean("change", true);
        return search();
    }

    public void show(FragmentActivity activity) {
        show(activity.getSupportFragmentManager(), null);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogSiteBinding.inflate(inflater, container, false);
    }

    @Override
    protected int getWidth(View host) {
        if (requireArguments().getBoolean("search")) return super.getWidth(host);
        return ListSheetWidth.get(host, binding.recycler, index -> adapter.getItems().get(index).getName());
    }

    @Override
    protected void initView() {
        Bundle arguments = requireArguments();
        adapter = new SiteAdapter(this, arguments.getBoolean("search"), arguments.getBoolean("change"));
        binding.recycler.setLayoutManager(new DialogRowLayoutManager(requireContext()));
        binding.recycler.setAdapter(adapter);
        binding.recycler.setItemAnimator(null);
        binding.recycler.addItemDecoration(new SpaceItemDecoration(binding.recycler, R.dimen.dialog_list_spacing));
        PlaybackDialogFocus.selectRow(binding.recycler, Math.max(0, adapter.getItems().indexOf(VodConfig.get().getHome())));
    }

    @Override
    public void onItemClick(Site item) {
        if (requireActivity() instanceof SiteListener listener) listener.setSite(item);
        dismiss();
    }

    @Override
    public void onStart() {
        super.onStart();
        if (adapter.getItemCount() == 0) dismiss();
    }
}
