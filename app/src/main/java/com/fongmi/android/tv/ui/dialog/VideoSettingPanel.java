package com.fongmi.android.tv.ui.dialog;

import static com.fongmi.android.tv.ui.dialog.SettingPanelViews.applyEnabled;

import android.view.View;
import android.widget.CompoundButton;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.media3.common.DolbyVisionOutputPolicy;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.mpvplayer.MpvPlayer;
import androidx.media3.mpvplayer.MpvPlayer.VideoOutputOption;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogVideoSettingBinding;
import com.fongmi.android.tv.databinding.ViewSettingSliderBinding;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.player.effect.video.VideoEffectPreset;
import com.fongmi.android.tv.player.effect.video.VideoEffectProfile;
import com.fongmi.android.tv.player.mpv.MpvUtil;
import com.fongmi.android.tv.setting.OutputSetting;
import com.fongmi.android.tv.setting.OutputSetting.Anime4kMode;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.setting.VideoSetting;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.SliderUtil;
import com.fongmi.android.tv.utils.Util;
import com.github.catvod.utils.Task;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.slider.Slider;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;

final class VideoSettingPanel implements Player.Listener {

    private static final int TAB_ADVANCED = 2;
    private static final int[][] PRESETS = {
            {VideoEffectPreset.OFF, R.id.presetOriginal},
            {VideoEffectPreset.NATURAL, R.id.presetNatural},
            {VideoEffectPreset.VIVID, R.id.presetVivid},
            {VideoEffectPreset.CLEAR, R.id.presetClear},
            {VideoEffectPreset.BRIGHT, R.id.presetBright},
            {VideoEffectPreset.CINEMA, R.id.presetCinema},
            {VideoEffectPreset.SOFT, R.id.presetSoft},
            {VideoEffectPreset.WARM, R.id.presetWarm},
            {VideoEffectPreset.COOL, R.id.presetCool},
            {VideoEffectPreset.COMFORT, R.id.presetComfort},
            {VideoEffectPreset.ANIME, R.id.presetAnime},
            {VideoEffectPreset.SPORT, R.id.presetSport},
            {VideoEffectPreset.GAME, R.id.presetGame},
            {VideoEffectPreset.CUSTOM, R.id.presetCustom},
    };

    private final DialogVideoSettingBinding binding;
    private final PlayerManager player;
    @Nullable private final Player eventSource;
    private final MotionSettingPanel motionPanel;
    @Nullable private final MpvDeinterlaceSettingPanel deinterlacePanel;
    private final Runnable mpvMotionListener = this::updateMpvControls;
    private int currentTab;
    private boolean previewOriginal;
    private boolean effectsSupported;
    private int effectsError;
    private boolean released;
    private boolean resettingAdvanced;
    private boolean sdrOutputBeforeChange;
    @Nullable private ListenableFuture<Void> sdrOutputChange;
    @Nullable private ListenableFuture<Void> anime4kChange;

    VideoSettingPanel(DialogVideoSettingBinding binding, PlayerManager player) {
        this.binding = binding;
        this.player = player;
        this.eventSource = player.getVideoSettingEventSource();
        this.motionPanel = new MotionSettingPanel(binding.motion, eventSource, player.getExoMotionController());
        this.deinterlacePanel = eventSource instanceof MpvPlayer mpv ? new MpvDeinterlaceSettingPanel(binding.deinterlace, mpv) : null;
    }

    void bind() {
        motionPanel.bind();
        updatePresetCheck();
        bindSliders();
        bindAdvanced();
        SettingPanelViews.bindCompare(binding.compare, this::previewOriginal);
        bindReset();
        SettingPanelViews.bindPlaybackTabs(binding.tabGroup, getTabs(), this::showTab);
        updateControls();
        if (eventSource != null) eventSource.addListener(this);
    }

    void release() {
        released = true;
        if (eventSource != null) eventSource.removeListener(this);
        if (eventSource instanceof MpvPlayer mpv) mpv.removeMotionInterpolationListener(mpvMotionListener);
        motionPanel.release();
        if (deinterlacePanel != null) {
            deinterlacePanel.release();
        } else {
            binding.deinterlace.deinterlaceToggle.setOnClickListener(null);
            binding.deinterlace.getRoot().setVisibility(View.GONE);
        }
        binding.tabGroup.clearOnButtonCheckedListeners();
        binding.tunnel.setOnCheckedChangeListener(null);
        binding.sdrVideoOutput.sdrOutput.setOnClickListener(null);
        binding.dolbyVisionGroup.setOnCheckedStateChangeListener(null);
        binding.mpvOutput.mpvGpuNext.setOnClickListener(null);
        binding.mpvOutput.mpvVulkan.setOnClickListener(null);
        binding.mpvOutput.mpvDirectVideoOutput.setOnClickListener(null);
        binding.anime4k.anime4kOff.setOnClickListener(null);
        binding.anime4k.anime4kFast.setOnClickListener(null);
        binding.anime4k.anime4kHq.setOnClickListener(null);
        previewOriginal(false);
    }

