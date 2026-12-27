package com.fongmi.android.tv.ui.dialog;

import android.content.res.Configuration;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Parse;
import com.fongmi.android.tv.databinding.DialogControlBinding;
import com.fongmi.android.tv.setting.FullscreenControlLayout.Entry;
import com.fongmi.android.tv.ui.activity.PlaybackActivity;
import com.fongmi.android.tv.ui.activity.VideoActivity;
import com.fongmi.android.tv.ui.adapter.ParseAdapter;
import com.fongmi.android.tv.ui.custom.FullscreenControlsView;
import com.fongmi.android.tv.ui.custom.FullscreenControlsView.Action;
import com.fongmi.android.tv.ui.custom.PlaybackButtonsView;
import com.fongmi.android.tv.ui.custom.PlaybackControlView;
import com.fongmi.android.tv.ui.custom.SpaceItemDecoration;
import com.fongmi.android.tv.utils.Timer;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.sidesheet.SideSheetDialog;

import java.util.ArrayList;
import java.util.List;

public final class ControlDialog extends BaseBottomSheetDialog implements ParseAdapter.OnClickListener {

    private static final String TAG = "vod_controls";
    private final List<Option> options = new ArrayList<>();
    private final List<MaterialButton> shortcuts = new ArrayList<>();
    private DialogControlBinding binding;
    private FullscreenControlsView controls;
    private MaterialButton timer;

    public static void show(PlaybackActivity activity) {
        FragmentManager manager = activity.getSupportFragmentManager();
        if (!manager.isStateSaved() && manager.findFragmentByTag(TAG) == null) new ControlDialog().showNow(manager, TAG);
    }

    public static void refresh(PlaybackActivity activity) {
        if (activity.getSupportFragmentManager().findFragmentByTag(TAG) instanceof ControlDialog dialog && dialog.binding != null) dialog.updateOptions();
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogControlBinding.inflate(inflater, container, false);
    }

    @Override
    protected boolean usesSideSheet() {
        return Util.isFullscreenLand(requireActivity());
    }

    private boolean isSideSheet() {
        return requireDialog() instanceof SideSheetDialog;
    }

    @Override
    protected boolean limitsHeightToHalf() {
        return true;
    }

    @Override
    protected void initView() {
        controls = activity().getFullscreenControls();
        if (isSideSheet()) binding.controlBar.setVisibility(View.VISIBLE);
        bindOptions();
        controls.setShortcutsListener(this::updateShortcuts);
        updateShortcuts();
        activity().getPlaybackPlayerState().observe(getViewLifecycleOwner(), player -> updateOptions());
    }

    @Override
    protected void initEvent() {
        binding.controlBar.setOnClickListener(this::onControlBar);
    }

    @Override
    public void onResume() {
        super.onResume();
        App.post(this::adaptSheet);
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration config) {
        super.onConfigurationChanged(config);
        App.post(this::adaptSheet);
    }

    private void adaptSheet() {
        if (binding == null || !isAdded() || isSideSheet() == usesSideSheet()) return;
        FragmentManager manager = getParentFragmentManager();
        if (manager.isStateSaved()) return;
        dismissNow();
        new ControlDialog().showNow(manager, TAG);
    }

    @Override
    public void onDestroyView() {
        controls.setShortcutsListener(null);
        controls = null;
        options.clear();
        shortcuts.clear();
        timer = null;
        binding = null;
        super.onDestroyView();
    }

    private PlaybackActivity activity() {
        return (PlaybackActivity) requireActivity();
    }

    private void onControlBar(View view) {
        FullscreenControlsView target = controls;
        dismissAndRun(() -> FullscreenControlDialog.show(target));
    }

    private void bindOptions() {
        addOptions(binding.playbackOptions, Action.PLAYER, Action.DECODER, Action.SCALE, Action.SPEED);
        addOptions(binding.contentOptions, Action.TEXT, Action.AUDIO, Action.VIDEO);
        if (activity() instanceof VideoActivity video) bindVodOptions(video);
        else bindLiveOptions();
        addOption(binding.toolOptions, Action.COMMANDS);
    }

    private void bindVodOptions(VideoActivity video) {
        addOptions(binding.playbackOptions, Action.OPENING, Action.ENDING, Action.REPLAY, Action.REPEAT);
        if (isSideSheet()) addOption(binding.playbackOptions, Action.EPISODES);
        bindVodSourceOptions(video);
        addOptions(binding.contentOptions, Action.DANMAKU, Action.EDITION, Action.CHAPTER, Action.DISC_MENU);
        timer = addOption(binding.toolOptions, R.string.play_timer, this::onTimer);
        timer.setCheckable(true);
    }

    private void bindLiveOptions() {
        addOptions(binding.sourceOptions, Action.HOME, Action.LINE);
        addOptions(binding.toolOptions, Action.CONFIG, Action.INVERT, Action.ACROSS, Action.CHANGE);
    }

    private void bindVodSourceOptions(VideoActivity video) {
        addOption(binding.sourceOptions, R.string.play_change, () -> dismissAndRun(video::switchSource));
        addOption(binding.sourceOptions, Action.RESET);
        bindParse();
        binding.parseOptions.bringToFront();
    }

    private void bindParse() {
        binding.parse.setHasFixedSize(true);
        binding.parse.setItemAnimator(null);
        binding.parse.addItemDecoration(new SpaceItemDecoration(8));
        binding.parse.setAdapter(new ParseAdapter(this));
    }

