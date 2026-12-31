package com.fongmi.android.tv.ui.dialog;

import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Parse;
import com.fongmi.android.tv.databinding.DialogControlBinding;
import com.fongmi.android.tv.setting.FullscreenControlLayout.Entry;
import com.fongmi.android.tv.ui.activity.PlaybackActivity;
import com.fongmi.android.tv.ui.activity.VideoActivity;
import com.fongmi.android.tv.ui.adapter.ParseAdapter;
import com.fongmi.android.tv.ui.custom.FullscreenControlsView;
import com.fongmi.android.tv.ui.custom.FullscreenControlsView.Action;
import com.fongmi.android.tv.ui.custom.PlaybackControlView;
import com.fongmi.android.tv.ui.custom.SpaceItemDecoration;
import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.List;

public final class ControlDialog extends PlaybackSheetDialog implements ParseAdapter.OnClickListener {

    private static final String TAG = "vod_controls";
    private final List<Option> options = new ArrayList<>();
    private final List<MaterialButton> shortcuts = new ArrayList<>();
    private DialogControlBinding binding;
    private FullscreenControlsView controls;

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
        return PlaybackDialog.usesSideSheet(requireActivity());
    }

    @Override
    protected boolean updatesSheetPresentation() {
        return true;
    }

    @Override
    protected boolean limitsHeightToHalf() {
        return true;
    }

    @Override
    protected void initView() {
        controls = activity().getFullscreenControls();
        bindOptions();
        activity().getPlaybackPlayerState().observe(getViewLifecycleOwner(), player -> updateOptions());
    }

    @Override
    protected void initEvent() {
        binding.controlBar.setOnClickListener(this::onControlBar);
    }

    @Override
    public void onDestroyView() {
        controls = null;
        options.clear();
        shortcuts.clear();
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
        addOptions(binding.playbackOptions, Action.SCALE, Action.SPEED);
        addOptions(binding.contentOptions, Action.TEXT, Action.AUDIO, Action.VIDEO);
        if (activity() instanceof VideoActivity) bindVodOptions();
        else bindLiveOptions();
        addOptions(binding.toolOptions, Action.TIMER);
    }

    private void bindVodOptions() {
        addOptions(binding.playbackOptions, Action.OPENING, Action.ENDING, Action.REPLAY, Action.REPEAT);
        if (usesSideSheet()) addOption(binding.playbackOptions, Action.EPISODES);
        bindVodSourceOptions();
    }

    private void bindLiveOptions() {
        addOptions(binding.sourceOptions, Action.CONFIG, Action.HOME, Action.LINE);
        addOptions(binding.toolOptions, Action.INVERT, Action.ACROSS, Action.CHANGE);
    }

    private void bindVodSourceOptions() {
        addOptions(binding.sourceOptions, Action.SWITCH_SOURCE, Action.RESET);
        bindParse();
        binding.parseOptions.bringToFront();
    }

    private void bindParse() {
        binding.parse.setHasFixedSize(true);
        binding.parse.setItemAnimator(null);
        binding.parse.addItemDecoration(new SpaceItemDecoration(binding.parse, R.dimen.dialog_parse_list_spacing));
        binding.parse.setAdapter(new ParseAdapter(this));
    }

    private void addOptions(ViewGroup group, Action... actions) {
        for (Action action : actions) addOption(group, action);
    }

    private void addOption(ViewGroup group, Action action) {
        MaterialButton button = createOption(group);
        View target = controls.getButton(action);
        button.setCheckable(action.isToggle() || action == Action.TIMER);
        button.setOnClickListener(view -> onOptionClick(action, target));
        button.setOnLongClickListener(view -> target.isLongClickable() && onOptionLongClick(target));
        options.add(new Option(action, target, button));
    }

    private MaterialButton createOption(ViewGroup group) {
        MaterialButton button = (MaterialButton) getLayoutInflater().inflate(R.layout.item_control_option, group, false);
        group.addView(button);
        return button;
    }

    private void onOptionClick(Action action, View target) {
        if (target.getVisibility() != View.VISIBLE) return;
        switch (action) {
            case SCALE -> performOptionClick(target);
            case OPENING, ENDING -> {
                VideoActivity video = (VideoActivity) activity();
                dismissAndRun(() -> video.showSkipAdjustment(action == Action.OPENING));
            }
            case REPEAT, LINE, INVERT, ACROSS, CHANGE -> {
                if (action == Action.LINE && LivePlaybackListDialog.canShowLines(activity())) {
                    dismissAndRun(() -> performOptionClick(target));
                } else {
                    performOptionClick(target);
                    updateOptions();
                }
            }
            default -> dismissAndRun(() -> performOptionClick(target));
        }
    }

    private void performOptionClick(View target) {
        ((PlaybackControlView) target).performOptionClick();
    }

    private boolean onOptionLongClick(View target) {
        if (target.getVisibility() != View.VISIBLE) return false;
        target.performLongClick();
        updateOptions();
        return true;
    }

    private void updateOptions() {
        for (Option option : options) updateOption(option);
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
        if (button.isCheckable()) button.setChecked(target.isSelected());
        button.setText(getOptionText(action, target));
        button.setLongClickable(target.isLongClickable());
    }

    private CharSequence getOptionText(Action action, View target) {
        return switch (action) {
            case HOME, LINE -> {
                CharSequence text = ((TextView) target).getText();
                yield TextUtils.isEmpty(text) ? getText(action.label) : text;
            }
            default -> getText(action.label);
        };
    }

    private void updateGroup(View title, ViewGroup group) {
        boolean visible = false;
        for (int i = 0; i < group.getChildCount(); i++) visible |= group.getChildAt(i).getVisibility() == View.VISIBLE;
        title.setVisibility(visible ? View.VISIBLE : View.GONE);
        group.setVisibility(title.getVisibility());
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