    @Override
    public void onEvents(Player source, Player.Events events) {
        if (source != player.getVideoSettingEventSource()) {
            updateAnime4k();
            return;
        }
        if (events.containsAny(Player.EVENT_TRACKS_CHANGED, Player.EVENT_RENDERED_FIRST_FRAME, Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION)) {
            updateControls();
            updateVideoOutput();
            updateAnime4k();
            motionPanel.updateMotion();
        }
    }

    private void bindAdvanced() {
        bindTunneling();
        if (deinterlacePanel != null) deinterlacePanel.bind();
        else if (eventSource instanceof ExoPlayer) binding.deinterlace.deinterlaceToggle.setOnClickListener(this::onExoDeinterlacingClicked);
        bindDolbyVision();
        binding.sdrVideoOutput.sdrOutput.setOnClickListener(this::onSdrOutputClicked);
        bindVideoOutput();
        bindAnime4k();
    }

    private void onExoDeinterlacingClicked(View view) {
        if (resettingAdvanced) return;
        player.setExoDeinterlacing(eventSource, binding.deinterlace.deinterlaceToggle.isChecked());
        if (!released) updateExoDeinterlacing();
    }

    private void updateExoDeinterlacing() {
        if (!(eventSource instanceof ExoPlayer)) return;
        boolean available = player.canSetExoDeinterlacing(eventSource);
        if (!available && binding.deinterlace.deinterlaceToggle.hasFocus()) binding.tabAdvanced.requestFocus();
        binding.deinterlace.getRoot().setVisibility(available ? View.VISIBLE : View.GONE);
        binding.deinterlace.deinterlaceToggle.setChecked(player.isExoDeinterlacingEnabled());
        binding.deinterlace.deinterlaceToggle.setEnabled(available && !resettingAdvanced);
    }

    private boolean canChangeSdrOutput() {
        if (player.isReleased() || eventSource != player.getVideoSettingEventSource()) return false;
        if (eventSource instanceof ExoPlayer exo) return exo.supportsSdrVideoOutput();
        return eventSource instanceof MpvPlayer mpv && mpv.supportsSdrVideoOutput();
    }

    private boolean isSdrOutputEnabled() {
        if (player.isReleased() || eventSource != player.getVideoSettingEventSource()) return false;
        if (eventSource instanceof ExoPlayer exo) return exo.isSdrVideoOutputEnabled();
        return eventSource instanceof MpvPlayer mpv && mpv.isSdrVideoOutputEnabled();
    }

    private void updateSdrOutput() {
        boolean pending = sdrOutputChange != null;
        boolean available = canChangeSdrOutput();
        boolean enabled = pending ? sdrOutputBeforeChange : isSdrOutputEnabled();
        if (!pending && !available && binding.sdrVideoOutput.sdrOutput.hasFocus()) binding.tabAdvanced.requestFocus();
        binding.sdrVideoOutput.getRoot().setVisibility(pending || available || enabled ? View.VISIBLE : View.GONE);
        binding.sdrVideoOutput.sdrOutput.setChecked(enabled);
        binding.sdrVideoOutput.sdrOutput.setEnabled(pending || available);
        binding.sdrVideoOutput.sdrOutput.setClickable(!pending && available && !resettingAdvanced);
    }

    private void onSdrOutputClicked(View view) {
        if (resettingAdvanced || sdrOutputChange != null || !canChangeSdrOutput()) {
            updateSdrOutput();
            return;
        }
        sdrOutputBeforeChange = isSdrOutputEnabled();
        boolean enabled = binding.sdrVideoOutput.sdrOutput.isChecked();
        ListenableFuture<Void> change = requestSdrOutput(enabled);
        sdrOutputChange = change;
        updateSdrOutput();
        Futures.addCallback(change, Task.callback(result -> onSdrOutputFinished(null), this::onSdrOutputFinished), ContextCompat.getMainExecutor(view.getContext()));
    }

    private ListenableFuture<Void> requestSdrOutput(boolean enabled) {
        if (eventSource instanceof ExoPlayer exo) return exo.setSdrVideoOutputEnabled(enabled);
        if (eventSource instanceof MpvPlayer mpv) return mpv.setSdrVideoOutputEnabled(enabled);
        return Futures.immediateCancelledFuture();
    }

