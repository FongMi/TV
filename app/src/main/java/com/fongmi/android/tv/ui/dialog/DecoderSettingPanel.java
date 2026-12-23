package com.fongmi.android.tv.ui.dialog;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.widget.LinearLayoutCompat;
import androidx.fragment.app.DialogFragment;
import androidx.media3.common.C;
import androidx.media3.common.DecoderMode;
import androidx.media3.common.Player;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogDecoderModeBinding;
import com.fongmi.android.tv.databinding.ViewDecoderModeRowBinding;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.utils.ResUtil;
import com.google.android.material.button.MaterialButton;

import java.util.List;

final class DecoderSettingPanel implements Player.Listener {

    private final DialogDecoderModeBinding binding;
    private final PlayerManager player;
    private final Player eventSource;
    private final OnBackPressedCallback backCallback = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            closeDecoderNames();
        }
    };
    private int trackType = C.TRACK_TYPE_VIDEO;

    DecoderSettingPanel(DialogDecoderModeBinding binding, PlayerManager player) {
        this.binding = binding;
        this.player = player;
        this.eventSource = player.getVideoSettingEventSource();
    }

    void bind(DialogFragment owner) {
        binding.auto.title.setText(R.string.decoder_mode_auto);
        binding.auto.summary.setText(R.string.decoder_mode_auto_detail);
        binding.hardware.title.setText(R.string.decoder_mode_hardware);
        binding.hardware.summary.setText(R.string.decoder_mode_hardware_detail);
        binding.software.title.setText(R.string.decoder_mode_software);
        binding.software.summary.setText(R.string.decoder_mode_software_detail);
        binding.ffmpeg.title.setText(R.string.decoder_mode_ffmpeg);
        binding.preferred.title.setText(R.string.decoder_preferred);
        SettingPanelViews.bindTabs(binding.tabGroup, getTabs(), this::showTab);
        PlaybackDialog.bindBackCallback(owner, backCallback);
        PlaybackDialogFocus.selectFirstTab(binding.getRoot(), binding.tabGroup, binding.tabVideo);
        if (eventSource != null) eventSource.addListener(this);
        showModes();
    }

    void release() {
        if (eventSource != null) eventSource.removeListener(this);
        binding.tabGroup.clearOnButtonCheckedListeners();
        binding.auto.getRoot().setOnClickListener(null);
        binding.hardware.getRoot().setOnClickListener(null);
        binding.software.getRoot().setOnClickListener(null);
        binding.ffmpeg.getRoot().setOnClickListener(null);
        binding.preferred.getRoot().setOnClickListener(null);
        backCallback.remove();
        binding.decoderNames.removeAllViews();
    }

    @Override
    public void onEvents(Player source, Player.Events events) {
        if (player.isReleased() || !events.containsAny(Player.EVENT_TRACKS_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_PLAYER_ERROR, Player.EVENT_VIDEO_SIZE_CHANGED)) return;
        if (binding.decoderNames.getVisibility() != View.VISIBLE) showModes();
        else if (events.contains(Player.EVENT_TRACKS_CHANGED)) showDecoderNames();
    }

    private MaterialButton[] getTabs() {
        return new MaterialButton[]{binding.tabVideo, binding.tabAudio};
    }

    private void showTab(int index) {
        trackType = index == 0 ? C.TRACK_TYPE_VIDEO : C.TRACK_TYPE_AUDIO;
        showModes();
    }

    private void showModes() {
        setDecoderNamesVisible(false);
        binding.decoderNames.removeAllViews();
        List<DecoderMode> modes = player.getAvailableDecoderModes(trackType);
        String preferred = player.getPreferredDecoderName(trackType);
        DecoderMode selected = preferred.isEmpty() ? player.getDecoderMode(trackType) : null;
        binding.unavailable.setText(R.string.decoder_mode_unavailable);
        binding.unavailable.setVisibility(modes.isEmpty() ? View.VISIBLE : View.GONE);
        bindMode(binding.auto, DecoderMode.AUTO, modes, selected);
        bindMode(binding.hardware, DecoderMode.HARDWARE, modes, selected);
        bindMode(binding.software, DecoderMode.SOFTWARE, modes, selected);
        bindFfmpegMode(modes, selected);
        bindPreferredMode(preferred, !modes.isEmpty());
    }

    private void bindFfmpegMode(List<DecoderMode> modes, DecoderMode selected) {
        boolean mpvAudio = player.getEngine() == PlayerSetting.ENGINE_MPV && trackType == C.TRACK_TYPE_AUDIO;
        boolean needsMpvUpdate = mpvAudio && !player.supportsMpvAudioDecoderModes();
        int ffmpegDetail = mpvAudio ? R.string.decoder_mode_ffmpeg_audio_detail : R.string.decoder_mode_ffmpeg_detail;
        binding.ffmpeg.summary.setText(needsMpvUpdate ? R.string.decoder_mode_ffmpeg_audio_update : ffmpegDetail);
        bindMode(binding.ffmpeg, DecoderMode.FFMPEG, modes, selected);
        if (needsMpvUpdate) binding.ffmpeg.getRoot().setVisibility(View.VISIBLE);
        binding.ffmpeg.getRoot().setEnabled(!needsMpvUpdate);
    }

    private void bindPreferredMode(String preferred, boolean supported) {
        binding.preferred.getRoot().setVisibility(supported ? View.VISIBLE : View.GONE);
        binding.preferred.getRoot().setSelected(!preferred.isEmpty());
        binding.preferred.summary.setText(getPreferredDecoderSummary(preferred));
        binding.preferred.getRoot().setContentDescription(binding.preferred.title.getText() + ", " + binding.preferred.summary.getText());
        binding.preferred.getRoot().setOnClickListener(view -> showDecoderNames());
    }

    private String getPreferredDecoderSummary(String preferred) {
        Context context = binding.getRoot().getContext();
        if (preferred.isEmpty()) return context.getString(R.string.decoder_preferred_detail);
        if (player.getDecoderNames(trackType).contains(preferred)) return preferred;
        return context.getString(R.string.decoder_preferred_name_unavailable, preferred);
    }

    private void bindMode(ViewDecoderModeRowBinding row, DecoderMode mode, List<DecoderMode> modes, DecoderMode selected) {
        row.getRoot().setVisibility(modes.contains(mode) ? View.VISIBLE : View.GONE);
        row.getRoot().setSelected(mode == selected);
        row.getRoot().setContentDescription(row.title.getText() + ", " + row.summary.getText());
        row.getRoot().setOnClickListener(view -> selectMode(mode));
    }

    private void selectMode(DecoderMode mode) {
        if (player.isReleased()) return;
        player.setDecoderMode(trackType, mode);
        showModes();
    }

    private void showDecoderNames() {
        if (player.isReleased()) return;
        View focused = binding.decoderNames.findFocus();
        Object focusedName = focused == null ? null : focused.getTag();
        for (ViewDecoderModeRowBinding row : List.of(binding.auto, binding.hardware, binding.software, binding.ffmpeg, binding.preferred)) row.getRoot().setVisibility(View.GONE);
        binding.decoderNames.removeAllViews();
        setDecoderNamesVisible(true);
        List<String> names = player.getDecoderNames(trackType);
        binding.unavailable.setText(R.string.decoder_preferred_unavailable);
        binding.unavailable.setVisibility(names.isEmpty() ? View.VISIBLE : View.GONE);
        View focus = bindDecoderNames(names, player.getPreferredDecoderName(trackType), focusedName);
        MaterialButton tab = trackType == C.TRACK_TYPE_AUDIO ? binding.tabAudio : binding.tabVideo;
        PlaybackDialogFocus.request(binding.getRoot(), focus == null ? tab : focus);
    }

    private View bindDecoderNames(List<String> names, String selected, Object focusedName) {
        View focus = null;
        View retainedFocus = null;
        for (String name : names) {
            boolean chosen = name.equals(selected);
            View row = addDecoderRow(name, chosen);
            if (name.equals(focusedName)) retainedFocus = row;
            if (focus == null || chosen) focus = row;
        }
        return retainedFocus == null ? focus : retainedFocus;
    }

    private View addDecoderRow(String name, boolean selected) {
        ViewDecoderModeRowBinding row = ViewDecoderModeRowBinding.inflate(LayoutInflater.from(binding.getRoot().getContext()), binding.decoderNames, false);
        View item = row.getRoot();
        LinearLayoutCompat.LayoutParams params = (LinearLayoutCompat.LayoutParams) item.getLayoutParams();
        if (binding.decoderNames.getChildCount() > 0) params.topMargin = ResUtil.dp2px(item.getContext(), 16);
        row.title.setText(name);
        row.summary.setVisibility(View.GONE);
        item.setTag(name);
        item.setSelected(selected);
        item.setContentDescription(name);
        item.setOnClickListener(view -> selectDecoderName(name));
        binding.decoderNames.addView(item);
        return item;
    }

    private void selectDecoderName(String name) {
        if (!player.isReleased()) player.setPreferredDecoderName(trackType, name);
        closeDecoderNames();
    }

    private void setDecoderNamesVisible(boolean visible) {
        binding.decoderNames.setVisibility(visible ? View.VISIBLE : View.GONE);
        backCallback.setEnabled(visible);
    }

    private void closeDecoderNames() {
        showModes();
        PlaybackDialogFocus.request(binding.getRoot(), binding.preferred.getRoot());
    }
}
