package com.fongmi.android.tv.ui.dialog;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.databinding.DialogSpeedSettingBinding;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.Util;

public final class SpeedSettingDialog {

    private static final String TAG = "playback_speed";

    public static SpeedSettingDialog create() {
        return new SpeedSettingDialog();
    }

    public void show(FragmentActivity activity) {
        FragmentManager manager = activity.getSupportFragmentManager();
        if (!manager.isStateSaved() && manager.getFragments().stream().noneMatch(Sheet.class::isInstance)) createSheet(activity).showNow(manager, TAG);
    }

    private static Sheet createSheet(FragmentActivity activity) {
        return PlaybackDialog.usesSideSheet(activity) ? new SideSheet() : new BottomSheet();
    }

    private abstract static class Sheet extends PlaybackSheetDialog {

        private DialogSpeedSettingBinding binding;

        @Override
        protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
            return binding = DialogSpeedSettingBinding.inflate(inflater, container, false);
        }

        @Override
        protected boolean usesSideSheet() {
            return PlaybackDialog.usesSideSheet(requireActivity());
        }

        @Override
        protected boolean updatesSheetPresentation() {
            return true;
        }

        @Override
        protected void initView() {
            PlaybackDialog.observe(this, player -> {
                if (player != null) new SpeedSettingPanel(binding, player).bind();
            });
        }

        @Override
        public void onDestroyView() {
            binding = null;
            super.onDestroyView();
        }

        @Override
        protected boolean limitsHeightToHalf() {
            return true;
        }

        @Override
        protected int getSideSheetWidth(View host) {
            Context context = host.getContext();
            int width = Math.min(ResUtil.dp2px(context, 440), host.getWidth() / 3 + ResUtil.dp2px(context, 20));
            if (!Util.isLeanback()) return width;
            return Math.min(host.getWidth(), Math.max(width, ResUtil.dp2px(context, 320)));
        }
    }

    public static final class BottomSheet extends Sheet {
    }

    public static final class SideSheet extends Sheet {
    }
}
