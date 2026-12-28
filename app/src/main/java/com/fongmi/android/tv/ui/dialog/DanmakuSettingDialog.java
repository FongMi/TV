package com.fongmi.android.tv.ui.dialog;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.databinding.DialogDanmakuSettingBinding;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.player.subtitle.ExternalFont;

public final class DanmakuSettingDialog {

    public static DanmakuSettingDialog create() {
        return new DanmakuSettingDialog();
    }

    public void show(FragmentActivity activity) {
        PlaybackDialog.showSetting(activity, "danmaku_setting", BottomSheet::new, SideSheet::new);
    }

    public static final class BottomSheet extends PlaybackSheetDialog {

        private final ExternalFontSelector fontSelector = new ExternalFontSelector(this, this::onFontSelected);
        private DialogDanmakuSettingBinding binding;
        private DanmakuSettingPanel panel;

        @Override
        protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
            return binding = DialogDanmakuSettingBinding.inflate(inflater, container, false);
        }

        @Override
        protected boolean limitsHeightToHalf() {
            return true;
        }

        @Override
        protected void initView() {
            PlaybackDialogFocus.preferCheckedChips(binding.getRoot());
            PlaybackDialog.observe(this, this::bindPlayer);
        }

        private void bindPlayer(PlayerManager player) {
            PlaybackChoiceDialog.dismiss(this);
            if (panel != null) panel.release();
            fontSelector.release();
            panel = null;
            if (player == null) return;
            panel = new DanmakuSettingPanel(binding, player, fontSelector);
            panel.bind();
        }

        private void onFontSelected(@Nullable ExternalFont.Item font) {
            if (panel != null) panel.onFontSelected(font);
        }

        @Override
        public void onDestroyView() {
            if (panel != null) panel.release();
            fontSelector.release();
            panel = null;
            binding = null;
            super.onDestroyView();
        }
    }

    public static final class SideSheet extends BaseSideSheetDialog {

        @Override
        protected boolean followsPlaybackTheme() {
            return true;
        }

        private final ExternalFontSelector fontSelector = new ExternalFontSelector(this, this::onFontSelected);
        private DialogDanmakuSettingBinding binding;
        private DanmakuSettingPanel panel;

        @Override
        protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
            return binding = DialogDanmakuSettingBinding.inflate(inflater, container, false);
        }

        @Override
        protected void initView() {
            PlaybackDialogFocus.preferCheckedChips(binding.getRoot());
            PlaybackDialog.observe(this, this::bindPlayer);
        }

        private void bindPlayer(PlayerManager player) {
            PlaybackChoiceDialog.dismiss(this);
            if (panel != null) panel.release();
            fontSelector.release();
            panel = null;
            if (player == null) return;
            panel = new DanmakuSettingPanel(binding, player, fontSelector);
            panel.bind();
        }

        private void onFontSelected(@Nullable ExternalFont.Item font) {
            if (panel != null) panel.onFontSelected(font);
        }

        @Override
        public void onDestroyView() {
            if (panel != null) panel.release();
            fontSelector.release();
            panel = null;
            binding = null;
            super.onDestroyView();
        }
    }
}
