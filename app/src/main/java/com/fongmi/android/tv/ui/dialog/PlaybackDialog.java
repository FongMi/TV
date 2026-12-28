package com.fongmi.android.tv.ui.dialog;

import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.activity.ComponentDialog;
import androidx.activity.OnBackPressedCallback;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.Observer;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.ui.activity.PlaybackActivity;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.sidesheet.SideSheetDialog;

import java.util.function.Supplier;

final class PlaybackDialog {

    private PlaybackDialog() {
    }

    static View addActionRow(ViewGroup parent, CharSequence label, View.OnClickListener listener) {
        View row = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_playback_action, parent, false);
        TextView text = row.findViewById(R.id.text);
        text.setText(label);
        row.setOnClickListener(listener);
        if (parent.getChildCount() > 0) {
            ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) row.getLayoutParams();
            params.topMargin = getActionSpacing(parent);
        }
        parent.addView(row);
        return row;
    }

    static int getActionSpacing(View view) {
        return view.getResources().getDimensionPixelSize(R.dimen.dialog_action_item_spacing);
    }

    static void markActionSelected(View row) {
        row.setSelected(true);
        if (Util.isLeanback()) return;
        TextView text = row instanceof TextView button ? button : row.findViewById(R.id.text);
        text.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_action_check, 0);
        text.setCompoundDrawableTintList(ColorStateList.valueOf(MaterialColors.getColor(text, androidx.appcompat.R.attr.colorPrimary)));
    }

    static void bindBackCallback(DialogFragment owner, OnBackPressedCallback callback) {
        if (owner.requireDialog() instanceof ComponentDialog dialog) dialog.getOnBackPressedDispatcher().addCallback(owner.getViewLifecycleOwner(), callback);
    }

    static void observe(Fragment fragment, Observer<PlayerManager> observer) {
        PlaybackActivity activity = (PlaybackActivity) fragment.requireActivity();
        View view = fragment.requireView();
        view.setVisibility(View.INVISIBLE);
        activity.getPlaybackPlayerState().observe(fragment.getViewLifecycleOwner(), player -> {
            view.setVisibility(player == null ? View.INVISIBLE : View.VISIBLE);
            observer.onChanged(player);
        });
    }

    static boolean isCurrentPlayer(Fragment fragment, PlayerManager player) {
        return player != null && fragment.isAdded() && ((PlaybackActivity) fragment.requireActivity()).getPlaybackPlayerState().getValue() == player;
    }

    static void showSetting(FragmentActivity activity, String tag, Supplier<DialogFragment> bottom, Supplier<DialogFragment> side) {
        FragmentManager manager = activity.getSupportFragmentManager();
        if (manager.isStateSaved() || manager.findFragmentByTag(tag) != null) return;
        DialogFragment dialog = usesSideSheet(activity) ? side.get() : bottom.get();
        dialog.showNow(manager, tag);
    }

    static boolean usesSideSheet(FragmentActivity activity) {
        return activity instanceof PlaybackActivity playback && playback.isPlaybackFullscreen() && ResUtil.isLand(activity) && !activity.isInPictureInPictureMode();
    }

    static boolean usesSubtitleSideSheet(FragmentActivity activity) {
        return usesSideSheet(activity) || Util.isLeanback() && ResUtil.isLand(activity) && !activity.isInPictureInPictureMode();
    }

    static void dismissInvalidSideSheet(DialogFragment fragment) {
        if (!(fragment.getDialog() instanceof SideSheetDialog sheet)) return;
        View view = fragment.getView();
        if (view != null) view.post(() -> dismissInvalidSideSheet(fragment, sheet, view));
    }

    private static void dismissInvalidSideSheet(DialogFragment fragment, SideSheetDialog sheet, View view) {
        if (!fragment.isAdded() || fragment.getDialog() != sheet || fragment.getView() != view) return;
        if (!usesSideSheet(fragment.requireActivity())) fragment.dismissAllowingStateLoss();
    }
}