    private void onSdrOutputFinished(@Nullable Throwable error) {
        sdrOutputChange = null;
        if (released) return;
        updateSdrOutput();
        if (eventSource != player.getVideoSettingEventSource()) return;
        if (error != null && !(error instanceof CancellationException)) Notify.show(Notify.getError(R.string.player_sdr_output, error));
    }

    private void bindTunneling() {
        boolean tunnelingAvailable = player.canSetTunneling();
        binding.tunnelRow.setVisibility(tunnelingAvailable ? View.VISIBLE : View.GONE);
        binding.tunnel.setOnCheckedChangeListener(null);
        binding.tunnel.setChecked(OutputSetting.isTunnelingEnabled());
        binding.tunnel.setEnabled(!resettingAdvanced);
        if (tunnelingAvailable) binding.tunnel.setOnCheckedChangeListener(this::onTunnelChanged);
    }

    private void bindDolbyVision() {
        String[] modes = ResUtil.getStringArray(R.array.select_dolby_vision_output);
        binding.dolbyVisionAuto.setText(modes[DolbyVisionOutputPolicy.AUTO]);
        binding.dolbyVisionOn.setText(modes[DolbyVisionOutputPolicy.ASSUME_SUPPORTED]);
        binding.dolbyVisionOff.setText(modes[DolbyVisionOutputPolicy.ASSUME_UNSUPPORTED]);
        updateDolbyVision();
        binding.dolbyVisionGroup.setOnCheckedStateChangeListener(this::onDolbyVisionChecked);
    }

    private void updateDolbyVision() {
        Chip chip = switch (getDisplayedDolbyVisionPolicy()) {
            case DolbyVisionOutputPolicy.ASSUME_SUPPORTED -> binding.dolbyVisionOn;
            case DolbyVisionOutputPolicy.ASSUME_UNSUPPORTED -> binding.dolbyVisionOff;
            default -> binding.dolbyVisionAuto;
        };
        binding.dolbyVisionGroup.check(chip.getId());
        applyEnabled(binding.dolbyVisionGroup, !resettingAdvanced);
    }

    @DolbyVisionOutputPolicy.Mode
    private int getDisplayedDolbyVisionPolicy() {
        Integer pending = eventSource instanceof MpvPlayer mpv ? mpv.getPendingDolbyVisionOutputPolicy() : null;
        return pending == null ? OutputSetting.getDolbyVisionOutputPolicy() : pending;
    }

    private void onTunnelChanged(CompoundButton button, boolean enabled) {
        player.setTunnelingEnabled(enabled);
    }

    private void onDolbyVisionChecked(ChipGroup group, List<Integer> checkedIds) {
        if (resettingAdvanced || checkedIds.isEmpty()) return;
        int chipId = checkedIds.get(0);
        int mode = DolbyVisionOutputPolicy.AUTO;
        if (chipId == R.id.dolbyVisionOn) mode = DolbyVisionOutputPolicy.ASSUME_SUPPORTED;
        else if (chipId == R.id.dolbyVisionOff) mode = DolbyVisionOutputPolicy.ASSUME_UNSUPPORTED;
        if (mode == getDisplayedDolbyVisionPolicy()) return;
        Futures.addCallback(player.setDolbyVisionOutputPolicy(eventSource, mode), Task.callback(
                result -> onDolbyVisionFinished(null), this::onDolbyVisionFinished), MoreExecutors.directExecutor());
    }

    private void onDolbyVisionFinished(@Nullable Throwable error) {
        if (released) return;
        updateMpvControls();
        if (error != null && !(error instanceof CancellationException)) Notify.show(Notify.getError(R.string.player_dolby_vision_output, error));
    }

    private void bindVideoOutput() {
        binding.mpvOutput.mpvVulkan.setOnClickListener(this::onVulkanClicked);
        if (eventSource instanceof MpvPlayer mpv) {
            binding.mpvOutput.mpvGpuNext.setOnClickListener(this::onMpvGpuNextClicked);
            binding.mpvOutput.mpvDirectVideoOutput.setOnClickListener(this::onMpvDirectVideoOutputClicked);
            mpv.addMotionInterpolationListener(mpvMotionListener);
        }
        updateVideoOutput();
    }

    private void updateMpvControls() {
        updateDolbyVision();
        updateVideoOutput();
        updateAnime4k();
        updateControls();
    }

    private void bindAnime4k() {
        updateAnime4k();
        if (!(eventSource instanceof MpvPlayer)) return;
        binding.anime4k.anime4kOff.setOnClickListener(this::onAnime4kClicked);
        binding.anime4k.anime4kFast.setOnClickListener(this::onAnime4kClicked);
        binding.anime4k.anime4kHq.setOnClickListener(this::onAnime4kClicked);
    }

