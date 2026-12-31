package com.fongmi.android.tv.ui.activity;

import android.os.Bundle;
import android.view.MenuItem;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;

import com.fongmi.android.tv.ui.base.BaseFileActivity;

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