    private void addOptions(ViewGroup group, Action... actions) {
        for (Action action : actions) addOption(group, action);
    }

    private void addOption(ViewGroup group, Action action) {
        MaterialButton button = createOption(group);
        View target = controls.getButton(action);
        button.setCheckable(action.isToggle());
        button.setOnClickListener(view -> onOptionClick(action, target));
        button.setOnLongClickListener(view -> target.isLongClickable() && onOptionLongClick(action, target));
        options.add(new Option(action, target, button));
    }

    private MaterialButton addOption(ViewGroup group, int label, Runnable click) {
        MaterialButton button = createOption(group);
        button.setText(label);
        button.setOnClickListener(view -> click.run());
        return button;
    }

    private MaterialButton createOption(ViewGroup group) {
        MaterialButton button = (MaterialButton) getLayoutInflater().inflate(R.layout.item_control_option, group, false);
        group.addView(button);
        return button;
    }

    private void updateShortcuts() {
        for (MaterialButton shortcut : shortcuts) binding.toolOptions.removeView(shortcut);
        shortcuts.clear();
        for (Entry entry : controls.getDefaultShortcutEntries()) if (entry.visible()) addShortcut(entry);
        updateOptions();
    }

    private void addShortcut(Entry entry) {
        PlaybackControlView target = controls.findViewById(entry.viewId());
        if (target.getVisibility() != View.VISIBLE) return;
        MaterialButton button = createOption(binding.toolOptions);
        button.setText(entry.label());
        button.setAlpha(target.getAlpha());
        button.setContentDescription(target.getContentDescription());
        button.setOnClickListener(view -> dismissAndRun(target::performOptionClick));
        button.setOnLongClickListener(view -> {
            dismissAndRun(target::performLongClick);
            return true;
        });
        shortcuts.add(button);
    }

    private void onOptionClick(Action action, View target) {
        if (target.getVisibility() != View.VISIBLE) return;
        switch (action) {
            case SCALE -> {
                if (isSideSheet()) dismissAndRun(() -> performOptionClick(target));
                else performOptionClick(target);
            }
            case OPENING, ENDING -> {
                VideoActivity video = (VideoActivity) activity();
                dismissAndRun(() -> video.showSkipAdjustment(action == Action.OPENING));
            }
            case REPEAT, LINE, INVERT, ACROSS, CHANGE -> {
                performOptionClick(target);
                updateOptions();
            }
            case COMMANDS -> dismissAndRun(((PlaybackButtonsView) target)::showManager);
            default -> dismissAndRun(() -> performOptionClick(target));
        }
    }

    private void performOptionClick(View target) {
        ((PlaybackControlView) target).performOptionClick();
    }

    private boolean onOptionLongClick(Action action, View target) {
        if (target.getVisibility() != View.VISIBLE) return false;
        if (action == Action.DISC_MENU) {
            dismissAndRun(target::performLongClick);
        } else {
            target.performLongClick();
            updateOptions();
        }
        return true;
    }

    private void updateOptions() {
        for (Option option : options) updateOption(option);
        if (timer != null) timer.setChecked(Timer.get().isRunning(activity().getPlaybackControlId()));
        if (activity() instanceof VideoActivity) binding.parseOptions.setVisibility(controls.getButton(Action.PARSE).getVisibility() == View.VISIBLE ? View.VISIBLE : View.GONE);
        updateGroup(binding.playbackTitle, binding.playbackOptions);
        updateGroup(binding.contentTitle, binding.contentOptions);
        updateGroup(binding.sourceTitle, binding.sourceOptions);
        updateGroup(binding.toolTitle, binding.toolOptions);
    }

    private void updateOption(Option option) {
        MaterialButton button = option.button();
        Action action = option.action();
        View target = option.target();
        button.setVisibility(target.getVisibility() == View.VISIBLE ? View.VISIBLE : View.GONE);
        if (action.isToggle()) button.setChecked(target.isSelected());
        button.setText(getOptionText(action, target));
        button.setLongClickable(target.isLongClickable());
    }

    private CharSequence getOptionText(Action action, View target) {
        return switch (action) {
            case PLAYER -> ((TextView) target).getText();
            case HOME, LINE -> {
                CharSequence text = ((TextView) target).getText();
                yield TextUtils.isEmpty(text) ? getText(action.label) : text;
            }
            case COMMANDS -> getText(((PlaybackButtonsView) target).getManagerTitle());
            default -> getText(action.label);
        };
    }

    private void updateGroup(View title, ViewGroup group) {
        boolean visible = false;
        for (int i = 0; i < group.getChildCount(); i++) visible |= group.getChildAt(i).getVisibility() == View.VISIBLE;
        title.setVisibility(visible ? View.VISIBLE : View.GONE);
        group.setVisibility(title.getVisibility());
    }

    private void onTimer() {
        PlaybackActivity activity = activity();
        dismissAndRun(() -> TimerDialog.create().show(activity));
    }

    private void dismissAndRun(Runnable action) {
        PlaybackActivity activity = activity();
        if (activity.isFinishing() || activity.getSupportFragmentManager().isStateSaved()) return;
        dismiss();
        action.run();
    }

    @Override
    public void onItemClick(Parse item) {
        if (!(activity() instanceof VideoActivity video)) return;
        video.onParse(item);
        binding.parse.getAdapter().notifyItemRangeChanged(0, binding.parse.getAdapter().getItemCount());
    }

    private record Option(Action action, View target, MaterialButton button) {
    }
}
