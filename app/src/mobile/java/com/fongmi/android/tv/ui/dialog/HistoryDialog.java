package com.fongmi.android.tv.ui.dialog;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.bean.Config;
import com.fongmi.android.tv.databinding.DialogHistoryBinding;
import com.fongmi.android.tv.impl.ConfigListener;
import com.fongmi.android.tv.ui.adapter.ConfigAdapter;
import com.fongmi.android.tv.ui.custom.SpaceItemDecoration;

public class HistoryDialog extends BaseBottomSheetDialog implements ConfigAdapter.OnClickListener {

    private DialogHistoryBinding binding;
    private ConfigListener listener;
    private ConfigAdapter adapter;

    public static HistoryDialog create() {
        HistoryDialog dialog = new HistoryDialog();
        dialog.setArguments(new Bundle());
        return dialog;
    }

    public HistoryDialog vod() {
        requireArguments().putInt("type", 0);
        return this;
    }

    public HistoryDialog live() {
        requireArguments().putInt("type", 1);
        return this;
    }

    public HistoryDialog wall() {
        requireArguments().putInt("type", 2);
        return this;
    }

    public HistoryDialog readOnly() {
        requireArguments().putBoolean("readOnly", true);
        return this;
    }

    public void show(FragmentActivity activity) {
        show(activity.getSupportFragmentManager(), null);
    }

    public void show(Fragment fragment) {
        show(fragment.getChildFragmentManager(), null);
    }

    private boolean isFull() {
        return getParentFragment() == null;
    }

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        listener = isFull() ? (ConfigListener) context : (ConfigListener) getParentFragment();
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogHistoryBinding.inflate(inflater, container, false);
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
        adapter = new ConfigAdapter(this);
        binding.recycler.setItemAnimator(null);
        binding.recycler.setHasFixedSize(false);
        binding.recycler.addItemDecoration(new SpaceItemDecoration(1, 12));
        binding.recycler.setAdapter(adapter.readOnly(arguments != null && arguments.getBoolean("readOnly")).addAll(arguments == null ? 0 : arguments.getInt("type")));
    }

    @Override
    public void onTextClick(Config item) {
        listener.setConfig(item);
        dismiss();
    }

    @Override
    public void onDeleteClick(Config item) {
        if (adapter.remove(item) == 0) dismiss();
    }

    @Override
    public void onStart() {
        super.onStart();
        if (adapter.getItemCount() == 0) dismiss();
    }
}
