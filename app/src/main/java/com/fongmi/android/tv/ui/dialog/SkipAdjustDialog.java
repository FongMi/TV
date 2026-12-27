package com.fongmi.android.tv.ui.dialog;

import android.app.Dialog;
import android.content.DialogInterface;
import android.content.res.Configuration;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.databinding.DialogSkipAdjustBinding;
import com.fongmi.android.tv.playback.PlaybackAction;
import com.fongmi.android.tv.playback.vod.VodPlaybackController;
import com.fongmi.android.tv.playback.vod.VodSkipEditor;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.sidesheet.SideSheetDialog;

import java.util.function.LongConsumer;

public final class SkipAdjustDialog extends BaseBottomSheetDialog {

    private static final String TAG = "vod_skip_adjust";
    private static final int COMPACT_WIDTH_DP = 368;
    private static final int MIN_SIDE_WIDTH_DP = 280;

    private final DialogHostLayout sheetLayout = new DialogHostLayout(this::applySheetWidth);
    private final Runnable previewClock = this::updatePreview;
    private DialogSkipAdjustBinding binding;
    private VodPlaybackController controller;
    private VodSkipEditor editor;
    private LongConsumer save;

    public static boolean show(FragmentActivity activity, VodPlaybackController controller, @Nullable PlayerManager player, boolean opening, TextView message, LongConsumer save) {
        FragmentManager manager = activity.getSupportFragmentManager();
        if (activity.isFinishing() || manager.isStateSaved() || manager.findFragmentByTag(TAG) != null) return false;
        VodSkipEditor editor = player == null ? null : controller.beginSkipEdit(player, opening);
        if (editor == null) {
            PlaybackAction.showHint(message, activity.getText(R.string.play_skip_adjust_unavailable));
            return false;
        }
        create(controller, editor, value -> {
            save.accept(value);
            showSavedHint(activity, message, editor.isOpening(), value);
        }).showNow(manager, TAG);
        return true;
    }

    public static void cancel(FragmentActivity activity) {
        if (activity.getSupportFragmentManager().findFragmentByTag(TAG) instanceof SkipAdjustDialog dialog) {
            dialog.finish(null);
            dialog.dismissAllowingStateLoss();
        }
    }

    private static SkipAdjustDialog create(VodPlaybackController controller, VodSkipEditor editor, LongConsumer save) {
        SkipAdjustDialog dialog = new SkipAdjustDialog();
        dialog.controller = controller;
        dialog.editor = editor;
        dialog.save = save;
        return dialog;
    }

    private static void showSavedHint(FragmentActivity activity, TextView message, boolean opening, long value) {
        String label = activity.getString(opening ? R.string.play_op : R.string.play_ed);
        String text = value == History.AUTO_SKIP ? activity.getString(R.string.danmaku_reset) : Util.timeMs(value);
        PlaybackAction.showHint(message, activity.getString(R.string.control_action_value_hint, label, text));
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        Dialog dialog = super.onCreateDialog(savedInstanceState);
        Window window = dialog.getWindow();
        if (window != null) window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        return dialog;
    }

    @Override
    public void onStart() {
        super.onStart();
        if (requireDialog() instanceof BottomSheetDialog) sheetLayout.start(requireActivity());
    }

    @Override
    public void onStop() {
        sheetLayout.stop();
        super.onStop();
    }

    private void applySheetWidth(View host) {
        View sheet = requireDialog().findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (sheet == null) return;
        boolean compact = Util.isLeanback() || ResUtil.isLand(host.getContext());
        int compactWidth = Math.max(COMPACT_WIDTH_DP, getMinimumWidthDp());
        int width = compact ? Math.min(host.getWidth(), ResUtil.dp2px(host.getContext(), compactWidth)) : ViewGroup.LayoutParams.MATCH_PARENT;
        ViewGroup.LayoutParams params = sheet.getLayoutParams();
        if (params.width == width) return;
        params.width = width;
        sheet.setLayoutParams(params);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogSkipAdjustBinding.inflate(inflater, container, false);
    }

    @Override
    protected boolean allowsSheetDragging() {
        return Util.isMobile();
    }

    @Override
    protected boolean usesSideSheet() {
        if (!Util.isMobile() || !PlaybackDialog.usesSideSheet(requireActivity())) return false;
        int width = Math.min(BaseSideSheetDialog.MAX_WIDTH_DP, getResources().getConfiguration().screenWidthDp / 2);
        return width >= getMinimumWidthDp();
    }

