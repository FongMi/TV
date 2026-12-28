package com.fongmi.android.tv.ui.dialog;

import android.content.SharedPreferences;
import android.text.format.DateFormat;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.fragment.app.DialogFragment;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.ViewWebdavConfirmationBinding;
import com.fongmi.android.tv.databinding.ViewWebdavOptionsBinding;
import com.fongmi.android.tv.databinding.ViewWebdavOptionsTitleBinding;
import com.fongmi.android.tv.db.BackupSync;
import com.fongmi.android.tv.db.WebDav;
import com.fongmi.android.tv.db.WebDavBackup;
import com.fongmi.android.tv.db.WebDavSync;
import com.fongmi.android.tv.setting.WebDavSetting;
import com.fongmi.android.tv.utils.PermissionUtil;

import java.util.Date;
import java.util.function.Consumer;

final class WebDavOptionsForm implements SharedPreferences.OnSharedPreferenceChangeListener {

    private final DialogFragment host;
    private final ViewWebdavOptionsBinding binding;
    private final BackupItemsForm items;
    private final Consumer<Confirmation> openConfirmation;
    private View save;
    private View sync;
    private ViewWebdavOptionsTitleBinding header;
    private Confirmation confirmation;
    private WebDavBackup.Download pendingDownload;
    private boolean busy;
    private boolean closed;

    WebDavOptionsForm(DialogFragment host, ViewWebdavOptionsBinding binding, Consumer<Confirmation> openConfirmation) {
        this.host = host;
        this.binding = binding;
        this.openConfirmation = openConfirmation;
        items = new BackupItemsForm(binding.items);
    }

    void bind(View save, View sync, ViewWebdavOptionsTitleBinding header, Runnable openConnection) {
        this.save = save;
        this.sync = sync;
        this.header = header;
        loadSettings();
        bindFocus();
        items.onSelectionChanged(this::onSelectionChanged);
        header.connection.setOnClickListener(view -> openConnection.run());
        header.reset.setOnClickListener(view -> confirmReset());
        WebDavSetting.preferences().registerOnSharedPreferenceChangeListener(this);
        update();
        showLastResult();
    }

    private void loadSettings() {
        WebDavSetting setting = WebDavSetting.get();
        items.select(setting.items(), setting.folders());
        binding.autoUpload.setChecked(setting.autoUpload());
        binding.autoDownload.setChecked(setting.autoDownload());
    }

    private void bindFocus() {
        binding.items.config.setNextFocusUpId(R.id.connection);
        binding.items.keep.setNextFocusDownId(R.id.autoUpload);
        binding.autoUpload.setNextFocusUpId(R.id.keep);
        binding.autoDownload.setNextFocusUpId(R.id.autoUpload);
    }

    private void onSelectionChanged() {
        if (!busy) update();
    }

    private void update() {
        items.update(!busy, true);
        int selection = items.items();
        boolean records = BackupSync.includes(selection, WebDavSetting.RECORDS);
        boolean valid = BackupSync.valid(selection);
        boolean connected = WebDav.directory(WebDavSetting.get().url()) != null;
        DialogActions.setActionEnabled(binding.autoUpload, !busy);
        DialogActions.setActionEnabled(binding.autoDownload, records && !busy);
        DialogActions.setActionEnabled(save, valid && !busy);
        DialogActions.setActionEnabled(sync, valid && connected && !busy);
        DialogActions.setActionEnabled(header.connection, !busy);
        DialogActions.setActionEnabled(header.reset, !busy);
        updateFocus();
    }

