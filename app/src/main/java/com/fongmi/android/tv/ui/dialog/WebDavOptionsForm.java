package com.fongmi.android.tv.ui.dialog;

import android.content.SharedPreferences;
import android.text.format.DateFormat;
import android.view.View;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.ViewWebdavOptionsBinding;
import com.fongmi.android.tv.db.BackupSync;
import com.fongmi.android.tv.db.WebDav;
import com.fongmi.android.tv.db.WebDavBackup;
import com.fongmi.android.tv.db.WebDavSync;
import com.fongmi.android.tv.setting.WebDavSetting;
import com.fongmi.android.tv.utils.PermissionUtil;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.Date;

final class WebDavOptionsForm implements SharedPreferences.OnSharedPreferenceChangeListener {

    private final DialogFragment host;
    private final ViewWebdavOptionsBinding binding;
    private final BackupItemsForm items;
    private View save;
    private View sync;
    private View connection;
    private AlertDialog prompt;
    private WebDavBackup.Download pendingDownload;
    private boolean busy;
    private boolean closed;

    WebDavOptionsForm(DialogFragment host, ViewWebdavOptionsBinding binding) {
        this.host = host;
        this.binding = binding;
        items = new BackupItemsForm(binding.items);
    }

    void bind(View save, View sync, View connection, Runnable openConnection) {
        this.save = save;
        this.sync = sync;
        this.connection = connection;
        WebDavSetting setting = WebDavSetting.get();
        items.select(setting.items(), setting.folders());
        binding.autoUpload.setChecked(setting.autoUpload());
        binding.autoDownload.setChecked(setting.autoDownload());
        bindFocus();
        items.onSelectionChanged(this::update);
        connection.setOnClickListener(view -> openConnection.run());
        WebDavSetting.preferences().registerOnSharedPreferenceChangeListener(this);
        update();
        showLastResult();
    }

    private void bindFocus() {
        binding.items.config.setNextFocusUpId(connection.getId());
        binding.items.keep.setNextFocusDownId(R.id.autoUpload);
        binding.autoUpload.setNextFocusUpId(R.id.keep);
        binding.autoDownload.setNextFocusUpId(R.id.autoUpload);
        binding.autoDownload.setNextFocusDownId(save.getId());
    }

    private void update() {
        items.update(!busy, true);
        int selection = items.items();
        boolean records = BackupSync.includes(selection, WebDavSetting.RECORDS);
        boolean valid = BackupSync.valid(selection);
        boolean connected = WebDav.directory(WebDavSetting.get().url()) != null;
        binding.autoUpload.setEnabled(!busy);
        binding.autoDownload.setEnabled(records && !busy);
        save.setEnabled(valid && !busy);
        sync.setEnabled(valid && connected && !busy);
        connection.setEnabled(!busy);
        updateFocus(records);
    }

    private void updateFocus(boolean records) {
        boolean config = binding.items.config.isChecked();
        binding.items.config.setNextFocusDownId(config ? R.id.folders : R.id.settings);
        binding.items.settings.setNextFocusUpId(config ? R.id.folders : R.id.config);
        binding.autoUpload.setNextFocusDownId(records ? R.id.autoDownload : save.getId());
        int last = records ? R.id.autoDownload : R.id.autoUpload;
        save.setNextFocusUpId(last);
        sync.setNextFocusUpId(last);
    }

    private WebDavSetting selection() {
        return WebDavSetting.get().options(items.items(), items.folders(),
                binding.autoUpload.isChecked(), binding.autoDownload.isChecked());
    }

    void save() {
        WebDavSetting setting = selection();
        if (busy || !BackupSync.valid(setting.items())) return;
        if (WebDav.directory(setting.url()) == null || (!setting.autoUpload() && !setting.autoDownload())) {
            saveAndDismiss(setting);
            return;
        }
        withNetworkPermission(() -> saveAndDismiss(setting));
    }

    private void saveAndDismiss(WebDavSetting setting) {
        WebDavSync.save(setting);
        host.dismiss();
    }

    void chooseSync() {
        if (!sync.isEnabled()) return;
        CharSequence[] actions = {host.getText(R.string.webdav_upload), host.getText(R.string.webdav_restore)};
        showPrompt(new MaterialAlertDialogBuilder(host.requireContext()).setItems(actions, (dialog, which) -> sync(which == 0)).create());
    }

    void sync(boolean upload) {
        if (!sync.isEnabled()) return;
        WebDavSetting setting = selection();
        showStatus(host.getString(R.string.webdav_sync_progress));
        withNetworkPermission(() -> {
            if (upload) WebDavSync.upload(setting, this::onComplete);
            else WebDavSync.download(setting, (result, download) -> onDownload(setting, result, download));
        });
    }

    private void withNetworkPermission(Runnable action) {
        busy = true;
        update();
        PermissionUtil.requestLocalNetwork(host, granted -> {
            if (closed) return;
            if (granted) action.run();
            else onComplete(WebDavSync.error(R.string.device_network_denied));
        });
    }

    private void onDownload(WebDavSetting setting, WebDavSync.Result result, WebDavBackup.Download download) {
        if (closed || result.error() != null) {
            if (download != null) WebDavSync.discard(download);
            onComplete(result);
            return;
        }
        if (!download.replacesSettings()) {
            restore(setting, download);
            return;
        }
        if (host.getParentFragmentManager().isStateSaved()) {
            WebDavSync.discard(download);
            resetStatus();
            return;
        }
        pendingDownload = download;
        showStatus(null);
        showPrompt(BackupConfirmationDialog.create(host.requireContext(), R.string.webdav_restore,
                host.getString(R.string.webdav_restore_confirm), R.string.setting_restore, () -> restore(setting, download)));
    }

    private void restore(WebDavSetting setting, WebDavBackup.Download download) {
        pendingDownload = null;
        showStatus(host.getString(R.string.webdav_sync_progress));
        WebDavSync.restore(setting, download, this::onComplete);
    }

    private void showPrompt(AlertDialog dialog) {
        prompt = dialog;
        dialog.setOnDismissListener(ignored -> {
            if (prompt != dialog) return;
            prompt = null;
            if (discardDownload() && !closed) resetStatus();
        });
        dialog.show();
    }

    private boolean discardDownload() {
        if (pendingDownload == null) return false;
        WebDavBackup.Download download = pendingDownload;
        pendingDownload = null;
        WebDavSync.discard(download);
        return true;
    }

    private void onComplete(WebDavSync.Result result) {
        if (closed) return;
        resetStatus();
        if (result.error() != null) showStatus(result.error());
    }

    private void resetStatus() {
        busy = false;
        update();
        showLastResult();
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences preferences, String key) {
        if (busy || closed) return;
        update();
        if (key == null || WebDavSetting.LAST_RESULT.equals(key)) showLastResult();
    }

    private void showLastResult() {
        long time = WebDavSetting.getLastResult();
        if (time > 0) showStatus(host.getString(R.string.webdav_last_sync, DateFormat.getTimeFormat(host.requireContext()).format(new Date(time))));
        else if (time == WebDavSetting.AUTH_REQUIRED) showStatus(host.getString(R.string.webdav_auth_failed));
        else if (time < 0) showStatus(host.getString(R.string.webdav_last_sync_failed));
        else showStatus(null);
    }

    private void showStatus(String message) {
        binding.status.setText(message);
        binding.status.setVisibility(message == null ? View.GONE : View.VISIBLE);
    }

    void close() {
        closed = true;
        WebDavSetting.preferences().unregisterOnSharedPreferenceChangeListener(this);
        if (prompt != null) prompt.dismiss();
        discardDownload();
    }
}
