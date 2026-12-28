package com.fongmi.android.tv.ui.dialog;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.LiveConfig;
import com.fongmi.android.tv.bean.Live;
import com.fongmi.android.tv.databinding.DialogLiveBinding;
import com.fongmi.android.tv.impl.LiveListener;
import com.fongmi.android.tv.ui.adapter.LiveAdapter;
import com.fongmi.android.tv.ui.custom.SpaceItemDecoration;
import com.fongmi.android.tv.utils.Util;

public final class LiveSourceDialog extends PlaybackSheetDialog {

    private static final String TAG = "LiveSourceDialog";

    private DialogLiveBinding binding;

    public static void show(FragmentActivity activity) {
        FragmentManager manager = activity.getSupportFragmentManager();
        if (!manager.isStateSaved() && manager.findFragmentByTag(TAG) == null) new LiveSourceDialog().showNow(manager, TAG);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogLiveBinding.inflate(inflater, container, false);
    }

    @Override
    protected boolean allowsSheetDragging() {
        return false;
    }

    @Override
    protected boolean limitsHeightToHalf() {
        return true;
    }

    @Override
    protected boolean fillsMaxHeight() {
        return false;
    }

    @Override
    protected void initView() {
        if (Util.isLeanback()) binding.recycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        LiveAdapter adapter = new LiveAdapter(this::selectSource);
        binding.recycler.setAdapter(adapter);
        binding.recycler.setItemAnimator(null);
        binding.recycler.addItemDecoration(new SpaceItemDecoration(binding.recycler, R.dimen.dialog_source_list_spacing));
        PlaybackDialogFocus.selectRow(binding.recycler, LiveConfig.getHomeIndex());
    }

    @Override
    public void onStart() {
        super.onStart();
        if (binding.recycler.getAdapter().getItemCount() == 0) dismiss();
    }

    private void selectSource(Live item) {
        ((LiveListener) requireActivity()).setLive(item);
        dismiss();
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }
}