    private int getMinimumWidthDp() {
        return Math.round(MIN_SIDE_WIDTH_DP * Math.max(1f, getResources().getConfiguration().fontScale));
    }

    @Override
    protected void initView() {
        if (editor == null) {
            dismissAllowingStateLoss();
            return;
        }
        binding.title.setText(editor.isOpening() ? R.string.play_op_adjust : R.string.play_ed_adjust);
        updatePreview();
        PlaybackDialogFocus.request(binding.getRoot(), binding.backOne);
    }

    @Override
    protected void initEvent() {
        if (editor == null) return;
        binding.backFive.setOnClickListener(view -> adjust(-5_000));
        binding.backOne.setOnClickListener(view -> adjust(-1_000));
        binding.forwardOne.setOnClickListener(view -> adjust(1_000));
        binding.forwardFive.setOnClickListener(view -> adjust(5_000));
        binding.preview.setOnClickListener(this::onPreview);
        binding.cancel.setOnClickListener(view -> dismiss());
        binding.save.setOnClickListener(this::onSave);
        binding.reset.setOnClickListener(this::onReset);
        requireDialog().setOnKeyListener((dialog, key, event) -> onEscape(key, event));
        if (Util.isLeanback()) {
            binding.backFive.setOnFocusChangeListener(this::rememberPreviewFocus);
            binding.backOne.setOnFocusChangeListener(this::rememberPreviewFocus);
        }
    }

    private void rememberPreviewFocus(View view, boolean focused) {
        if (focused) binding.preview.setNextFocusUpId(view.getId());
    }

    private boolean onEscape(int key, KeyEvent event) {
        if (key != KeyEvent.KEYCODE_ESCAPE || !event.hasNoModifiers()) return false;
        if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) dismiss();
        return true;
    }

    private void adjust(long delta) {
        editor.adjust(delta);
        updatePosition();
    }

    private void updatePosition() {
        String time = Util.timeMs(editor.getPosition());
        if (!TextUtils.equals(binding.position.getText(), time)) binding.position.setText(time);
    }

    private void onPreview(View view) {
        editor.preview();
        binding.getRoot().removeCallbacks(previewClock);
        updatePreview();
    }

    private void updatePreview() {
        if (editor == null) return;
        updatePosition();
        boolean previewing = editor.isPreviewing();
        CharSequence label = getText(previewing ? R.string.pause : R.string.play_skip_preview);
        if (!TextUtils.equals(binding.preview.getText(), label)) {
            binding.preview.setText(label);
            if (binding.preview.getIcon() != null) binding.preview.setIconResource(previewing ? R.drawable.ic_control_pause : R.drawable.ic_control_play);
        }
        if (previewing) binding.getRoot().postDelayed(previewClock, 200);
    }

    private void onSave(View view) {
        finish(save);
        dismiss();
    }

    private void onReset(View view) {
        VodSkipEditor session = takeEditor();
        if (session != null) controller.resetSkipEdit(session, save);
        dismiss();
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration config) {
        super.onConfigurationChanged(config);
        sheetLayout.update();
        if (binding != null) binding.getRoot().post(this::adaptSheet);
    }

    private void adaptSheet() {
        if (!isAdded() || binding == null || editor == null || (requireDialog() instanceof SideSheetDialog) == usesSideSheet()) return;
        FragmentManager manager = getParentFragmentManager();
        if (manager.isStateSaved()) return;
        SkipAdjustDialog dialog = create(controller, takeEditor(), save);
        dismissNow();
        dialog.showNow(manager, TAG);
    }

    @Override
    public void onDismiss(@NonNull DialogInterface dialog) {
        finish(null);
        super.onDismiss(dialog);
    }

    @Override
    public void onDestroyView() {
        finish(null);
        if (binding != null) binding.getRoot().removeCallbacks(previewClock);
        binding = null;
        super.onDestroyView();
    }

    private void finish(@Nullable LongConsumer save) {
        VodSkipEditor session = takeEditor();
        if (session != null) controller.finishSkipEdit(session, save);
    }

    @Nullable
    private VodSkipEditor takeEditor() {
        VodSkipEditor session = editor;
        editor = null;
        return session;
    }
}
