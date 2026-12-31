package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;

import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.ActivityBackupBinding;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.ui.fragment.BackupFragment;

public final class BackupActivity extends BaseActivity {

    private BackupFragment backup;

    public static void start(Activity activity) {
        activity.startActivity(new Intent(activity, BackupActivity.class));
    }

    @Override
    protected ViewBinding getBinding() {
        return ActivityBackupBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        backup = (BackupFragment) getSupportFragmentManager().findFragmentById(R.id.backupContainer);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        return (backup != null && backup.onTabKey(event)) || super.dispatchKeyEvent(event);
    }
}
