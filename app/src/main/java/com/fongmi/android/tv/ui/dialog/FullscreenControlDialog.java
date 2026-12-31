package com.fongmi.android.tv.ui.dialog;

import android.content.Context;
import android.content.ContextWrapper;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.databinding.DialogFullscreenControlsBinding;
import com.fongmi.android.tv.ui.adapter.FullscreenControlAdapter;
import com.fongmi.android.tv.ui.custom.DialogRowLayoutManager;
import com.fongmi.android.tv.ui.custom.FullscreenControlsView;
import com.fongmi.android.tv.utils.KeyUtil;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.Util;

public final class FullscreenControlDialog extends PlaybackSheetDialog {

    private static final String TAG = "fullscreen_controls";
    private static final String CONTROLS = "controls";
    private DialogFullscreenControlsBinding binding;
    private FullscreenControlAdapter editor;
    private int confirmKey;

    public static void show(FullscreenControlsView controls) {
        Context context = controls.getContext();
        while (context instanceof ContextWrapper wrapper && !(context instanceof FragmentActivity)) context = wrapper.getBaseContext();
        if (!(context instanceof FragmentActivity activity)) return;
        FragmentManager manager = activity.getSupportFragmentManager();
        if (manager.isStateSaved() || manager.findFragmentByTag(TAG) != null) return;
        Bundle args = new Bundle();
        args.putInt(CONTROLS, controls.getId());
        FullscreenControlDialog dialog = new FullscreenControlDialog();
        dialog.setArguments(args);
        dialog.showNow(manager, TAG);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogFullscreenControlsBinding.inflate(inflater, container, false);
    }

    @Override
    protected boolean usesSideSheet() {
        return PlaybackDialog.usesSideSheet(requireActivity());
    }

    @Override
    protected boolean allowsSheetDragging() {
        return false;
    }

    @Override
    protected int getSideSheetWidth(View host) {
        return Math.min(super.getSideSheetWidth(host), ResUtil.dp2px(host.getContext(), 360));
    }

    @Override
    protected boolean limitsHeightToHalf() {
        return true;
    }

    @Override
    protected void initView() {
        FullscreenControlsView controls = requireActivity().findViewById(requireArguments().getInt(CONTROLS));
        if (controls == null) {
            dismiss();
            return;
        }
        if (Util.isLeanback()) binding.editor.shortcuts.setLayoutManager(new DialogRowLayoutManager(requireContext(), binding.restore));
        editor = new FullscreenControlAdapter(binding.editor, controls);
        if (Util.isLeanback()) bindRemoteSorting();
        binding.restore.setOnClickListener(this::onRestore);
    }

    private void bindRemoteSorting() {
        binding.editor.shortcuts.setItemAnimator(null);
        editor.setSortListener(this::setBackCallbackEnabled);
        requireDialog().setOnKeyListener((dialog, key, event) -> onSortKey(event));
    }

    private boolean onSortKey(KeyEvent event) {
        int key = event.getKeyCode();
        if (confirmKey != 0 && confirmKey == key) {
            if (KeyUtil.isActionUp(event)) confirmKey = 0;
            return true;
        }
        if (editor == null || !editor.isSorting() || !event.hasNoModifiers()) return false;
        return switch (key) {
            case KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (KeyUtil.isActionDown(event)) editor.moveSelection(key == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1);
                yield true;
            }
            case KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> true;
            default -> confirmSorting(event);
        };
    }

    private boolean confirmSorting(KeyEvent event) {
        if (!KeyUtil.isEnterKey(event) && event.getKeyCode() != KeyEvent.KEYCODE_BUTTON_A) return false;
        if (KeyUtil.isActionDown(event) && event.getRepeatCount() == 0) {
            confirmKey = event.getKeyCode();
            editor.finishSorting(true);
        }
        return true;
    }

    private void cancelSorting() {
        confirmKey = 0;
        if (editor != null) editor.finishSorting(false);
    }

    private void onRestore(View view) {
        editor.reset();
    }

    @Override
    protected void onBackInvoked() {
        cancelSorting();
    }

    @Override
    public void onStop() {
        cancelSorting();
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        if (editor != null) editor.release();
        editor = null;
        binding = null;
        super.onDestroyView();
    }
}
