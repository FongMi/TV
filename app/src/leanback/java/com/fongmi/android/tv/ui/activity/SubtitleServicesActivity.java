package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

import androidx.core.view.OneShotPreDrawListener;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.databinding.ViewSubtitleServicesBinding;
import com.fongmi.android.tv.setting.SubtitleServiceSetting.Service;
import com.fongmi.android.tv.ui.adapter.TranslationServiceAdapter;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.ui.dialog.SubtitleServiceDialog;

public final class SubtitleServicesActivity extends BaseActivity {

    private ViewSubtitleServicesBinding binding;
    private TranslationServiceAdapter<Service> adapter;

    public static void start(Activity activity) {
        activity.startActivity(new Intent(activity, SubtitleServicesActivity.class));
    }

    @Override
    protected ViewBinding getBinding() {
        binding = ViewSubtitleServicesBinding.inflate(getLayoutInflater());
        binding.getRoot().setFitsSystemWindows(true);
        return binding;
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        adapter = TranslationServiceAdapter.subtitleSources(this::openService);
        binding.services.setLayoutManager(new LinearLayoutManager(this));
        binding.services.setAdapter(adapter);
        OneShotPreDrawListener.add(binding.services, this::focusFirstService);
    }

    @Override
    protected void initEvent() {
        getSupportFragmentManager().setFragmentResultListener(SubtitleServiceDialog.RESULT, this, (key, result) -> adapter.refreshStatus());
    }

    @Override
    protected void onResume() {
        super.onResume();
        adapter.refreshStatus();
    }

    private void focusFirstService() {
        RecyclerView.ViewHolder first = binding.services.findViewHolderForAdapterPosition(0);
        if (first != null) first.itemView.requestFocusFromTouch();
    }

    private void openService(Service service) {
        SubtitleServiceDialog.show(getSupportFragmentManager(), service);
    }
}
