package com.fongmi.android.tv.ui.dialog;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.KeepUpdater;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogPlaybackChoicesBinding;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.utils.PermissionUtil;

public final class KeepSettingDialog extends BaseSideSheetDialog {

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
    protected int getWidth(View host) {
        return ListSheetWidth.get(host, binding.choices);
    }

    @Override
    protected void initView() {
        binding.title.setText(R.string.home_setting);
        View added = PlaybackDialog.addActionRow(binding.choices, getText(R.string.keep_added), view -> onSort(false));
        View recent = PlaybackDialog.addActionRow(binding.choices, getText(R.string.keep_recent), view -> onSort(true));
        PlaybackDialog.addActionRow(binding.choices, getText(R.string.keep_check), this::onCheck);
        PlaybackDialog.addActionRow(binding.choices, getNotifyText(Setting.isKeepNotify()), this::onNotify);
        View selected = Setting.isKeepRecent() ? recent : added;
        PlaybackDialog.markActionSelected(selected);
        PlaybackDialogFocus.request(binding.getRoot(), selected);
    }

    private String getNotifyText(boolean enabled) {
        return getString(R.string.detail_title, getString(R.string.keep_notifications), Setting.getSwitch(enabled));
    }

    private void onSort(boolean recent) {
        ((Listener) requireActivity()).onSort(recent);
        dismiss();
    }

    private void onCheck(View view) {
        dismiss();
        KeepUpdater.check();
    }

    private void onNotify(View view) {
        boolean enabled = !Setting.isKeepNotify();
        KeepUpdater.setNotifications(enabled);
        TextView text = view.findViewById(R.id.text);
        text.setText(getNotifyText(enabled));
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
