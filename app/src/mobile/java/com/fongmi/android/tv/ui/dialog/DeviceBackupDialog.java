package com.fongmi.android.tv.ui.dialog;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Config;
import com.fongmi.android.tv.bean.Device;
import com.fongmi.android.tv.databinding.DialogDeviceBackupBinding;
import com.fongmi.android.tv.db.BackupProgress;
import com.fongmi.android.tv.db.BackupSync;
import com.fongmi.android.tv.db.DeviceBackupSelection;
import com.fongmi.android.tv.db.DeviceBackupSelection.Mode;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.utils.DeviceBackupClient;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.PermissionUtil;
import com.github.catvod.utils.Task;

public class DeviceBackupDialog extends SettingsSheet {

    private static final String TAG = DeviceBackupDialog.class.getSimpleName();
    private static final String DEVICE = "device";

    private DialogDeviceBackupBinding binding;
    private BackupItemsForm items;
    private BackupProgressPanel panel;
    private Device device;
    private DeviceBackupClient client;
    private AlertDialog confirmation;
    private String historySource;
    private boolean pending;
    private boolean requestingNetwork;

    public static void show(DeviceDialog parent, Device device) {
        if (!device.canRename()) {
            Notify.show(R.string.device_identity_invalid);
            return;
        }
        FragmentManager manager = parent.getChildFragmentManager();
        if (manager.isStateSaved() || manager.findFragmentByTag(TAG) != null) return;
        Bundle args = new Bundle();
        args.putString(DEVICE, device.toString());
        DeviceBackupDialog dialog = new DeviceBackupDialog();
        dialog.setArguments(args);
        dialog.showNow(manager, TAG);
    }

    @Override
    protected boolean canAdaptSheet() {
        return !pending && !requestingNetwork && confirmation == null && (panel == null || !panel.isShowing()) && super.canAdaptSheet();
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogDeviceBackupBinding.inflate(inflater, container, false);
    }

    @Override
    public void onViewStateRestored(@Nullable Bundle state) {
        super.onViewStateRestored(state);
        updateSelection();
    }

    @Override
    protected void initView() {
        device = Device.objectFrom(requireArguments().getString(DEVICE));
        items = new BackupItemsForm(binding.items);
        panel = new BackupProgressPanel(binding.progressPanel);
        panel.bindOptions(this, binding.optionsPage, binding.sync, this::updatePresentation);
        Config config = VodConfig.get().getConfig();
        historySource = config.isEmpty() || config.getId() <= 0 ? "" : BackupSync.sourceKey(config);
        binding.title.setText(getString(R.string.device_backup_to, device.getDisplayName()));
        binding.direction.check(switch (Setting.getSyncMode()) {
            case 0 -> R.id.both;
            case 2 -> R.id.download;
            default -> R.id.upload;
        });
    }

    @Override
    protected void initEvent() {
        binding.direction.addOnButtonCheckedListener((group, id, checked) -> {
            if (checked) onDirectionChanged(id);
        });
        items.onSelectionChanged(this::updateSelection);
        binding.sync.setOnClickListener(this::confirm);
    }

    private void onDirectionChanged(int id) {
        Setting.putSyncMode(id == R.id.both ? 0 : id == R.id.download ? 2 : 1);
        updateSelection();
    }

    private void updateSelection() {
        DeviceBackupSelection selection = selection();
        boolean records = BackupSync.recordsOnly(selection.items());
        boolean both = selection.mode() == Mode.BOTH;
        binding.sync.setEnabled(!pending && selection.valid());
        items.update(!pending, !both);
        binding.both.setEnabled(!pending && records);
        binding.merge.setVisibility(records && !both && selection.items() != 0 ? View.VISIBLE : View.GONE);
        binding.items.currentSource.setVisibility(records && binding.items.history.isChecked() && !historySource.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private DeviceBackupSelection selection() {
        int selected = items.items();
        boolean records = BackupSync.recordsOnly(selected);
        String source = records && binding.items.history.isChecked() && binding.items.currentSource.isChecked() ? historySource : "";
        return new DeviceBackupSelection(selected, mode(records && binding.merge.isChecked()), items.folders(), source);
    }

    private Mode mode(boolean merge) {
        int direction = binding.direction.getCheckedButtonId();
        if (direction == R.id.both) return Mode.BOTH;
        if (direction == R.id.download) return merge ? Mode.MERGE_DOWNLOAD : Mode.DOWNLOAD;
        return merge ? Mode.MERGE_UPLOAD : Mode.UPLOAD;
    }

    private void confirm(View view) {
        DeviceBackupSelection selection = selection();
        if (pending || confirmation != null || !selection.valid()) return;
        showConfirmation(selection);
    }

    private void showConfirmation(DeviceBackupSelection selection) {
        int message = switch (selection.mode()) {
            case UPLOAD -> R.string.device_backup_overwrite_remote;
            case DOWNLOAD -> R.string.device_backup_overwrite_local;
            case MERGE_UPLOAD -> R.string.device_backup_merge_remote;
            case MERGE_DOWNLOAD -> R.string.device_backup_merge_local;
            case BOTH -> R.string.device_backup_merge_both;
        };
        int positive = selection.mode().merges() ? R.string.device_backup_merge : R.string.device_backup_overwrite;
        confirmation = BackupConfirmationDialog.create(requireContext(), R.string.device_backup_title, getString(message, device.getDisplayName()),
                positive, () -> requestNetwork(selection));
        confirmation.setOnDismissListener(dialog -> {
            confirmation = null;
            updatePresentation();
        });
        confirmation.show();
    }

    private void requestNetwork(DeviceBackupSelection selection) {
        View view = getView();
        requestingNetwork = true;
        PermissionUtil.requestLocalNetwork(this, granted -> {
            requestingNetwork = false;
            if (getView() != view || view == null || pending) return;
            if (granted) start(selection);
            else {
                panel.start(R.string.device_backup_title);
                panel.fail(getString(R.string.backup_error_network_permission));
            }
        });
    }

    private void start(DeviceBackupSelection selection) {
        setPending(true);
        BackupProgress progress = panel.start(R.string.device_backup_title);
        View view = requireView();
        DeviceBackupClient transfer = new DeviceBackupClient(device);
        client = transfer;
        Task.execute(() -> transfer(view, transfer, selection, progress));
    }

    private void transfer(View view, DeviceBackupClient transfer, DeviceBackupSelection selection, BackupProgress progress) {
        String reason = transfer.sync(selection, progress);
        App.post(() -> finish(view, reason));
    }

    private void finish(View view, String reason) {
        if (getView() != view) return;
        client = null;
        setPending(false);
        if (reason == null) panel.complete(R.string.device_backup_done);
        else panel.fail(reason);
    }

    private void setPending(boolean pending) {
        this.pending = pending;
        setCancelable(!pending);
        binding.upload.setEnabled(!pending);
        binding.download.setEnabled(!pending);
        binding.merge.setEnabled(!pending);
        updateSelection();
    }

    @Override
    public void onDestroyView() {
        if (confirmation != null) confirmation.dismiss();
        confirmation = null;
        if (client != null) client.cancel();
        client = null;
        pending = false;
        setCancelable(true);
        panel = null;
        items = null;
        binding = null;
        super.onDestroyView();
    }
}
