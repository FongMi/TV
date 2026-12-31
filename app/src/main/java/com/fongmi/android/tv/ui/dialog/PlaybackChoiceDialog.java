package com.fongmi.android.tv.ui.dialog;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.databinding.DialogPlaybackChoicesBinding;

import java.util.function.IntConsumer;

public final class PlaybackChoiceDialog extends PlaybackSheetDialog {

    private static final String TAG = "playback-choices";

    private DialogPlaybackChoicesBinding binding;
    private CharSequence title;
    private CharSequence[] labels;
    private IntConsumer listener;

    static void show(View anchor, CharSequence title, CharSequence[] labels, IntConsumer listener) {
        Fragment owner = FragmentManager.findFragment(anchor);
        FragmentManager manager = owner.getChildFragmentManager();
        if (manager.isStateSaved() || manager.findFragmentByTag(TAG) != null) return;
        PlaybackChoiceDialog dialog = new PlaybackChoiceDialog();
        dialog.title = title;
        dialog.labels = labels;
        dialog.listener = listener;
        dialog.showNow(manager, TAG);
    }

    static boolean isOpen(Fragment owner) {
        return owner.getChildFragmentManager().findFragmentByTag(TAG) instanceof PlaybackChoiceDialog dialog && dialog.listener != null;
    }

    static void dismiss(Fragment owner) {
        if (owner.getChildFragmentManager().findFragmentByTag(TAG) instanceof PlaybackChoiceDialog dialog) {
            dialog.listener = null;
            dialog.dismissAllowingStateLoss();
        }
    }

    @Override
    protected boolean hasDialogContent() {
        return listener != null;
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogPlaybackChoicesBinding.inflate(inflater, container, false);
    }

    @Override
    protected boolean usesSideSheet() {
        return PlaybackDialog.usesSideSheet(requireActivity());
    }

    @Override
    protected int getSideSheetWidth(View host) {
        return ListSheetWidth.get(host, binding.choices);
    }

    @Override
    protected void initView() {
        binding.title.setText(title);
        for (int i = 0; i < labels.length; i++) addChoice(i);
        PlaybackDialogFocus.request(binding.getRoot(), binding.choices.getChildAt(0));
    }

    private void addChoice(int index) {
        PlaybackDialog.addActionRow(binding.choices, labels[index], view -> select(index));
    }

    private void select(int index) {
        IntConsumer callback = listener;
        if (callback == null) return;
        listener = null;
        dismiss();
        callback.accept(index);
    }

    @Override
    public void onDestroyView() {
        binding = null;
        if (!isRebuildingSheet()) {
            listener = null;
            Fragment owner = getParentFragment();
            if (owner instanceof BaseBottomSheetDialog bottomSheet) bottomSheet.refreshSheetAppearance();
            else if (owner instanceof BaseSideSheetDialog sideSheet) sideSheet.refreshSheetAppearance();
        }
        super.onDestroyView();
    }
}
