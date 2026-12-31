package com.fongmi.android.tv.ui.dialog;

import android.app.Dialog;
import android.content.res.Configuration;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.utils.ResUtil;
import com.google.android.material.sidesheet.SideSheetDialog;

abstract class SettingsSheet extends BaseBottomSheetDialog {

    private final FragmentManager.FragmentLifecycleCallbacks childLifecycle = new FragmentManager.FragmentLifecycleCallbacks() {
        @Override
        public void onFragmentDetached(@NonNull FragmentManager manager, @NonNull Fragment fragment) {
            updatePresentation();
        }
    };

    @Override
    protected boolean usesSideSheet() {
        Configuration config = getResources().getConfiguration();
        int minWidth = getResources().getDimensionPixelSize(R.dimen.list_sheet_min_width);
        return config.orientation == Configuration.ORIENTATION_LANDSCAPE && !requireActivity().isInPictureInPictureMode() && ResUtil.dp2px(requireContext(), config.screenWidthDp) >= minWidth * 3;
    }

    @Override
    public void onStart() {
        super.onStart();
        getChildFragmentManager().registerFragmentLifecycleCallbacks(childLifecycle, false);
    }

    @Override
    public void onResume() {
        super.onResume();
        updatePresentation();
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration config) {
        super.onConfigurationChanged(config);
        updatePresentation();
    }

    @Override
    public void onStop() {
        getChildFragmentManager().unregisterFragmentLifecycleCallbacks(childLifecycle);
        super.onStop();
    }

    protected boolean canAdaptSheet() {
        return getChildFragmentManager().getFragments().isEmpty();
    }

    protected final void updatePresentation() {
        View view = getView();
        if (view != null) view.post(this::adaptSheet);
    }

    private void adaptSheet() {
        Dialog dialog = getDialog();
        if (!isAdded() || !isResumed() || getView() == null || dialog == null || !dialog.isShowing()) return;
        if ((dialog instanceof SideSheetDialog) == usesSideSheet() || !canAdaptSheet()) return;
        FragmentManager manager = getParentFragmentManager();
        if (manager.isStateSaved()) return;
        SettingsSheet next = (SettingsSheet) manager.getFragmentFactory().instantiate(requireActivity().getClassLoader(), getClass().getName());
        next.setArguments(getArguments());
        next.setInitialSavedState(manager.saveFragmentInstanceState(this));
        String tag = getTag();
        dismissNow();
        next.showNow(manager, tag);
    }
}
