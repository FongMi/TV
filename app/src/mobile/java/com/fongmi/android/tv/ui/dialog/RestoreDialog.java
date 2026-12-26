package com.fongmi.android.tv.ui.dialog;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.databinding.DialogRestoreBinding;
import com.fongmi.android.tv.ui.adapter.RestoreAdapter;
import com.fongmi.android.tv.ui.custom.SpaceItemDecoration;

import java.io.File;

public class RestoreDialog extends BaseBottomSheetDialog implements RestoreAdapter.OnClickListener {

    private DialogRestoreBinding binding;
    private RestoreAdapter adapter;

    public static void show(FragmentManager manager) {
        if (manager.isStateSaved() || manager.findFragmentByTag(RestoreConfirmation.RESTORE) != null) return;
        new RestoreDialog().showNow(manager, RestoreConfirmation.RESTORE);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogRestoreBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        binding.recycler.setItemAnimator(null);
        binding.recycler.setHasFixedSize(false);
        binding.recycler.setAdapter(adapter = new RestoreAdapter(this));
        binding.recycler.addItemDecoration(new SpaceItemDecoration(1, 16));
        updateList();
    }

    @Override
    protected void initEvent() {
        binding.chooseFile.setOnClickListener(view -> RestoreConfirmation.chooseFile(this));
    }

    @Override
    public void onItemClick(File item) {
        RestoreConfirmation.confirmRestore(this, item);
    }

    @Override
    public void onDeleteClick(File item) {
        adapter.remove(item);
        updateList();
    }

    private void updateList() {
        binding.recycler.setVisibility(adapter.getItemCount() == 0 ? View.GONE : View.VISIBLE);
    }
}
