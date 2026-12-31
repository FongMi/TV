package com.fongmi.android.tv.ui.fragment;

import static android.app.Activity.RESULT_OK;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.activity.result.ActivityResult;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.IdRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.view.OneShotPreDrawListener;
import androidx.fragment.app.FragmentActivity;
import androidx.viewbinding.ViewBinding;
import androidx.viewpager.widget.PagerAdapter;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.LiveConfig;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.api.config.WallConfig;
import com.fongmi.android.tv.databinding.FragmentBackupBinding;
import com.fongmi.android.tv.databinding.ViewBackupActionsBinding;
import com.fongmi.android.tv.databinding.ViewBackupMenuItemBinding;
import com.fongmi.android.tv.db.BackupManager;
import com.fongmi.android.tv.impl.Callback;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.ui.base.BaseFragment;
import com.fongmi.android.tv.ui.custom.SettingsTabs;
import com.fongmi.android.tv.ui.dialog.BackupOptionsDialog;
import com.fongmi.android.tv.ui.dialog.DeviceSyncDialog;
import com.fongmi.android.tv.ui.dialog.RestoreConfirmation;
import com.fongmi.android.tv.ui.dialog.RestoreDialog;
import com.fongmi.android.tv.ui.dialog.WebDavOptionsDialog;
import com.fongmi.android.tv.utils.FileChooser;
import com.fongmi.android.tv.utils.FileUtil;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.PermissionUtil;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.tabs.TabLayout;

import java.io.File;
import java.util.List;

public final class BackupFragment extends BaseFragment {

    private static final String FOCUSED_ACTION = "focusedAction";

