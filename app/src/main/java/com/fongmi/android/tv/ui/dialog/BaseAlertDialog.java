package com.fongmi.android.tv.ui.dialog;

import android.app.Dialog;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

public abstract class BaseAlertDialog extends DialogFragment {

    private final DialogAppearance appearance = new DialogAppearance(this);
    private final DialogHostLayout hostLayout = new DialogHostLayout(this::applyDialogWidth);
    private float widthFactor;

    protected abstract ViewBinding getBinding();

    protected abstract MaterialAlertDialogBuilder getBuilder();

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        appearance.captureNightMode(false);
        Dialog dialog = getBuilder().create();
        initView();
        initEvent();
        return dialog;
    }

    protected MaterialAlertDialogBuilder builder() {
        return new MaterialAlertDialogBuilder(requireActivity());
    }

    protected MaterialAlertDialogBuilder saveBuilder() {
        return new MaterialAlertDialogBuilder(requireActivity(), R.style.ThemeOverlay_DialogSave);
    }

    protected final boolean isRebuildingDialog() {
        return appearance.isRebuilding();
    }

    protected void initView() {
    }

    protected void initEvent() {
    }

    protected void setWidth(float factor) {
        if (getDialog() == null) return;
        widthFactor = factor;
        hostLayout.start(requireActivity());
    }

    private void applyDialogWidth(View host) {
        Dialog dialog = getDialog();
        if (dialog == null) return;
        Window window = dialog.getWindow();
        if (window == null) return;
        WindowManager.LayoutParams params = window.getAttributes();
        int width = (int) (host.getWidth() * widthFactor);
        if (params.width != width) window.setLayout(width, params.height);
    }

    @Override
    public void onStart() {
        super.onStart();
        DialogButtonFocus.bind(getDialog());
    }

    @Override
    public void onResume() {
        super.onResume();
        appearance.schedule();
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration config) {
        super.onConfigurationChanged(config);
        appearance.schedule();
    }

    @Override
    public void onDestroyView() {
        appearance.cancel();
        super.onDestroyView();
    }

    @Override
    public void onStop() {
        hostLayout.stop();
        super.onStop();
    }
}
