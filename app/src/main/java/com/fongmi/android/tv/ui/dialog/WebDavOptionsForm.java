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
import com.fongmi.android.tv.db.BackupProgress;
import com.fongmi.android.tv.db.BackupSync;
import com.fongmi.android.tv.db.WebDav;
import com.fongmi.android.tv.db.WebDavBackup;
import com.fongmi.android.tv.db.WebDavSync;
import com.fongmi.android.tv.setting.WebDavSetting;
import com.fongmi.android.tv.utils.PermissionUtil;
import com.github.catvod.utils.Prefers;

import java.util.ArrayDeque;
import java.util.Date;
import java.util.function.Consumer;

final class WebDavOptionsForm implements SharedPreferences.OnSharedPreferenceChangeListener {

    private final DialogFragment host;
    private final ViewWebdavOptionsBinding binding;
    private final BackupItemsForm items;
    private final BackupProgressPanel progress;
    private final Runnable openProgress;
    private final Consumer<Confirmation> openConfirmation;
    private final ArrayDeque<WebDavSync.UploadDecision> uploadDecisions = new ArrayDeque<>();
    private View save;
    private View sync;
    private ViewWebdavOptionsTitleBinding header;
    private Confirmation confirmation;
    private WebDavBackup.Download pendingDownload;
    private WebDavSync.Result uploadResult;
    private WebDavSync.Result uploadConfirmation;
    private boolean busy;
    private boolean closed;

    WebDavOptionsForm(DialogFragment host, ViewWebdavOptionsBinding binding, Consumer<Confirmation> openConfirmation, BackupProgressPanel progress, Runnable openProgress) {
        this.host = host;
        this.binding = binding;
        this.openConfirmation = openConfirmation;
        this.progress = progress;
        this.openProgress = openProgress;
        items = new BackupItemsForm(binding.items);
    }

    void bind(View save, View sync, ViewWebdavOptionsTitleBinding header, Runnable openConnection) {
        this.save = save;
        this.sync = sync;
        this.header = header;
        host.setCancelable(true);
        loadSettings();
        bindFocus();
        items.onSelectionChanged(this::onSelectionChanged);
        header.connection.setOnClickListener(view -> openConnection.run());
        header.reset.setOnClickListener(view -> confirmReset());
        WebDavSetting.preferences().registerOnSharedPreferenceChangeListener(this);
        Prefers.getPrefers().registerOnSharedPreferenceChangeListener(this);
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
        confirm(Action.RESET, R.string.webdav_reset_title, host.getString(R.string.webdav_reset_confirm), R.string.webdav_reset, this::reset, this::resetStatus);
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
        BackupProgress report = progress.start(upload ? R.string.backup_progress_title : R.string.restore_progress_title);
        openProgress.run();
        withNetworkPermission(() -> {
            if (upload) WebDavSync.upload(setting, report, this::onUpload);
            else WebDavSync.download(setting, report, (result, download) -> onDownload(setting, result, download));
        }, result -> {
            progress.fail(host.getString(R.string.backup_error_network_permission));
            onComplete(result);
        });
    }

    void confirmDelete() {
        if (!sync.isEnabled()) return;
        WebDavSetting setting = WebDavSetting.get();
        int selected = items.items();
        String message = host.getString(R.string.webdav_delete_confirm, WebDavSync.itemNames(selected));
        if (setting.autoUpload() && BackupSync.includes(setting.items(), selected)) message += "\n\n" + host.getString(R.string.webdav_delete_auto_upload);
        confirm(Action.DELETE, R.string.webdav_delete, message, R.string.webdav_delete, () -> delete(setting, selected), this::resetStatus);
    }

    private void delete(WebDavSetting setting, int selected) {
        showStatus(host.getString(R.string.webdav_delete_progress));
        withNetworkPermission(() -> WebDavSync.delete(setting, selected, result -> {
            onComplete(result);
            if (!closed && result.error() == null) showStatus(host.getString(R.string.webdav_delete_done));
        }));
    }

    private void withNetworkPermission(Runnable action) {
        withNetworkPermission(action, this::onComplete);
    }

    private void withNetworkPermission(Runnable action, Consumer<WebDavSync.Result> denied) {
        setBusy(true);
        PermissionUtil.requestLocalNetwork(host, granted -> {
            if (closed) return;
            if (granted) action.run();
            else denied.accept(WebDavSync.error(R.string.device_network_denied));
        });
    }

    private void onUpload(WebDavSync.Result result) {
        if (closed) return;
        uploadResult = result;
        uploadDecisions.addAll(result.decisions());
        if (!uploadDecisions.isEmpty()) {
            uploadConfirmation = result;
            WebDavSync.beginUploadConfirmation(result);
        }
        nextUploadDecision();
    }

    private void nextUploadDecision() {
        if (closed) return;
        WebDavSync.UploadDecision decision = uploadDecisions.poll();
        if (decision == null || host.getParentFragmentManager().isStateSaved()) {
            uploadDecisions.clear();
            finishProgress(uploadResult, true);
            onComplete(uploadResult);
            uploadResult = null;
            endUploadConfirmation();
            return;
        }
        showStatus(null);
        String item = WebDavSync.itemName(decision.replacement().item());
        confirm(Action.UPLOAD, R.string.webdav_force_upload,
                host.getString(R.string.webdav_force_upload_confirm, decision.error(), item), R.string.device_backup_overwrite,
                () -> forceUpload(decision.replacement()), this::nextUploadDecision);
    }

