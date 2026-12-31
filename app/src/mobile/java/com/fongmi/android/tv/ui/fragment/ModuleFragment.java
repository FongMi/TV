package com.fongmi.android.tv.ui.fragment;

import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.FragmentModuleBinding;
import com.fongmi.android.tv.databinding.ItemModuleBinding;
import com.fongmi.android.tv.model.ModuleViewModel;
import com.fongmi.android.tv.ui.activity.HomeActivity;
import com.fongmi.android.tv.ui.base.BaseFragment;
import com.fongmi.android.tv.ui.dialog.ModuleDialog;
import com.fongmi.android.tv.utils.ModuleUtil;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.RuntimeInstaller;
import com.github.catvod.utils.RuntimeModule;

public class ModuleFragment extends BaseFragment {

    private FragmentModuleBinding mBinding;
    private ModuleViewModel[] models;
    private ItemModuleBinding[] items;
    private boolean checkOnResume = true;

    public static ModuleFragment newInstance() {
        return new ModuleFragment();
    }

    private HomeActivity getRoot() {
        return (HomeActivity) requireActivity();
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return mBinding = FragmentModuleBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        mBinding.toolbar.getMenu().add(R.string.module_check).setIcon(R.drawable.ic_setting_refresh).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        mBinding.toolbar.setOnMenuItemClickListener(this::onCheck);
        models = new ModuleViewModel[]{ModuleViewModel.get(getRoot(), RuntimeModule.BDJ), ModuleViewModel.get(getRoot(), RuntimeModule.PYTHON), ModuleViewModel.get(getRoot(), RuntimeModule.NODEJS), ModuleViewModel.get(getRoot(), RuntimeModule.QUICKJS), ModuleViewModel.get(getRoot(), RuntimeModule.THUNDER), ModuleViewModel.get(getRoot(), RuntimeModule.MPV), ModuleViewModel.get(getRoot(), RuntimeModule.OCR), ModuleViewModel.get(getRoot(), RuntimeModule.SILERO), ModuleViewModel.get(getRoot(), RuntimeModule.NEWPIPE)};
        items = new ItemModuleBinding[]{mBinding.bdj, mBinding.python, mBinding.nodejs, mBinding.quickjs, mBinding.thunder, mBinding.mpv, mBinding.ocr, mBinding.silero, mBinding.newpipe};
        for (int i = 0; i < items.length; i++) bind(items[i], models[i]);
    }

    private boolean onCheck(MenuItem item) {
        checkModules();
        return true;
    }

    private void checkModules() {
        for (ModuleViewModel model : models) model.check();
    }

    private void bind(ItemModuleBinding binding, ModuleViewModel model) {
        binding.icon.setImageResource(model.getIcon());
        binding.title.setText(model.getTitle());
        binding.getRoot().setOnClickListener(view -> select(model));
        model.getState().observe(getViewLifecycleOwner(), state -> render(binding, model, state));
    }

    private void select(ModuleViewModel model) {
        ModuleViewModel.State state = model.getState().getValue();
        if (state.isPending()) confirmInstallation(model, state);
        else ModuleDialog.create(model.getModule()).show(getRoot());
    }

    private void confirmInstallation(ModuleViewModel model, ModuleViewModel.State state) {
        Notify.show(model.getStatusText(state));
        RuntimeInstaller.confirmInstallation(getRoot());
    }

    private void render(ItemModuleBinding binding, ModuleViewModel model, ModuleViewModel.State state) {
        ModuleUtil.render(binding, model, state);
        mBinding.toolbar.getMenu().getItem(0).setEnabled(!ModuleUtil.isBusy(models));
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        if (hidden) checkOnResume = true;
    }

    @Override
    public void onResume() {
        super.onResume();
        if (checkOnResume) {
            checkOnResume = false;
            checkModules();
            return;
        }
        for (ModuleViewModel model : models) model.refresh();
    }

    @Override
    public void onDestroyView() {
        for (ItemModuleBinding item : items) item.progress.setWaveSpeed(0);
        mBinding = null;
        models = null;
        items = null;
        super.onDestroyView();
    }
}
