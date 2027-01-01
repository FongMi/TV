package com.fongmi.android.tv.ui.dialog;

import android.os.Bundle;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.FragmentActivity;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.Updater;
import com.fongmi.android.tv.databinding.DialogUpdateBinding;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.text.NumberFormat;

public class UpdateDialog extends BaseAlertDialog {

    public static final String TAG = "update";

    private DialogUpdateBinding binding;

    public static UpdateDialog create() {
        UpdateDialog dialog = new UpdateDialog();
        dialog.setArguments(new Bundle());
        return dialog;
    }

    public UpdateDialog title(String title) {
        requireArguments().putString("title", title);
        return this;
    }

    public UpdateDialog desc(String desc) {
        requireArguments().putString("desc", desc);
        return this;
    }

    public UpdateDialog show(FragmentActivity activity) {
        show(activity.getSupportFragmentManager(), TAG);
        return this;
    }

    @Override
    protected ViewBinding getBinding() {
        return binding = DialogUpdateBinding.inflate(getLayoutInflater());
    }

    @Override
    protected MaterialAlertDialogBuilder getBuilder() {
        MaterialAlertDialogBuilder builder = builder().setTitle(requireArguments().getString("title")).setView(getBinding().getRoot()).setCancelable(false);
        if (!Util.isLeanback()) builder.setPositiveButton(R.string.update_confirm, null).setNegativeButton(R.string.dialog_negative, null);
        return builder;
    }

    @Override
    protected void initView() {
        binding.desc.setText(requireArguments().getString("desc"));
    }

    @Override
    public void onStart() {
        super.onStart();
        DialogButtonFocus.bind(getDialog());
        AlertDialog dialog = (AlertDialog) requireDialog();
        TextView confirm = getAction(dialog, android.R.id.button1);
        TextView cancel = getAction(dialog, android.R.id.button2);
        confirm.setOnClickListener(Updater.get()::onConfirm);
        cancel.setOnClickListener(Updater.get()::onCancel);
        Updater.get().attach(this);
        if (Util.isLeanback() && dialog.isShowing()) (confirm.isEnabled() ? confirm : cancel).requestFocus();
    }

    @Override
    public void onStop() {
        Updater.get().detach(this);
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }

    private TextView getAction(AlertDialog dialog, int id) {
        return Util.isLeanback() ? binding.getRoot().findViewById(id) : dialog.findViewById(id);
    }

    public void setState(boolean downloading, int progress, boolean ready) {
        if (binding == null || !(getDialog() instanceof AlertDialog dialog)) return;
        boolean verifying = downloading && (progress < 0 || progress >= 100);
        boolean paused = Updater.get().isPaused();
        String text = getActionText(downloading, verifying, progress, ready, paused);
        TextView confirm = getAction(dialog, android.R.id.button1);
        TextView cancel = getAction(dialog, android.R.id.button2);
        confirm.setText(text);
        confirm.requestLayout();
        confirm.setActivated(!downloading && !paused);
        confirm.setContentDescription(downloading && !verifying ? text + " · " + getString(R.string.pause) : text);
        cancel.setText(downloading ? R.string.update_background : R.string.dialog_negative);
        cancel.requestLayout();
        if (Util.isLeanback() && verifying && confirm.hasFocus()) cancel.requestFocus();
        DialogActions.setActionEnabled(confirm, !verifying);
    }

    private String getActionText(boolean downloading, boolean verifying, int progress, boolean ready, boolean paused) {
        if (downloading) return verifying ? getString(R.string.update_verifying) : NumberFormat.getPercentInstance().format(progress / 100.0);
        if (paused) return getString(R.string.transfer_resume);
        return getString(ready ? R.string.update_install : R.string.update_confirm);
    }
}