    private void endUploadConfirmation() {
        if (uploadConfirmation == null) return;
        WebDavSync.endUploadConfirmation(uploadConfirmation);
        uploadConfirmation = null;
    }

    private void forceUpload(WebDavBackup.Replacement replacement) {
        showStatus(host.getString(R.string.webdav_sync_progress));
        progress.retrySkippedItem();
        WebDavSync.forceUpload(replacement, result -> {
            if (closed) return;
            if (result.error() == null) {
                uploadResult = result;
            } else if (result.itemFailure()) {
                progress.append(result.error(), true);
                if (uploadResult.error() != null) uploadResult = result;
            } else {
                uploadResult = result;
                uploadDecisions.clear();
            }
            nextUploadDecision();
        });
    }

    private void onDownload(WebDavSetting setting, WebDavSync.Result result, WebDavBackup.Download download) {
        if (closed || result.error() != null) {
            if (download != null) WebDavSync.discard(download);
            finishProgress(result, false);
            onComplete(result);
            return;
        }
        if (!download.replacesSettings()) {
            restore(setting, download);
            return;
        }
        if (host.getParentFragmentManager().isStateSaved()) {
            WebDavSync.discard(download);
            progress.finish();
            resetStatus();
            return;
        }
        pendingDownload = download;
        showStatus(null);
        int downloaded = download.items();
        int merged = downloaded & WebDavSetting.RECORDS;
        String message = host.getString(R.string.webdav_restore_confirm, WebDavSync.itemNames(downloaded & ~merged));
        if (merged != 0) message += "\n" + host.getString(R.string.webdav_restore_merge_summary, WebDavSync.itemNames(merged));
        confirm(Action.RESTORE, R.string.webdav_restore, message, R.string.setting_restore, () -> restore(setting, download), () -> {
            if (discardDownload()) {
                progress.finish();
                resetStatus();
            }
        });
    }

    private void restore(WebDavSetting setting, WebDavBackup.Download download) {
        pendingDownload = null;
        showStatus(host.getString(R.string.webdav_sync_progress));
        WebDavSync.restore(setting, download, result -> onRestoreComplete(download, result));
    }

    private void onRestoreComplete(WebDavBackup.Download download, WebDavSync.Result result) {
        if (closed) return;
        finishProgress(result, false);
        if (download.webDavSettingsChanged()) loadSettings();
        onComplete(result);
        if (result.error() != null) return;
        if (download.missingFiles() > 0) showStatus(host.getString(R.string.restore_missing_files, download.missingFiles()));
    }

    private void finishProgress(WebDavSync.Result result, boolean upload) {
        if (closed) return;
        if (result.error() != null) progress.fail(result.error());
        else progress.complete(upload ? R.string.backup_success : R.string.restore_success);
    }

    private void confirm(Action action, @StringRes int title, String message, @StringRes int button, Runnable accept, Runnable cancel) {
        confirmation = new Confirmation(action, title, message, button, accept, cancel);
        setBusy(true);
        openConfirmation.accept(confirmation);
    }

    boolean isConfirming() {
        return confirmation != null;
    }

    boolean shouldRestoreSyncActions() {
        return confirmation == null || confirmation.action() == Action.DELETE;
    }

    @Nullable
    Page finishConfirmation(boolean accepted) {
        if (confirmation == null) return null;
        Confirmation pending = confirmation;
        confirmation = null;
        if (accepted) {
            setBusy(true);
            pending.accept().run();
        } else {
            pending.cancel().run();
        }
        return confirmation == null ? pending.returnPage(accepted) : null;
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
        host.setCancelable(!busy || confirmation != null);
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
        if (preferences == Prefers.getPrefers() && !WebDavSetting.isPreference(key)) return;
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
        Prefers.getPrefers().unregisterOnSharedPreferenceChangeListener(this);
        confirmation = null;
        uploadDecisions.clear();
        endUploadConfirmation();
        discardDownload();
    }

    enum Page { OPTIONS, OPTIONS_RESET, SYNC_ACTIONS, PROGRESS }

    enum Action { RESET, DELETE, UPLOAD, RESTORE }

    record Confirmation(Action action, @StringRes int title, String message, @StringRes int button, Runnable accept, Runnable cancel) {

        Page returnPage(boolean accepted) {
            return switch (action) {
                case RESET -> Page.OPTIONS_RESET;
                case DELETE -> accepted ? Page.OPTIONS : Page.SYNC_ACTIONS;
                case RESTORE -> accepted ? Page.PROGRESS : Page.OPTIONS;
                case UPLOAD -> Page.PROGRESS;
            };
        }

        void bind(ViewWebdavConfirmationBinding page, Runnable confirm, Runnable back) {
            page.confirmationTitle.setText(title);
            page.confirmationMessage.setText(message);
            page.button1.setText(button);
            if (action == Action.UPLOAD) page.button2.setText(R.string.webdav_skip_item);
            page.button1.setOnClickListener(view -> confirm.run());
            page.button2.setOnClickListener(view -> back.run());
        }
    }
}
