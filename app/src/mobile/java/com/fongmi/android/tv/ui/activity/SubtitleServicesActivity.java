package com.fongmi.android.tv.ui.activity;

import android.os.Bundle;

import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.ActivitySubtitleServicesBinding;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.ui.fragment.SubtitleServicesFragment;

public final class SubtitleServicesActivity extends BaseActivity {

    @Override
    protected ViewBinding getBinding() {
        return ActivitySubtitleServicesBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        if (savedInstanceState == null) getSupportFragmentManager().beginTransaction().replace(R.id.container, new SubtitleServicesFragment()).commitNow();
    }
}