    private boolean isMpvDirectOutput() {
        return eventSource instanceof MpvPlayer mpv && mpv.getVideoEffectsSupport() == MpvPlayer.VIDEO_EFFECTS_UNSUPPORTED_DIRECT_OUTPUT;
    }

    private void updateAnime4k() {
        boolean available = eventSource instanceof MpvPlayer && eventSource == player.getVideoSettingEventSource();
        binding.anime4k.getRoot().setVisibility(available ? View.VISIBLE : View.GONE);
        if (!available) return;
        ListenableFuture<Void> change = player.getMpvAnime4kChange(eventSource);
        if (change != null && change != anime4kChange) watchAnime4kChange(change, false);
        boolean direct = isMpvDirectOutput();
        int checkedId = switch (direct ? Anime4kMode.OFF : OutputSetting.getMpvAnime4kMode()) {
            case OFF -> R.id.anime4kOff;
            case FAST -> R.id.anime4kFast;
            case HQ -> R.id.anime4kHq;
        };
        binding.anime4k.anime4kGroup.check(checkedId);
        boolean canChange = anime4kChange == null && !resettingAdvanced;
        binding.anime4k.anime4kOff.setClickable(canChange);
        DialogActions.setActionEnabled(binding.anime4k.anime4kFast, !direct);
        binding.anime4k.anime4kFast.setClickable(canChange && !direct);
        DialogActions.setActionEnabled(binding.anime4k.anime4kHq, !direct);
        binding.anime4k.anime4kHq.setClickable(canChange && !direct);
    }

    private void onAnime4kClicked(View view) {
        Anime4kMode mode = getAnime4kMode(view.getId());
        if (!resettingAdvanced && anime4kChange == null && (mode == Anime4kMode.OFF || !isMpvDirectOutput())) watchAnime4kChange(player.setMpvAnime4k(eventSource, mode), true);
        updateAnime4k();
    }

    private Anime4kMode getAnime4kMode(int id) {
        if (id == R.id.anime4kHq) return Anime4kMode.HQ;
        if (id == R.id.anime4kFast) return Anime4kMode.FAST;
        return Anime4kMode.OFF;
    }

    private void watchAnime4kChange(ListenableFuture<Void> change, boolean notifyError) {
        anime4kChange = change;
        Futures.addCallback(change, Task.callback(result -> onAnime4kFinished(null, notifyError), error -> onAnime4kFinished(error, notifyError)), MoreExecutors.directExecutor());
    }

    private void onAnime4kFinished(@Nullable Throwable error, boolean notifyError) {
        anime4kChange = null;
        if (released) return;
        updateAnime4k();
        if (notifyError && eventSource == player.getVideoSettingEventSource() && error != null && !(error instanceof CancellationException)) Notify.show(Notify.getError(R.string.player_mpv_anime4k, error));
    }

    private void updateVideoOutput() {
        if (eventSource instanceof ExoPlayer || hasMpvMotion()) {
            updateVulkanOutput();
            return;
        }
        boolean motionPending = isMpvMotionPending();
        if (!motionPending && isMpvOutputPreparing()) return;
        boolean gpuAvailable = isMpvOutputAvailable();
        boolean directAvailable = isMpvDirectOutputAvailable();
        boolean switchingOutput = eventSource instanceof MpvPlayer mpv && mpv.isVideoOutputChangePending();
        boolean visible = switchingOutput || gpuAvailable || directAvailable || motionPending && binding.mpvOutput.getRoot().getVisibility() == View.VISIBLE;
        binding.mpvOutput.getRoot().setVisibility(visible ? View.VISIBLE : View.GONE);
        if (!visible) return;
        updateMpvGpuOutput(gpuAvailable, motionPending);
        updateMpvDirectOutput(directAvailable, motionPending);
    }

    private boolean hasMpvMotion() {
        return eventSource instanceof MpvPlayer mpv && mpv.getMotionInterpolationFps() > 0 && !mpv.isMotionInterpolationUpdatePending();
    }