    private void updateFocus() {
        boolean config = binding.items.config.isChecked();
        binding.items.config.setNextFocusDownId(config ? R.id.folders : R.id.settings);
        binding.items.settings.setNextFocusUpId(config ? R.id.folders : R.id.config);
        boolean autoDownload = binding.autoDownload.isEnabled();
        int last = autoDownload ? R.id.autoDownload : R.id.autoUpload;
        int footer = save.isEnabled() ? save.getId() : last;
        binding.autoUpload.setNextFocusDownId(autoDownload ? R.id.autoDownload : footer);
        binding.autoDownload.setNextFocusDownId(footer);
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

    private void confirmReset() {
        confirm(Target.RESET, R.string.webdav_reset_title, host.getString(R.string.webdav_reset_confirm), R.string.webdav_reset, this::reset, this::resetStatus);
    }

    private void reset() {
        WebDavSync.reset();
        loadSettings();
        resetStatus();
    }

    void sync(boolean upload) {
        if (!sync.isEnabled()) return;
        WebDavSetting setting = selection();
        showStatus(host.getString(R.string.webdav_sync_progress));
        withNetworkPermission(() -> {
            if (upload) WebDavSync.upload(setting, this::onUpload);
            else WebDavSync.download(setting, (result, download) -> onDownload(setting, result, download));
        });
    }

    void confirmDelete() {
        if (!sync.isEnabled()) return;
        WebDavSetting setting = WebDavSetting.get();
        int selected = items.items();
        String message = host.getString(R.string.webdav_delete_confirm, WebDavSync.itemNames(selected));
        if (setting.autoUpload() && BackupSync.includes(setting.items(), selected)) message += "\n\n" + host.getString(R.string.webdav_delete_auto_upload);
        confirm(Target.DELETE, R.string.webdav_delete, message, R.string.webdav_delete, () -> delete(setting, selected), this::resetStatus);
    }

    private void delete(WebDavSetting setting, int selected) {
        showStatus(host.getString(R.string.webdav_delete_progress));
        withNetworkPermission(() -> WebDavSync.delete(setting, selected, result -> {
            onComplete(result);
            if (!closed && result.error() == null) showStatus(host.getString(R.string.webdav_delete_done));
        }));
    }

    private void withNetworkPermission(Runnable action) {
        setBusy(true);
        PermissionUtil.requestLocalNetwork(host, granted -> {
            if (closed) return;
            if (granted) action.run();
            else onComplete(WebDavSync.error(R.string.device_network_denied));
        });
    }

    private void onUpload(WebDavSync.Result result) {
        WebDavBackup.Replacement replacement = result.replacement();
        if (closed || replacement == null || host.getParentFragmentManager().isStateSaved()) {
            onComplete(result);
            return;
        }
        String item = WebDavSync.itemName(replacement.item());
        showStatus(result.error());
        confirm(Target.SYNC, R.string.webdav_force_upload,
                host.getString(R.string.webdav_force_upload_confirm, result.error()), R.string.webdav_force_upload,
                () -> forceUpload(replacement, item), () -> onComplete(result));
    }

    private void forceUpload(WebDavBackup.Replacement replacement, String item) {
        showStatus(host.getString(R.string.webdav_sync_progress));
        WebDavSync.forceUpload(replacement, result -> {
            onComplete(result);
            if (!closed && result.error() == null) showStatus(host.getString(R.string.webdav_force_upload_done, item));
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
        confirm(Target.SYNC, R.string.webdav_restore, host.getString(R.string.webdav_restore_confirm), R.string.setting_restore, () -> restore(setting, download), () -> {
            if (discardDownload()) resetStatus();
        });
    }

    private void restore(WebDavSetting setting, WebDavBackup.Download download) {
        pendingDownload = null;
        showStatus(host.getString(R.string.webdav_sync_progress));
        WebDavSync.restore(setting, download, this::onComplete);
    }

    private void confirm(Target origin, @StringRes int title, String message, @StringRes int action, Runnable accept, Runnable cancel) {
        setBusy(true);
        confirmation = new Confirmation(origin, title, message, action, accept, cancel);
        openConfirmation.accept(confirmation);
    }

    boolean isConfirming() {
        return confirmation != null;
    }

    boolean shouldRestoreSyncActions() {
        return confirmation == null || confirmation.origin() == Target.DELETE;
    }

    @Nullable
    Target finishConfirmation(boolean accepted) {
        if (confirmation == null) return null;
        Confirmation pending = confirmation;
        confirmation = null;
        if (accepted) pending.accept().run();
        else pending.cancel().run();
        return pending.returnTarget(accepted);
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

    private void setBusy(boolean busy) {
        if (this.busy == busy) return;
        this.busy = busy;
        update();
    }

    private void resetStatus() {
        setBusy(false);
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
        String error = WebDavSync.lastError();
        if (time > 0) showStatus(host.getString(R.string.webdav_last_sync, DateFormat.getTimeFormat(host.requireContext()).format(new Date(time))));
        else if (time < 0 && error != null) showStatus(error);
        else if (time == WebDavSetting.AUTH_REQUIRED) showStatus(host.getString(R.string.webdav_auth_failed));
        else if (time < 0) showStatus(host.getString(R.string.webdav_last_sync_failed));
        else showStatus(null);
    }

    private void showStatus(String message) {
        binding.status.setText(message);
        binding.status.setVisibility(message == null ? View.GONE : View.VISIBLE);
    }

    boolean isBusy() {
        return busy;
    }

    void close() {
        closed = true;
        WebDavSetting.preferences().unregisterOnSharedPreferenceChangeListener(this);
        confirmation = null;
        discardDownload();
    }

    enum Target { SYNC, DELETE, RESET }

    record Confirmation(Target origin, @StringRes int title, String message, @StringRes int action, Runnable accept, Runnable cancel) {

        Target returnTarget(boolean accepted) {
            return accepted && origin == Target.DELETE ? Target.SYNC : origin;
        }

        void bind(ViewWebdavConfirmationBinding page, Runnable confirm, Runnable back) {
            page.confirmationTitle.setText(title);
            page.confirmationMessage.setText(message);
            page.button1.setText(action);
            page.button1.setOnClickListener(view -> confirm.run());
            page.button2.setOnClickListener(view -> back.run());
        }
    }
}
