package com.fongmi.android.tv.ui.dialog;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.KeepJobService;
import com.fongmi.android.tv.KeepUpdater;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogPlaybackChoicesBinding;
import com.fongmi.android.tv.databinding.ItemKeepNotificationsBinding;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.utils.PermissionUtil;

public final class KeepSettingDialog extends SettingsSheet {

    private static final String TAG = "keep_setting";
    private DialogPlaybackChoicesBinding binding;

    public static void show(FragmentManager manager) {
        if (manager.isStateSaved() || manager.findFragmentByTag(TAG) != null) return;
        new KeepSettingDialog().showNow(manager, TAG);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogPlaybackChoicesBinding.inflate(inflater, container, false);
    }

    @Override
    protected int getSideSheetWidth(View host) {
        return ListSheetWidth.get(host, binding.choices);
    }

    @Override
    protected void initView() {
        binding.title.setText(R.string.nav_setting);
        View added = PlaybackDialog.addActionRow(binding.choices, getText(R.string.keep_added), view -> onSort(false));
        View recent = PlaybackDialog.addActionRow(binding.choices, getText(R.string.keep_recent), view -> onSort(true));
        PlaybackDialog.markActionSelected(Setting.isKeepRecent() ? recent : added);
        PlaybackDialog.addActionRow(binding.choices, getText(R.string.keep_check), this::onCheck);
        addNotifications();
    }

    private void addNotifications() {
        ItemKeepNotificationsBinding item = ItemKeepNotificationsBinding.inflate(getLayoutInflater(), binding.choices, false);
        item.notifications.setChecked(Setting.isKeepNotify());
        item.notifications.setOnCheckedChangeListener(this::onNotifications);
        item.getRoot().setOnClickListener(view -> item.notifications.performClick());
        binding.choices.addView(item.getRoot());
    }

    private void onSort(boolean recent) {
        ((Listener) requireActivity()).onSort(recent);
        dismiss();
    }

    private void onCheck(View view) {
        dismiss();
        KeepUpdater.check();
    }

    private void onNotifications(CompoundButton button, boolean enabled) {
        KeepUpdater.setNotifications(enabled);
        KeepJobService.schedule();
        if (enabled) PermissionUtil.requestNotify(requireActivity());
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }

    public interface Listener {

        void onSort(boolean recent);
    }
}
