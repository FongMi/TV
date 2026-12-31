package com.fongmi.android.tv.ui.dialog;

import androidx.fragment.app.Fragment;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Device;
import com.fongmi.android.tv.utils.RemoteDeviceUrl;

public class DeviceSyncDialog extends DeviceDialog {

    private static final String TAG = DeviceSyncDialog.class.getSimpleName();

    public static void show(Fragment fragment) {
        var manager = fragment.getChildFragmentManager();
        if (manager.isStateSaved() || manager.findFragmentByTag(TAG) != null) return;
        new DeviceSyncDialog().showNow(manager, TAG);
    }

    @Override
    protected void initView() {
        super.initView();
        binding.title.setText(R.string.device_backup_title);
    }

    @Override
    protected void onScanned(String address) {
        super.onScanned(RemoteDeviceUrl.origin(address));
    }

    @Override
    public void onItemClick(Device device) {
        DeviceBackupDialog.show(this, device);
    }
}
