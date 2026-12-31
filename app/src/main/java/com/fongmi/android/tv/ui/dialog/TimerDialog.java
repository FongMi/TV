package com.fongmi.android.tv.ui.dialog;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.AdapterMpvScriptBinding;
import com.fongmi.android.tv.databinding.DialogTimerBinding;
import com.fongmi.android.tv.ui.activity.PlaybackActivity;
import com.fongmi.android.tv.ui.activity.VideoActivity;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.Timer;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.sidesheet.SideSheetDialog;

import java.util.Formatter;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.LongConsumer;

public final class TimerDialog extends PlaybackSheetDialog {

    private static final String TAG = "playback_timer";
    private final StringBuilder builder;
    private final Formatter formatter;
    private final LongConsumer tickListener = this::onTick;
    private DialogTimerBinding binding;
    private Timer timer;

    public TimerDialog() {
        builder = new StringBuilder();
        formatter = new Formatter(builder, Locale.getDefault());
    }

    public static void refresh(VideoActivity activity) {
        if (activity.getSupportFragmentManager().findFragmentByTag(TAG) instanceof TimerDialog dialog && dialog.binding != null) dialog.initView();
    }

    public static boolean show(PlaybackActivity activity) {
        FragmentManager manager = activity.getSupportFragmentManager();
        if (activity.getPlaybackTimer() == null || manager.isStateSaved() || manager.findFragmentByTag(TAG) != null) return false;
        new TimerDialog().showNow(manager, TAG);
        return true;
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        if (requireDialog() instanceof SideSheetDialog) return binding = DialogTimerBinding.bind(inflater.inflate(R.layout.dialog_timer_side, container, false));
        return binding = DialogTimerBinding.inflate(inflater, container, false);
    }

    @Override
    protected boolean usesSideSheet() {
        return PlaybackDialog.usesSideSheet(requireActivity());
    }

    @Override
    protected int getSideSheetWidth(View host) {
        return Math.min(super.getSideSheetWidth(host), ResUtil.dp2px(host.getContext(), 304));
    }

    @Override
    public void onStart() {
        super.onStart();
        bindTimer();
        focusTimerAction();
    }

    @Override
    public void onStop() {
        unbindTimer();
        super.onStop();
    }

    private void bindTimer() {
        Timer current = activity().getPlaybackTimer();
        if (timer != current) {
            unbindTimer();
            timer = current;
            if (timer != null) timer.setTickListener(tickListener);
        }
        initView();
    }

    private void unbindTimer() {
        if (timer != null) timer.clearTickListener(tickListener);
        timer = null;
    }

    @Override
    protected void initView() {
        VideoActivity video = activity() instanceof VideoActivity owner ? owner : null;
        boolean running = timer != null && timer.isRunning();
        boolean episodeEnd = video != null && video.isEpisodeEndTimerArmed();
        onTick(running ? timer.getTick() : 0);
        binding.list.setVisibility(timer != null && !running && !episodeEnd ? View.VISIBLE : View.GONE);
        binding.timer.getRoot().setVisibility(running || episodeEnd ? View.VISIBLE : View.GONE);
        binding.timer.tick.setVisibility(running ? View.VISIBLE : View.GONE);
        binding.timer.delay.setVisibility(running ? View.VISIBLE : View.GONE);
        binding.timer.episodeEndStatus.setVisibility(episodeEnd ? View.VISIBLE : View.GONE);
        binding.episodeEnd.setVisibility(video != null && video.canArmEpisodeEndTimer() ? View.VISIBLE : View.GONE);
        if (Util.isLeanback() && binding.getRoot().hasWindowFocus() && !binding.getRoot().hasFocus()) focusTimerAction();
    }

    private void focusTimerAction() {
        View target = binding.timer.reset;
        if (binding.list.getVisibility() == View.VISIBLE) target = binding.time1;
        else if (binding.timer.delay.getVisibility() == View.VISIBLE) target = binding.timer.delay;
        PlaybackDialogFocus.request(binding.getRoot(), target);
    }

    @Override
    protected void initEvent() {
        if (Util.isLeanback()) binding.list.setFocusable(false);
        activity().getPlaybackPlayerState().observe(getViewLifecycleOwner(), player -> bindTimer());
        binding.timer.delay.setOnClickListener(this::onDelay);
        binding.timer.reset.setOnClickListener(this::onReset);
        bindPreset(binding.time1, R.string.timer_5, 5);
        bindPreset(binding.time2, R.string.timer_15, 15);
        bindPreset(binding.time3, R.string.timer_30, 30);
        bindPreset(binding.time4, R.string.timer_60, 60);
        setChoiceLabel(binding.episodeEnd, R.string.timer_episode_end);
        binding.episodeEnd.setOnClickListener(this::onEpisodeEnd);
    }

    private void bindPreset(View choice, @StringRes int label, int minutes) {
        setChoiceLabel(choice, label);
        choice.setOnClickListener(view -> setTimer(minutes));
    }

    private void setChoiceLabel(View choice, @StringRes int label) {
        if (choice instanceof TextView text) text.setText(label);
        else AdapterMpvScriptBinding.bind(choice).text.setText(label);
    }

    private PlaybackActivity activity() {
        return (PlaybackActivity) requireActivity();
    }

    private void setTimer(int minutes) {
        if (timer == null) return;
        cancelEpisodeEndTimer();
        timer.set(TimeUnit.MINUTES.toMillis(minutes));
        dismiss();
    }

    private void onEpisodeEnd(View view) {
        if (activity() instanceof VideoActivity video) video.armEpisodeEndTimer();
        dismiss();
    }

    private void onDelay(View view) {
        if (timer != null) timer.delay();
    }

    private void onReset(View view) {
        cancelEpisodeEndTimer();
        if (timer != null) timer.reset();
        dismiss();
    }

    private void cancelEpisodeEndTimer() {
        if (activity() instanceof VideoActivity video) video.cancelEpisodeEndTimer();
    }

    private void onTick(long tick) {
        binding.timer.tick.setText(Util.format(builder, formatter, tick));
    }

    @Override
    public void onDestroyView() {
        unbindTimer();
        binding = null;
        super.onDestroyView();
    }
}
