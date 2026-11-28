package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.ActivityTranslationServicesBinding;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.ui.fragment.TranslationServicesFragment;

public final class TranslationServicesActivity extends BaseActivity {

    private static final String AUDIO = "audio";

    public static void start(Activity activity, boolean audio) {
        activity.startActivity(new Intent(activity, TranslationServicesActivity.class).putExtra(AUDIO, audio));
    }

    @Override
    protected ViewBinding getBinding() {
        return ActivityTranslationServicesBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        if (savedInstanceState == null) getSupportFragmentManager().beginTransaction().replace(R.id.container, TranslationServicesFragment.newInstance(getIntent().getBooleanExtra(AUDIO, false))).commitNow();
    }
}
