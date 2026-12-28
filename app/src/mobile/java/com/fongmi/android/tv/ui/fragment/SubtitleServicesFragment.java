package com.fongmi.android.tv.ui.fragment;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.databinding.ViewSubtitleServicesBinding;
import com.fongmi.android.tv.setting.SubtitleServiceSetting.Service;
import com.fongmi.android.tv.ui.activity.SubtitleServicesActivity;
import com.fongmi.android.tv.ui.adapter.TranslationServiceAdapter;
import com.fongmi.android.tv.ui.base.BaseFragment;
import com.fongmi.android.tv.ui.dialog.SubtitleServiceDialog;

public final class SubtitleServicesFragment extends BaseFragment {

    private ViewSubtitleServicesBinding binding;
    private TranslationServiceAdapter<Service> adapter;

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = ViewSubtitleServicesBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        adapter = TranslationServiceAdapter.subtitleSources(this::openService);
        binding.services.setAdapter(adapter);
        if (requireActivity() instanceof SubtitleServicesActivity activity) {
            binding.toolbar.setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material);
            binding.toolbar.setNavigationContentDescription(androidx.appcompat.R.string.abc_action_bar_up_description);
            binding.toolbar.setNavigationOnClickListener(view -> activity.finish());
        }
    }

    @Override
    protected void initEvent() {
        getChildFragmentManager().setFragmentResultListener(SubtitleServiceDialog.RESULT, getViewLifecycleOwner(), (key, result) -> refreshStatus());
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        refreshStatus();
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshStatus();
    }

    private void refreshStatus() {
        if (adapter != null && !isHidden()) adapter.refreshStatus();
    }

    private void openService(Service service) {
        SubtitleServiceDialog.show(getChildFragmentManager(), service);
    }

    @Override
    public void onDestroyView() {
        binding.services.setAdapter(null);
        binding = null;
        adapter = null;
        super.onDestroyView();
    }
}
