package com.fongmi.android.tv.ui.dialog;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.databinding.DialogAudioSettingBinding;
import com.fongmi.android.tv.player.PlayerManager;

public final class AudioSettingDialog {

    public static AudioSettingDialog create() {
        return new AudioSettingDialog();
    }

    public void show(FragmentActivity activity) {
        PlaybackDialog.showSetting(activity, "audio_setting", BottomSheet::new, SideSheet::new);
    }

    public static final class BottomSheet extends PlaybackSheetDialog {

        private DialogAudioSettingBinding binding;
        private AudioSettingPanel panel;

        @Override
        protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
            return binding = DialogAudioSettingBinding.inflate(inflater, container, false);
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
            if (panel != null) panel.release();
            panel = null;
            if (player == null) return;
            panel = new AudioSettingPanel(binding, player);
            panel.bind();
        }

        @Override
        public void onDestroyView() {
            if (panel != null) panel.release();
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

        private DialogAudioSettingBinding binding;
        private AudioSettingPanel panel;

        @Override
        protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
            return binding = DialogAudioSettingBinding.inflate(inflater, container, false);
        }

        @Override
        protected void initView() {
            PlaybackDialogFocus.preferCheckedChips(binding.getRoot());
            PlaybackDialog.observe(this, this::bindPlayer);
        }

        private void bindPlayer(PlayerManager player) {
            if (panel != null) panel.release();
            panel = null;
            if (player == null) return;
            panel = new AudioSettingPanel(binding, player);
            panel.bind();
        }

        @Override
        public void onDestroyView() {
            if (panel != null) panel.release();
            panel = null;
            binding = null;
            super.onDestroyView();
        }
    }
}
