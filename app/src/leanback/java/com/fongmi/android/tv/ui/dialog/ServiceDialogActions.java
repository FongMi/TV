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

    static MaterialAlertDialogBuilder attach(MaterialAlertDialogBuilder builder, View content, @StringRes int extra) {
        return attach(builder, content, extra, R.string.translation_save);
    }

    static MaterialAlertDialogBuilder attach(MaterialAlertDialogBuilder builder, View content, @StringRes int extra, @StringRes int positive) {
        return builder.setView(content(LayoutInflater.from(builder.getContext()), content, extra, positive).getRoot());
    }

    static DialogServiceBinding content(LayoutInflater inflater, View content, @StringRes int extra, @StringRes int positive) {
        DialogServiceBinding binding = createBinding(inflater, extra);
        binding.button1.setText(positive);
        binding.getRoot().addView(content, 0, new LinearLayoutCompat.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return binding;
    }

    static MaterialAlertDialogBuilder attachConfirmation(MaterialAlertDialogBuilder builder, @StringRes int positive) {
        DialogServiceBinding binding = createBinding(LayoutInflater.from(builder.getContext()), 0);
        binding.button1.setText(positive);
        return builder.setView(binding.getRoot());
    }

    private static DialogServiceBinding createBinding(LayoutInflater inflater, @StringRes int extra) {
        DialogServiceBinding binding = DialogServiceBinding.inflate(inflater);
        if (extra == 0) binding.button3.setVisibility(View.GONE);
        else binding.button3.setText(extra);
        return binding;
    }

    static void bind(AlertDialog dialog, View.OnClickListener save) {
        find(dialog, android.R.id.button1).setOnClickListener(save);
        find(dialog, android.R.id.button2).setOnClickListener(view -> dialog.dismiss());
    }

    static TextView find(AlertDialog dialog, int id) {
        return dialog.findViewById(R.id.serviceActions).findViewById(id);
    }
}
