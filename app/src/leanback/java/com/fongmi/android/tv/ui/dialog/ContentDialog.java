package com.fongmi.android.tv.ui.dialog;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.databinding.DialogContentBinding;
import com.fongmi.android.tv.ui.custom.CustomMovement;
import com.google.android.material.color.MaterialColors;

public class ContentDialog extends BaseSideSheetDialog {

    private DialogContentBinding binding;

    public static ContentDialog create() {
        ContentDialog dialog = new ContentDialog();
        dialog.setArguments(new Bundle());
        return dialog;
    }

    public ContentDialog content(CharSequence content) {
        requireArguments().putCharSequence("content", content);
        return this;
    }

    public void show(FragmentActivity activity) {
        show(activity.getSupportFragmentManager(), null);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogContentBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        Bundle arguments = getArguments();
        binding.text.setText(arguments == null ? null : arguments.getCharSequence("content"), TextView.BufferType.SPANNABLE);
        binding.text.setLinkTextColor(MaterialColors.getColor(binding.text, com.google.android.material.R.attr.colorTertiary));
        CustomMovement.bind(binding.text);
    }
}
