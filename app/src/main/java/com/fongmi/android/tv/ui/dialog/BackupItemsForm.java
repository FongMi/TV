package com.fongmi.android.tv.ui.dialog;

import android.view.View;
import android.widget.CompoundButton;

import com.fongmi.android.tv.databinding.ViewBackupItemsBinding;
import com.fongmi.android.tv.db.BackupSync;

final class BackupItemsForm {

    private final ViewBackupItemsBinding binding;

    BackupItemsForm(ViewBackupItemsBinding binding) {
        this.binding = binding;
    }

    void select(int items, boolean folders) {
        binding.config.setChecked(BackupSync.includes(items, BackupSync.CONFIG));
        binding.folders.setChecked(folders);
        binding.settings.setChecked(BackupSync.includes(items, BackupSync.SETTINGS));
        binding.history.setChecked(BackupSync.includes(items, BackupSync.HISTORY));
        binding.keep.setChecked(BackupSync.includes(items, BackupSync.KEEP));
    }

    void onSelectionChanged(Runnable callback) {
        CompoundButton.OnCheckedChangeListener listener = (button, checked) -> callback.run();
        binding.config.setOnCheckedChangeListener(listener);
        binding.settings.setOnCheckedChangeListener(listener);
        binding.history.setOnCheckedChangeListener(listener);
        binding.keep.setOnCheckedChangeListener(listener);
    }

    void update(boolean enabled, boolean allowOverwrite) {
        DialogActions.setActionEnabled(binding.config, enabled && allowOverwrite);
        DialogActions.setActionEnabled(binding.settings, enabled && allowOverwrite);
        DialogActions.setActionEnabled(binding.history, enabled);
        DialogActions.setActionEnabled(binding.keep, enabled);
        DialogActions.setActionEnabled(binding.folders, enabled);
        DialogActions.setActionEnabled(binding.currentSource, enabled);
        binding.folders.setVisibility(binding.config.isChecked() ? View.VISIBLE : View.GONE);
    }

    int items() {
        int items = 0;
        if (binding.config.isChecked()) items |= BackupSync.CONFIG;
        if (binding.settings.isChecked()) items |= BackupSync.SETTINGS;
        if (binding.history.isChecked()) items |= BackupSync.HISTORY;
        if (binding.keep.isChecked()) items |= BackupSync.KEEP;
        return items;
    }

    boolean folders() {
        return binding.config.isChecked() && binding.folders.isChecked();
    }
}
