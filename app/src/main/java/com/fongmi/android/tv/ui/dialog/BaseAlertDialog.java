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

import com.fongmi.android.tv.utils.ResUtil;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

public abstract class BaseAlertDialog extends DialogFragment {

    private final DialogHostLayout hostLayout = new DialogHostLayout(this::applyDialogWidth);
    private Integer defaultWidth;
    private float widthFactor;
    private boolean landscapeOnly;

    protected abstract ViewBinding getBinding();

    protected abstract MaterialAlertDialogBuilder getBuilder();

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        Dialog dialog = getBuilder().create();
        initView();
        initEvent();
        return dialog;
    }

    protected MaterialAlertDialogBuilder builder() {
        return new MaterialAlertDialogBuilder(requireActivity());
    }

    protected void initView() {
    }

    protected void initEvent() {
    }

    protected void setWidth(float factor) {
        watchWidth(factor, false);
    }

    protected void setLandscapeWidth(float factor) {
        watchWidth(factor, true);
    }

    private void watchWidth(float factor, boolean landscapeOnly) {
        if (getDialog() == null) return;
        widthFactor = factor;
        this.landscapeOnly = landscapeOnly;
        hostLayout.start(requireActivity());
    }

    private void applyDialogWidth(View host) {
        Dialog dialog = getDialog();
        if (dialog == null) return;
        Window window = dialog.getWindow();
        if (window == null) return;
        WindowManager.LayoutParams params = window.getAttributes();
        if (defaultWidth == null) defaultWidth = params.width;
        int width = landscapeOnly && !ResUtil.isLand(host.getContext()) ? defaultWidth : (int) (host.getWidth() * widthFactor);
        if (params.width != width) window.setLayout(width, params.height);
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (landscapeOnly) hostLayout.update();
    }

    @Override
    public void onStop() {
        hostLayout.stop();
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        defaultWidth = null;
    }
}