    private final ActivityResultLauncher<Intent> restoreFile = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), this::onRestoreFile);
    private final ActivityResultLauncher<Intent> exportFile = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), this::onExportFile);

    private FragmentBackupBinding binding;
    private Pages pages;

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = FragmentBackupBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        pages = new Pages();
        binding.pager.setAdapter(pages);
        bindTabs();
    }

    @Override
    protected void initEvent() {
        getChildFragmentManager().setFragmentResultListener(BackupOptionsDialog.RESULT, getViewLifecycleOwner(), (key, result) -> requestBackup(result.getBoolean(BackupOptionsDialog.FOLDERS)));
        RestoreConfirmation.listen(getChildFragmentManager(), getViewLifecycleOwner(), this::restoreBackup, () -> FileChooser.from(restoreFile).showExtension(BackupManager.BACKUP_EXTENSION));
    }

    @Override
    public void onDestroyView() {
        SettingsTabs.release(binding.tabs, binding.pager);
        binding = null;
        pages = null;
        super.onDestroyView();
    }

    private void bindTabs() {
        TabLayout tabs = binding.tabs;
        SettingsTabs.add(tabs, R.id.backupTab, R.string.setting_backup);
        SettingsTabs.add(tabs, R.id.backupSyncTab, R.string.backup_menu_sync);
        SettingsTabs.bind(tabs, binding.pager, this::onTabChanged);
    }

    private void onTabChanged(int position) {
        if (Util.isLeanback()) pages.focusAction(position, View.NO_ID);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (!Util.isLeanback() || binding == null) return;
        View focus = binding.pager.findFocus();
        if (focus != null) outState.putInt(FOCUSED_ACTION, focus.getId());
    }

    @Override
    public void onViewStateRestored(@Nullable Bundle savedInstanceState) {
        super.onViewStateRestored(savedInstanceState);
        if (!Util.isLeanback()) return;
        int id = savedInstanceState == null ? View.NO_ID : savedInstanceState.getInt(FOCUSED_ACTION, View.NO_ID);
        OneShotPreDrawListener.add(binding.pager, () -> pages.focusAction(binding.pager.getCurrentItem(), id));
    }

    public boolean onTabKey(KeyEvent event) {
        return binding != null && SettingsTabs.onKey(binding.tabs, binding.pager, event);
    }

    private ViewBackupActionsBinding createBackupPage() {
        ViewBackupActionsBinding page = createPage(Action.BACKUP, Action.RESTORE);
        bindAction(page.third, Action.EXPORT);
        page.automatic.getRoot().setId(R.id.autoBackup);
        page.automatic.title.setText(R.string.backup_auto);
        page.automatic.value.setVisibility(View.VISIBLE);
        page.automatic.value.setText(Setting.getSwitch(BackupManager.isAutoBackup()));
        page.automatic.getRoot().setOnClickListener(view -> toggleAutoBackup(page.automatic));
        linkFocus(page.second, page.third);
        linkFocus(page.third, page.automatic);
        return page;
    }

    private ViewBackupActionsBinding createSyncPage() {
        ViewBackupActionsBinding page = createPage(Action.DEVICE, Action.WEBDAV);
        page.third.getRoot().setVisibility(View.GONE);
        page.automatic.getRoot().setVisibility(View.GONE);
        return page;
    }

    private void toggleAutoBackup(ViewBackupMenuItemBinding item) {
        boolean enabled = !BackupManager.isAutoBackup();
        BackupManager.putAutoBackup(enabled);
        item.value.setText(Setting.getSwitch(enabled));
    }

    private ViewBackupActionsBinding createPage(Action first, Action second) {
        ViewBackupActionsBinding page = ViewBackupActionsBinding.inflate(getLayoutInflater(), binding.pager, false);
        bindAction(page.first, first);
        bindAction(page.second, second);
        linkFocus(page.first, page.second);
        if (Util.isLeanback()) page.first.getRoot().setOnKeyListener((view, keyCode, event) -> keyCode == KeyEvent.KEYCODE_DPAD_UP);
        return page;
    }

    private void linkFocus(ViewBackupMenuItemBinding first, ViewBackupMenuItemBinding second) {
        first.getRoot().setNextFocusDownId(second.getRoot().getId());
        second.getRoot().setNextFocusUpId(first.getRoot().getId());
    }

    private void bindAction(ViewBackupMenuItemBinding item, Action action) {
        item.getRoot().setId(action.id);
        item.title.setText(action.title);
        item.getRoot().setOnClickListener(view -> onBackupAction(action));
    }

    private void onBackupAction(Action action) {
        switch (action) {
            case BACKUP -> BackupOptionsDialog.show(getChildFragmentManager());
            case RESTORE -> RestoreDialog.show(getChildFragmentManager());
            case EXPORT -> onExport();
            case DEVICE -> DeviceSyncDialog.show(this);
            case WEBDAV -> WebDavOptionsDialog.show(getChildFragmentManager());
        }
    }

    private void requestBackup(boolean includeFolders) {
        PermissionUtil.requestFile(this, granted -> saveBackup(granted, includeFolders));
    }

    private void saveBackup(boolean granted, boolean includeFolders) {
        if (!granted) {
            Notify.show(R.string.backup_fail);
            return;
        }
        BackupManager.backup(includeFolders, notifyResult(R.string.backup_success, R.string.backup_fail));
    }

    private void onExport() {
        String filename = BackupManager.getExportName();
        if (filename == null) {
            Notify.show(R.string.backup_export_empty);
            return;
        }
        if (Util.isLeanback()) {
            exportToDownloads(filename);
            return;
        }
        try {
            exportFile.launch(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, filename));
        } catch (ActivityNotFoundException e) {
            exportToDownloads(filename);
        }
    }

    private void exportToDownloads(String filename) {
        Callback callback = notifyResult(R.string.backup_export_downloads, R.string.error_file_save);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            BackupManager.exportToDownloads(filename, callback);
        } else {
            PermissionUtil.requestFile(this, granted -> {
                if (granted) BackupManager.exportToDownloads(filename, callback);
                else callback.error();
            });
        }
    }

    private void onExportFile(ActivityResult result) {
        if (result.getResultCode() != RESULT_OK || result.getData() == null) return;
        Uri uri = result.getData().getData();
        if (FileChooser.isFileSource(uri)) BackupManager.export(uri, notifyResult(R.string.file_export_success, R.string.error_file_save));
        else Notify.show(R.string.error_file_save);
    }

    private Callback notifyResult(@StringRes int success, @StringRes int error) {
        return new Callback() {
            @Override
            public void success() {
                Notify.show(success);
            }

            @Override
            public void error() {
                Notify.show(error);
            }
        };
    }

    private void onRestoreFile(ActivityResult result) {
        if (result.getResultCode() != RESULT_OK || result.getData() == null) return;
        Uri uri = result.getData().getData();
        if (FileChooser.isFileSource(uri)) RestoreConfirmation.confirmRestore(requireContext(), FileUtil.getDisplayName(uri), () -> BackupManager.restore(uri, restoreCallback()));
        else Notify.show(R.string.restore_fail);
    }

    private void restoreBackup(File file) {
        BackupManager.restore(file, restoreCallback());
    }

    private Callback restoreCallback() {
        return new Callback() {
            @Override
            public void success() {
                Notify.show(R.string.restore_success);
                reloadConfig();
            }

            @Override
            public void error() {
                Notify.show(R.string.restore_fail);
            }
        };
    }

    private void reloadConfig() {
        FragmentActivity activity = getActivity();
        VodConfig.get().init().load(new Callback() {
            private boolean progress;

            @Override
            public void start() {
                if (activity != null && !activity.isFinishing() && !activity.isDestroyed() && isVisible()) {
                    Notify.progress(activity);
                    progress = true;
                }
            }

            @Override
            public void success() {
                if (progress && !activity.isDestroyed()) Notify.dismiss();
            }

            @Override
            public void error(String msg) {
                if (progress && !activity.isDestroyed()) Notify.dismiss();
                Notify.show(msg);
            }
        });
        LiveConfig.get().init().load();
        WallConfig.get().init().load();
    }

    private enum Action {
        BACKUP(R.id.backup, R.string.setting_backup),
        RESTORE(R.id.restore, R.string.setting_restore),
        EXPORT(R.id.backupExport, R.string.backup_export),
        DEVICE(R.id.device, R.string.device_backup_title),
        WEBDAV(R.id.webdav, R.string.setting_webdav);

        private final int id;
        private final int title;

        Action(int id, int title) {
            this.id = id;
            this.title = title;
        }
    }

    private final class Pages extends PagerAdapter {

        private final List<ViewBackupActionsBinding> content = List.of(createBackupPage(), createSyncPage());

        private void focusAction(int position, @IdRes int id) {
            ViewBackupActionsBinding page = content.get(position);
            View action = page.getRoot().findViewById(id);
            if (action == null || !action.requestFocusFromTouch()) page.first.getRoot().requestFocusFromTouch();
        }

        @Override
        public int getCount() {
            return content.size();
        }

        @NonNull
        @Override
        public Object instantiateItem(@NonNull ViewGroup container, int position) {
            View page = content.get(position).getRoot();
            container.addView(page);
            return page;
        }

        @Override
        public void destroyItem(@NonNull ViewGroup container, int position, @NonNull Object page) {
            container.removeView((View) page);
        }

        @Override
        public boolean isViewFromObject(@NonNull View view, @NonNull Object page) {
            return view == page;
        }
    }
}
