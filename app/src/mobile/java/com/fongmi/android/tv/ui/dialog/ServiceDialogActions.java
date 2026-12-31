package com.fongmi.android.tv.ui.dialog;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.LinearLayoutCompat;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogServiceBinding;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

final class ServiceDialogActions {

    static MaterialAlertDialogBuilder attachTranslation(MaterialAlertDialogBuilder builder, View content) {
        return attach(builder, content, R.string.module_test);
    }

    static MaterialAlertDialogBuilder attach(MaterialAlertDialogBuilder builder, View content, @StringRes int extra) {
        return attach(builder, content, extra, R.string.translation_save);
    }

    static MaterialAlertDialogBuilder attach(MaterialAlertDialogBuilder builder, View content, @StringRes int extra, @StringRes int positive) {
        if (extra == 0) return attachConfirmation(builder.setView(content), positive);
        return attach(builder, content, builder.getContext().getText(extra), builder.getContext().getText(R.string.dialog_negative), builder.getContext().getText(positive));
    }

    static MaterialAlertDialogBuilder attach(MaterialAlertDialogBuilder builder, View content, CharSequence extra, CharSequence negative, CharSequence positive) {
        DialogServiceBinding binding = DialogServiceBinding.inflate(LayoutInflater.from(builder.getContext()));
        binding.button1.setText(positive);
        binding.button2.setText(negative);
        binding.button3.setText(extra);
        binding.getRoot().addView(content, 0, new LinearLayoutCompat.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return builder.setView(binding.getRoot());
    }

    static MaterialAlertDialogBuilder attachConfirmation(MaterialAlertDialogBuilder builder, @StringRes int positive) {
        return builder.setPositiveButton(positive, null).setNegativeButton(R.string.dialog_negative, null);
    }

    static void bind(AlertDialog dialog, View.OnClickListener save) {
        find(dialog, android.R.id.button1).setOnClickListener(save);
        if (dialog.findViewById(R.id.serviceActions) != null) find(dialog, android.R.id.button2).setOnClickListener(view -> dialog.dismiss());
    }

    static TextView find(AlertDialog dialog, int id) {
        View actions = dialog.findViewById(R.id.serviceActions);
        return actions == null ? dialog.findViewById(id) : actions.findViewById(id);
    }
}
