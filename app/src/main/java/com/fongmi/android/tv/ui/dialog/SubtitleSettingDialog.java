package com.fongmi.android.tv.ui.dialog;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.databinding.DialogSubtitleSettingBinding;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.player.subtitle.ExternalFont;
import com.fongmi.android.tv.ui.activity.PlaybackActivity;

public final class SubtitleSettingDialog {

    public static SubtitleSettingDialog create() {
        return new SubtitleSettingDialog();
    }

    public void show(FragmentActivity activity) {
        PlaybackDialog.showSetting(activity, "subtitle_setting", BottomSheet::new, SideSheet::new);
    }

    public static final class BottomSheet extends PlaybackSheetDialog {

        private final ExternalFontSelector fontSelector = ExternalFontSelector.forSubtitles(this, this::onFontSelected);
        private DialogSubtitleSettingBinding binding;
        private SubtitleSettingPanel panel;

        @Override
        protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
            return binding = DialogSubtitleSettingBinding.inflate(inflater, container, false);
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
            PlaybackActivity activity = (PlaybackActivity) requireActivity();
            panel = new SubtitleSettingPanel(binding, activity.getPlaybackSubtitleView(), player, fontSelector);
            panel.bind();
        }

        private void onFontSelected(@Nullable ExternalFont.Item font) {
            if (panel != null) panel.onFontSelected(font);
        }

        @Override
        public void onResume() {
            super.onResume();
            if (panel != null) panel.onResume();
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

        private final ExternalFontSelector fontSelector = ExternalFontSelector.forSubtitles(this, this::onFontSelected);
        private DialogSubtitleSettingBinding binding;
        private SubtitleSettingPanel panel;

        @Override
        protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
            return binding = DialogSubtitleSettingBinding.inflate(inflater, container, false);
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
            PlaybackActivity activity = (PlaybackActivity) requireActivity();
            panel = new SubtitleSettingPanel(binding, activity.getPlaybackSubtitleView(), player, fontSelector);
            panel.bind();
        }

        private void onFontSelected(@Nullable ExternalFont.Item font) {
            if (panel != null) panel.onFontSelected(font);
        }

        @Override
        public void onResume() {
            super.onResume();
            if (panel != null) panel.onResume();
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
