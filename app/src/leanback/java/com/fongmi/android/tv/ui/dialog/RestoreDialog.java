package com.fongmi.android.tv.ui.dialog;

import android.view.View;

import androidx.core.view.OneShotPreDrawListener;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogRestoreBinding;
import com.fongmi.android.tv.ui.adapter.RestoreAdapter;
import com.fongmi.android.tv.ui.custom.SpaceItemDecoration;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;

public class RestoreDialog extends BaseAlertDialog implements RestoreAdapter.OnClickListener {

    private DialogRestoreBinding binding;
    private RestoreAdapter adapter;

    public static void show(FragmentManager manager) {
        if (manager.isStateSaved() || manager.findFragmentByTag(RestoreConfirmation.RESTORE) != null) return;
        new RestoreDialog().showNow(manager, RestoreConfirmation.RESTORE);
    }

    @Override
    protected ViewBinding getBinding() {
        return binding = DialogRestoreBinding.inflate(getLayoutInflater());
    }

    @Override
    protected MaterialAlertDialogBuilder getBuilder() {
        return builder().setView(getBinding().getRoot());
    }

    @Override
    protected void initView() {
        adapter = new RestoreAdapter(this);
        binding.recycler.setAdapter(adapter);
        binding.recycler.setItemAnimator(null);
        binding.recycler.setHasFixedSize(false);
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
        boolean empty = adapter.getItemCount() == 0;
        binding.recycler.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (empty) binding.chooseFile.requestFocusFromTouch();
    }

    @Override
    public void onStart() {
        super.onStart();
        setWidth(0.4f);
        OneShotPreDrawListener.add(binding.getRoot(), this::focusFirstBackup);
    }

    private void focusFirstBackup() {
        var holder = binding.recycler.findViewHolderForAdapterPosition(0);
        if (holder == null) {
            binding.chooseFile.requestFocusFromTouch();
        } else {
            View item = holder.itemView.findViewById(R.id.text);
            item.setNextFocusUpId(R.id.chooseFile);
            item.requestFocusFromTouch();
        }
    }
}
