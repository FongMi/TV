package com.fongmi.android.tv.ui.fragment;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentTransaction;
import androidx.lifecycle.Lifecycle;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Cache;
import com.fongmi.android.tv.bean.Class;
import com.fongmi.android.tv.databinding.FragmentFolderBinding;
import com.fongmi.android.tv.ui.activity.VodActivity;
import com.fongmi.android.tv.ui.base.BaseFragment;

import java.util.HashMap;
import java.util.Optional;

public class FolderFragment extends BaseFragment {

    public static FolderFragment newInstance(String key, Class type) {
        Bundle args = new Bundle();
        args.putString("key", key);
        args.putParcelable("type", type);
        FolderFragment fragment = new FolderFragment();
        fragment.setArguments(args);
        return fragment;
    }

    private String getKey() {
        return getArguments().getString("key");
    }

    public Class getType() {
        return getArguments().getParcelable("type");
    }

    private TypeFragment getChild() {
        return (TypeFragment) getChildFragmentManager().findFragmentById(R.id.container);
    }

    private VodActivity getParent() {
        return (VodActivity) getActivity();
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return FragmentFolderBinding.inflate(inflater, container, false);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (getChild() != null) return;
        Class type = getType();
        TypeFragment child = TypeFragment.newInstance(getKey(), type.getTypeId(), type.getStyle(), null, type.isFolder());
        getChildFragmentManager().beginTransaction().setReorderingAllowed(true).replace(R.id.container, child).commit();
    }

    public void openFolder(String typeId, HashMap<String, String> extend) {
        if (getChildFragmentManager().isStateSaved()) return;
        Class type = getType();
        TypeFragment next = TypeFragment.newInstance(getKey(), typeId, type.getStyle(), new HashMap<>(extend), type.isFolder());
        FragmentTransaction ft = getChildFragmentManager().beginTransaction().setReorderingAllowed(true);
        Optional.ofNullable(getParent()).ifPresent(VodActivity::closeFilter);
        TypeFragment current = getChild();
        if (current != null) ft.hide(current).setMaxLifecycle(current, Lifecycle.State.STARTED);
        ft.add(R.id.container, next);
        ft.addToBackStack(null);
        ft.commit();
    }

    public boolean hasFilters() {
        TypeFragment child = getChild();
        return child == null ? !Cache.get(getType()).isEmpty() : child.hasFilters();
    }

    public void toggleFilter(boolean visible) {
        getType().setFilter(visible);
        Optional.ofNullable(getChild()).ifPresent(f -> f.toggleFilter(visible));
    }

    public void onRefresh() {
        Optional.ofNullable(getChild()).ifPresent(TypeFragment::onRefresh);
    }

    public boolean moveToTop() {
        return Optional.ofNullable(getChild()).map(TypeFragment::moveToTop).orElse(false);
    }

    public boolean canBack() {
        return getChildFragmentManager().getBackStackEntryCount() > 0;
    }

    public void goBack() {
        if (!getChildFragmentManager().isStateSaved()) getChildFragmentManager().popBackStack();
    }
}