    private void updateVulkanOutput() {
        boolean visible = MpvUtil.isVulkanSupported();
        boolean available = !player.isReleased();
        boolean enabled = available && !resettingAdvanced;
        binding.mpvOutput.getRoot().setVisibility(visible ? View.VISIBLE : View.GONE);
        binding.mpvOutput.mpvGpuNextRow.setVisibility(View.GONE);
        binding.mpvOutput.mpvDirectVideoOutputRow.setVisibility(View.GONE);
        binding.mpvOutput.mpvVulkanRow.setVisibility(visible ? View.VISIBLE : View.GONE);
        binding.mpvOutput.mpvVulkan.setChecked(OutputSetting.isMpvVulkan());
        binding.mpvOutput.mpvVulkan.setEnabled(available && (!resettingAdvanced || Util.isLeanback()));
        DialogActions.setActionFocusable(binding.mpvOutput.mpvVulkan, visible && available);
        binding.mpvOutput.mpvVulkan.setClickable(enabled);
    }

    private void updateMpvGpuOutput(boolean available, boolean motionPending) {
        Boolean gpuNext = player.getPendingMpvVideoOutput(eventSource, VideoOutputOption.GPU_NEXT);
        Boolean vulkan = player.getPendingMpvVideoOutput(eventSource, VideoOutputOption.VULKAN);
        boolean visible = available || gpuNext != null || vulkan != null || motionPending && binding.mpvOutput.mpvGpuNextRow.getVisibility() == View.VISIBLE;
        boolean canChange = canChangeMpvOutput(VideoOutputOption.GPU_NEXT);
        updateMpvOutputSwitch(binding.mpvOutput.mpvGpuNext, gpuNext != null ? gpuNext : OutputSetting.isMpvGpuNext(), gpuNext != null, canChange);
        updateMpvOutputSwitch(binding.mpvOutput.mpvVulkan, vulkan != null ? vulkan : OutputSetting.isMpvVulkan(), vulkan != null, canChange);
        binding.mpvOutput.mpvGpuNextRow.setVisibility(visible ? View.VISIBLE : View.GONE);
        binding.mpvOutput.mpvVulkanRow.setVisibility(visible && MpvUtil.isVulkanSupported() ? View.VISIBLE : View.GONE);
    }

