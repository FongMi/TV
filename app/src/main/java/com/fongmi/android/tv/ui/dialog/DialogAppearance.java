package com.fongmi.android.tv.ui.dialog;

import android.app.Dialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

import androidx.core.os.HandlerCompat;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentManager;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.ui.activity.PlaybackActivity;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.sidesheet.SideSheetDialog;

final class DialogAppearance {

    private static final Handler MAIN_THREAD = HandlerCompat.createAsync(Looper.getMainLooper());

    private final DialogFragment owner;
    private final Runnable refresh = this::refresh;
    private int nightMode;
    private boolean tracksNightMode;
    private boolean rebuilding;

    DialogAppearance(DialogFragment owner) {
        this.owner = owner;
    }

    void captureNightMode(boolean followTheme) {
        tracksNightMode = Util.isMobile() && owner.getActivity() instanceof BaseActivity activity && (!(activity instanceof PlaybackActivity) || followTheme);
        nightMode = getNightMode();
    }

    private boolean changesPresentation() {
        return owner instanceof BaseBottomSheetDialog sheet && sheet.updatesSheetPresentation();
    }

    void schedule() {
        if (!tracksNightMode && !changesPresentation()) return;
        cancel();
        MAIN_THREAD.post(refresh);
    }

    void cancel() {
        MAIN_THREAD.removeCallbacks(refresh);
    }

    boolean isRebuilding() {
        return rebuilding;
    }

    private int getNightMode() {
        return tracksNightMode ? ResUtil.getNightMode(owner.requireContext()) : 0;
    }

    private void refresh() {
        Dialog dialog = owner.getDialog();
        if (!owner.isResumed() || dialog == null || !dialog.isShowing()) return;
        boolean presentationChanged = owner instanceof BaseBottomSheetDialog sheet && sheet.updatesSheetPresentation() && (dialog instanceof SideSheetDialog) != sheet.usesSideSheet();
        if (!presentationChanged && nightMode == getNightMode()) return;
        FragmentManager manager = owner.getParentFragmentManager();
        if (manager.isStateSaved() || manager.isDestroyed() || PlaybackChoiceDialog.isOpen(owner)) return;
        if (!(owner.getActivity() instanceof PlaybackActivity) && owner instanceof BaseBottomSheetDialog sheet && !sheet.canAdaptSheet()) return;
        rebuild(manager, dialog);
    }

    private void rebuild(FragmentManager manager, Dialog dialog) {
        Bundle state = owner instanceof BaseAlertDialog ? dialog.onSaveInstanceState() : null;
        int tab = selectedTab();
        rebuilding = true;
        try {
            manager.beginTransaction().detach(owner).commitNow();
            manager.beginTransaction().attach(owner).commitNow();
            if (state != null) owner.requireDialog().onRestoreInstanceState(state);
            restoreTab(tab);
        } finally {
            rebuilding = false;
        }
    }

    private int selectedTab() {
        View view = owner.getView();
        return view != null && view.findViewById(R.id.tabGroup) instanceof MaterialButtonToggleGroup group ? group.getCheckedButtonId() : View.NO_ID;
    }

    private void restoreTab(int selected) {
        View view = owner.getView();
        if (view == null || selected == View.NO_ID) return;
        View tab = view.findViewById(selected);
        if (tab != null && tab.isEnabled() && tab.getVisibility() == View.VISIBLE && tab.getParent() instanceof MaterialButtonToggleGroup group) group.check(selected);
    }
}
