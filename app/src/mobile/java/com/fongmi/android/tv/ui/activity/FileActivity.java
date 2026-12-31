package com.fongmi.android.tv.ui.activity;

import android.content.Context;
import android.content.res.TypedArray;
import android.os.Bundle;
import android.view.MenuItem;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.ui.base.BaseFileActivity;
import com.google.android.material.theme.overlay.MaterialThemeOverlay;

import java.io.File;

public class FileActivity extends BaseFileActivity {

    @Override
    public void setSupportActionBar(@Nullable Toolbar toolbar) {
        super.setSupportActionBar(toolbar);
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        setTitle("");
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        setSupportActionBar(mBinding.toolbar);
        super.initView(savedInstanceState);
    }

    @Override
    protected void onThemeChanged() {
        Context context = MaterialThemeOverlay.wrap(this, null, 0, R.style.DialogPrimaryButton);
        TypedArray colors = context.obtainStyledAttributes(R.style.DialogPrimaryButton, R.styleable.FileConfirmButton);
        try {
            mBinding.confirm.setTextColor(colors.getColorStateList(R.styleable.FileConfirmButton_android_textColor));
            mBinding.confirm.setBackgroundTintList(colors.getColorStateList(R.styleable.FileConfirmButton_backgroundTint));
            mBinding.confirm.setRippleColor(colors.getColorStateList(R.styleable.FileConfirmButton_rippleColor));
        } finally {
            colors.recycle();
        }
    }

    @Override
    protected void onDirectoryChanged(File directory) {
        mBinding.recycler.scrollToPosition(0);
        mBinding.title.setText(directory.getAbsolutePath());
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() != android.R.id.home) return super.onOptionsItemSelected(item);
        onBackInvoked();
        return true;
    }
}
