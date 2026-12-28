package com.fongmi.android.tv.ui.dialog;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.OneShotPreDrawListener;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogDevicePairingBinding;
import com.fongmi.android.tv.server.Server;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.PermissionUtil;
import com.fongmi.android.tv.utils.QRCode;

public final class DeviceSyncDialog extends BaseSideSheetDialog {

    private static final String TAG = DeviceSyncDialog.class.getSimpleName();

    private DialogDevicePairingBinding binding;

    public static void show(Fragment fragment) {
        PermissionUtil.requestLocalNetwork(fragment, granted -> {
            if (granted) show(fragment.getChildFragmentManager());
            else Notify.show(R.string.device_network_denied);
        });
    }

    private static void show(FragmentManager manager) {
        if (manager.isStateSaved() || manager.findFragmentByTag(TAG) != null) return;
        if (!Server.get().start()) {
            Notify.show(R.string.server_start_failed);
            return;
        }
        new DeviceSyncDialog().showNow(manager, TAG);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogDevicePairingBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        binding.qr.setImageBitmap(QRCode.getWhiteBitmap(Server.get().getAddress(), QRCode.DEFAULT_SIZE, 4));
        OneShotPreDrawListener.add(binding.button1, binding.button1::requestFocusFromTouch);
    }

    @Override
    protected void initEvent() {
        binding.button1.setOnClickListener(view -> dismiss());
    }
}
