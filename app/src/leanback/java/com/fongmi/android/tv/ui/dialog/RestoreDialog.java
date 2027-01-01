package com.fongmi.android.tv.ui.dialog;

import android.content.Intent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.OneShotPreDrawListener;
import androidx.fragment.app.FragmentManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogRestoreBinding;
import com.fongmi.android.tv.ui.adapter.RestoreAdapter;
import com.fongmi.android.tv.ui.custom.DialogRowLayoutManager;
import com.fongmi.android.tv.ui.custom.SpaceItemDecoration;

import java.io.File;

public class RestoreDialog extends BaseSideSheetDialog implements RestoreAdapter.OnClickListener {

    private DialogRestoreBinding binding;
    private RestoreAdapter adapter;
    private RestoreConfirmation restore;
    private final ActivityResultLauncher<Intent> chooseFile = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> restore.confirm(result));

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
        restore = new RestoreConfirmation(this, binding, () -> {});
        adapter = new RestoreAdapter(this);
        binding.recycler.setLayoutManager(new DialogRowLayoutManager(requireContext(), binding.chooseFile));
        binding.recycler.setAdapter(adapter);
        binding.recycler.setHasFixedSize(false);
        binding.recycler.addItemDecoration(new SpaceItemDecoration(binding.recycler, R.dimen.dialog_list_spacing));
        updateList();
    }

    @Override
    protected void initEvent() {
        binding.chooseFile.setOnClickListener(view -> restore.chooseFile(chooseFile));
    }

    @Override
    public void onItemClick(File item) {
        restore.confirm(item);
    }

    @Override
    public void onDeleteClick(File item) {
        int position = adapter.remove(item);
        if (position == RecyclerView.NO_POSITION) return;
        updateList();
        int count = adapter.getItemCount();
        if (count > 0) PlaybackDialogFocus.selectRow(binding.recycler, Math.min(position, count - 1), R.id.delete);
    }

    private void updateList() {
        boolean empty = adapter.getItemCount() == 0;
        binding.recycler.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (empty) binding.chooseFile.requestFocusFromTouch();
    }

    @Override
    public void onStart() {
        super.onStart();
        OneShotPreDrawListener.add(binding.getRoot(), this::focusFirstBackup);
    }

    private void focusFirstBackup() {
        var holder = binding.recycler.findViewHolderForAdapterPosition(0);
        if (holder == null) binding.chooseFile.requestFocusFromTouch();
        else holder.itemView.findViewById(R.id.text).requestFocusFromTouch();
    }
}
