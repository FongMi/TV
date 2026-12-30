package com.fongmi.android.tv.ui.activity;

import com.fongmi.android.tv.ui.base.BaseFileActivity;

import java.io.File;

public class FileActivity extends BaseFileActivity {

    @Override
    protected void onDirectoryChanged(File directory) {
        mBinding.recycler.setSelectedPosition(0);
    }
}
