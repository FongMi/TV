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
        DialogServiceBinding binding = DialogServiceBinding.inflate(LayoutInflater.from(builder.getContext()));
        binding.getRoot().addView(content, 0, new LinearLayoutCompat.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (extra == 0) binding.button3.setVisibility(View.GONE);
        else binding.button3.setText(extra);
        return builder.setView(binding.getRoot());
    }

    static void bind(AlertDialog dialog, View.OnClickListener save) {
        find(dialog, android.R.id.button1).setOnClickListener(save);
        find(dialog, android.R.id.button2).setOnClickListener(view -> dialog.dismiss());
    }

    static TextView find(AlertDialog dialog, int id) {
        return dialog.findViewById(R.id.serviceActions).findViewById(id);
    }
}