    private void updateMpvDirectOutput(boolean available, boolean motionPending) {
        VideoOutputOption option = VideoOutputOption.DIRECT_MEDIACODEC;
        boolean pending = player.getPendingMpvVideoOutput(eventSource, option) != null;
        boolean visible = available || pending || motionPending && binding.mpvOutput.mpvDirectVideoOutputRow.getVisibility() == View.VISIBLE;
        updateMpvOutputSwitch(binding.mpvOutput.mpvDirectVideoOutput, OutputSetting.isMpvDirectVideoOutput(), pending, canChangeMpvOutput(option));
        binding.mpvOutput.mpvDirectVideoOutputRow.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    private void updateMpvOutputSwitch(CompoundButton button, boolean checked, boolean pending, boolean canChange) {
        button.setChecked(checked);
        if (canChange || pending) button.setEnabled(!pending || Util.isLeanback());
        DialogActions.setActionFocusable(button, canChange || pending);
        button.setClickable(canChange && !pending && !resettingAdvanced);
    }

    private boolean isMpvOutputAvailable() {
        return !player.isReleased() && eventSource instanceof MpvPlayer mpv && mpv.canSetVideoOutput();
    }

    private boolean isMpvDirectOutputAvailable() {
        return !player.isReleased() && eventSource instanceof MpvPlayer mpv && mpv.canSetDirectVideoOutput();
    }

    private boolean canChangeMpvOutput(VideoOutputOption option) {
        return !player.isReleased() && eventSource instanceof MpvPlayer mpv && mpv.canSetVideoOutputOption(option);
    }

    private boolean isMpvMotionPending() {
        return eventSource instanceof MpvPlayer mpv && mpv.isMotionInterpolationUpdatePending();
    }

    private boolean isMpvOutputPreparing() {
        return eventSource instanceof MpvPlayer mpv && mpv.isVideoOutputPreparing();
    }

    private void onMpvGpuNextClicked(View view) {
        setMpvVideoOutput(VideoOutputOption.GPU_NEXT, binding.mpvOutput.mpvGpuNext.isChecked());
    }

    private void onVulkanClicked(View view) {
        boolean enabled = binding.mpvOutput.mpvVulkan.isChecked();
        if (eventSource instanceof ExoPlayer || hasMpvMotion()) {
            if (canChangeAdvanced()) player.setVulkanEnabled(eventSource, enabled);
            if (released) return;
            updateVulkanOutput();
            if (eventSource instanceof ExoPlayer && eventSource == player.getVideoSettingEventSource()) motionPanel.updateMotion();
        } else {
            setMpvVideoOutput(VideoOutputOption.VULKAN, enabled);
        }
    }

    private void onMpvDirectVideoOutputClicked(View view) {
        setMpvVideoOutput(VideoOutputOption.DIRECT_MEDIACODEC, binding.mpvOutput.mpvDirectVideoOutput.isChecked());
    }

    private void setMpvVideoOutput(VideoOutputOption option, boolean enabled) {
        if (resettingAdvanced || !canChangeMpvOutput(option) || player.getPendingMpvVideoOutput(eventSource, option) != null) {
            updateVideoOutput();
            return;
        }
        Futures.addCallback(player.setMpvVideoOutput(eventSource, option, enabled), Task.callback(
                result -> onMpvOutputFinished(null), this::onMpvOutputFinished), MoreExecutors.directExecutor());
        updateVideoOutput();
    }

    private void onMpvOutputFinished(@Nullable Throwable error) {
        if (released) return;
        motionPanel.updateMotion();
        updateMpvControls();
        if (error != null && !(error instanceof CancellationException)) Notify.show(Notify.getError(R.string.mpv_script_error, error));
    }

    private void onPresetChecked(ChipGroup group, List<Integer> checkedIds) {
        if (checkedIds.isEmpty()) updatePresetCheck();
        else applyPreset(group, checkedIds.get(0));
    }

    private void applyPreset(ChipGroup group, int chipId) {
        SettingPanelViews.clearOtherPresets(getPresetGroups(), group, this::onPresetChecked);
        previewOriginal(false);
        setVideoSetting(presetForChip(chipId));
        updateSliderValues(VideoSetting.getProfile());
        updateControls();
    }

    private void updatePresetCheck() {
        SettingPanelViews.checkPreset(getPresetGroups(), chipForPreset(getAppliedPreset()), this::onPresetChecked);
    }

    private ChipGroup[] getPresetGroups() {
        return new ChipGroup[]{binding.presetBasicGroup, binding.presetBoostGroup, binding.presetToneGroup, binding.presetSceneGroup, binding.presetCustomGroup};
    }

    private void bindSliders() {
        VideoEffectProfile profile = VideoSetting.getProfile();
        setupSlider(binding.saturation, R.string.video_effect_saturation, VideoSetting.MIN_SATURATION, VideoSetting.MAX_SATURATION, 0.01f, profile.getSaturation(), "%.2f", VideoSetting::putSaturation);
        setupSlider(binding.contrast, R.string.video_effect_contrast, VideoSetting.MIN_CONTRAST, VideoSetting.MAX_CONTRAST, 0.01f, profile.getContrast(), "%.2f", VideoSetting::putContrast);
        setupSlider(binding.brightness, R.string.video_effect_brightness, VideoSetting.MIN_BRIGHTNESS, VideoSetting.MAX_BRIGHTNESS, 0.005f, profile.getBrightness(), "%+.3f", VideoSetting::putBrightness);
        setupSlider(binding.gamma, R.string.video_effect_gamma, VideoSetting.MIN_GAMMA, VideoSetting.MAX_GAMMA, 0.01f, profile.getGamma(), "%.2f", VideoSetting::putGamma);
        setupSlider(binding.hue, R.string.video_effect_hue, VideoSetting.MIN_HUE, VideoSetting.MAX_HUE, 1.0f, profile.getHue(), "%+.0f", VideoSetting::putHue);
        setupSlider(binding.temperature, R.string.video_effect_temperature, VideoSetting.MIN_TEMPERATURE, VideoSetting.MAX_TEMPERATURE, 1.0f, profile.getTemperature(), "%+.0f", VideoSetting::putTemperature);
        setupSlider(binding.sharpness, R.string.video_effect_sharpness, VideoSetting.MIN_SHARPNESS, VideoSetting.MAX_SHARPNESS, 0.01f, profile.getSharpness(), "%.2f", VideoSetting::putSharpness);
        setupSlider(binding.shadow, R.string.video_effect_shadow, VideoSetting.MIN_SHADOW, VideoSetting.MAX_SHADOW, 0.01f, profile.getShadowLift(), "%.2f", VideoSetting::putShadow);
    }

    private void bindReset() {
        binding.reset.setEnabled(true);
        binding.reset.setOnClickListener(this::onReset);
        binding.reset.setOnLongClickListener(this::onResetLong);
    }

    private boolean onResetLong(View view) {
        if (canChangeAdvanced()) resetAll();
        return true;
    }

    private void onReset(View view) {
        if (resettingAdvanced) return;
        previewOriginal(false);
        switch (currentTab) {
            case 0 -> resetPreset();
            case 1 -> resetAdjust();
            case TAB_ADVANCED -> {
                if (canChangeAdvanced()) resetAdvanced();
            }
        }
    }

    private void resetPreset() {
        VideoSetting.putPreset(VideoEffectPreset.OFF);
        syncControls();
        apply();
    }

    private void resetAdjust() {
        VideoSetting.putCustomProfile(VideoEffectProfile.off());
        if (VideoSetting.isEnabled()) VideoSetting.putPreset(VideoEffectPreset.CUSTOM);
        syncControls();
        apply();
    }

    private void resetAll() {
        previewOriginal(false);
        VideoSetting.reset();
        syncControls();
        apply();
        resetAdvanced();
    }

    private boolean canChangeAdvanced() {
        if (resettingAdvanced || released || player.isReleased() || eventSource != player.getVideoSettingEventSource()) return false;
        if (!isAdvancedChangePending()) return true;
        Notify.show(R.string.dialog_processing);
        return false;
    }

    private boolean isAdvancedChangePending() {
        return sdrOutputChange != null || anime4kChange != null || motionPanel.isUpdatePending() || deinterlacePanel != null && deinterlacePanel.isUpdatePending();
    }

    private void resetAdvanced() {
        setResettingAdvanced(true);
        var executor = ContextCompat.getMainExecutor(binding.getRoot().getContext());
        ListenableFuture<Void> change = new VideoAdvancedReset(player, eventSource).apply(executor);
        Futures.addCallback(change, Task.callback(result -> onAdvancedResetFinished(null), this::onAdvancedResetFinished), executor);
    }

    private void onAdvancedResetFinished(@Nullable Throwable error) {
        if (released || eventSource != player.getVideoSettingEventSource()) return;
        setResettingAdvanced(false);
        if (error != null && !(error instanceof CancellationException)) Notify.show(Notify.getError(R.string.video_effect_reset, error));
    }

    private void setResettingAdvanced(boolean resetting) {
        resettingAdvanced = resetting;
        binding.reset.setEnabled(!resetting);
        motionPanel.setResetting(resetting);
        if (deinterlacePanel != null) deinterlacePanel.setResetting(resetting);
        bindTunneling();
        updateMpvControls();
    }

    private void setupSlider(ViewSettingSliderBinding item, int titleRes, float from, float to, float step, float initial, String format, Consumer<Float> setter) {
        item.title.setText(titleRes);
        Slider slider = item.slider;
        slider.setContentDescription(item.title.getText());
        float clamped = SliderUtil.snap(initial, from, to, step);
        slider.clearOnChangeListeners();
        slider.setValueFrom(from);
        slider.setValueTo(to);
        slider.setStepSize(step);
        slider.setLabelFormatter(value -> format(value, format));
        SliderUtil.setValue(slider, clamped);
        item.value.setText(format(clamped, format));
        slider.addOnChangeListener((source, value, fromUser) -> {
            if (!fromUser) return;
            previewOriginal(false);
            float snapped = SliderUtil.snap(source, value);
            setter.accept(snapped);
            item.value.setText(format(snapped, format));
            switchToCustom();
            apply();
        });
    }

    private void updateSliderValues(VideoEffectProfile profile) {
        setSliderValue(binding.saturation, profile.getSaturation(), "%.2f");
        setSliderValue(binding.contrast, profile.getContrast(), "%.2f");
        setSliderValue(binding.brightness, profile.getBrightness(), "%+.3f");
        setSliderValue(binding.gamma, profile.getGamma(), "%.2f");
        setSliderValue(binding.hue, profile.getHue(), "%+.0f");
        setSliderValue(binding.temperature, profile.getTemperature(), "%+.0f");
        setSliderValue(binding.sharpness, profile.getSharpness(), "%.2f");
        setSliderValue(binding.shadow, profile.getShadowLift(), "%.2f");
    }

    private void setSliderValue(ViewSettingSliderBinding item, float value, String format) {
        float snapped = SliderUtil.snap(item.slider, value);
        SliderUtil.setValue(item.slider, snapped);
        item.value.setText(format(snapped, format));
    }

    private void switchToCustom() {
        if (VideoSetting.isEnabled() && VideoSetting.getPreset() == VideoEffectPreset.CUSTOM) return;
        VideoSetting.putCustomProfile(getCurrentProfile());
        VideoSetting.putPreset(VideoEffectPreset.CUSTOM);
        updatePresetCheck();
        updateControls();
    }

    private VideoEffectProfile getCurrentProfile() {
        VideoEffectProfile profile = VideoSetting.getProfile();
        float shadow = isMpv() ? profile.getShadowLift() : binding.shadow.slider.getValue();
        float temperature = isMpv() ? profile.getTemperature() : binding.temperature.slider.getValue();
        float sharpness = supportsSharpness() ? binding.sharpness.slider.getValue() : profile.getSharpness();
        return VideoEffectProfile.custom(binding.saturation.slider.getValue(), binding.contrast.slider.getValue(), binding.brightness.slider.getValue(), sharpness, shadow, binding.gamma.slider.getValue(), binding.hue.slider.getValue(), temperature);
    }

    private void updateControls() {
        updateSdrOutput();
        if (deinterlacePanel == null) updateExoDeinterlacing();
        else deinterlacePanel.update();
        if (isMpvMotionPending() || isMpvOutputPreparing()) return;
        boolean mpv = isMpv();
        boolean sharpnessSupported = supportsSharpness();
        effectsSupported = canSetVideoSetting();
        if (!effectsSupported) previewOriginal(false);
        effectsError = effectsSupported ? 0 : getUnsupportedText();
        boolean enabled = effectsSupported && VideoSetting.isEnabled();
        updateEffectActions();
        binding.temperature.getRoot().setVisibility(mpv ? View.GONE : View.VISIBLE);
        binding.sharpness.getRoot().setVisibility(sharpnessSupported ? View.VISIBLE : View.GONE);
        binding.shadow.getRoot().setVisibility(mpv ? View.GONE : View.VISIBLE);
        applyEnabled(binding.presetSection, effectsSupported);
        applyEnabled(binding.saturation.getRoot(), enabled);
        applyEnabled(binding.contrast.getRoot(), enabled);
        applyEnabled(binding.brightness.getRoot(), enabled);
        applyEnabled(binding.gamma.getRoot(), enabled);
        applyEnabled(binding.hue.getRoot(), enabled);
        applyEnabled(binding.temperature.getRoot(), enabled && !mpv);
        applyEnabled(binding.sharpness.getRoot(), enabled && sharpnessSupported);
        applyEnabled(binding.shadow.getRoot(), enabled && !mpv);
    }

    private void updateEffectActions() {
        boolean effectsTab = currentTab != TAB_ADVANCED;
        boolean visible = effectsError != 0 && effectsTab;
        applyEnabled(binding.compare, effectsSupported && VideoSetting.isEnabled() && effectsTab);
        binding.unsupported.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (visible) binding.unsupported.setText(effectsError);
    }

    private void apply() {
        if (isPlayerAvailable()) player.refreshVideoSetting();
    }

    private void syncControls() {
        updatePresetCheck();
        bindSliders();
        updateControls();
    }

    private void setVideoSetting(int preset) {
        if (!isPlayerAvailable()) VideoSetting.putPreset(preset);
        else player.setVideoSetting(preset);
    }

    private boolean canSetVideoSetting() {
        return isPlayerAvailable() && player.canSetVideoSetting();
    }

    private boolean isMpv() {
        return isPlayerAvailable() && player.getEngine() == PlayerSetting.ENGINE_MPV;
    }

    private boolean supportsSharpness() {
        return !isMpv() || player.supportsVideoSharpness();
    }

    private int getUnsupportedText() {
        int reason = isPlayerAvailable() ? player.getVideoSettingError() : 0;
        return reason == 0 ? R.string.error_video_effect_unsupported : reason;
    }

    private boolean isPlayerAvailable() {
        return !player.isReleased();
    }

    private void showTab(int index) {
        View[] roots = {binding.presetSection, binding.adjustSection, binding.advancedSection};
        MaterialButton[] tabs = getTabs();
        for (int i = 0; i < roots.length; i++) roots[i].setVisibility(index == i ? View.VISIBLE : View.GONE);
        currentTab = index;
        updateEffectActions();
        int focusId = tabs[index].getId();
        binding.reset.setNextFocusDownId(focusId);
        binding.compare.setNextFocusDownId(focusId);
    }

    private MaterialButton[] getTabs() {
        return new MaterialButton[]{binding.tabPreset, binding.tabAdjust, binding.tabAdvanced};
    }

    private void previewOriginal(boolean original) {
        if (previewOriginal == original) return;
        previewOriginal = original;
        binding.compare.setSelected(original);
        if (!isPlayerAvailable()) return;
        player.previewVideoSetting(original);
    }

    private int chipForPreset(int preset) {
        for (int[] item : PRESETS) if (item[0] == preset) return item[1];
        return View.NO_ID;
    }

    private int presetForChip(int chipId) {
        for (int[] item : PRESETS) if (item[1] == chipId) return item[0];
        return VideoEffectPreset.CUSTOM;
    }

    private int getAppliedPreset() {
        return VideoSetting.isEnabled() ? VideoSetting.getPreset() : VideoEffectPreset.OFF;
    }

    private String format(float value, String format) {
        return String.format(Locale.getDefault(), format, value);
    }
}
