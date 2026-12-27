package com.fongmi.android.tv.ui.dialog;

import android.content.res.Configuration;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.bean.Parse;
import com.fongmi.android.tv.databinding.DialogParseBinding;
import com.fongmi.android.tv.ui.adapter.ParseAdapter;
import com.fongmi.android.tv.ui.custom.SpaceItemDecoration;

public class ParseDialog extends BaseBottomSheetDialog implements ParseAdapter.OnClickListener {

    private DialogParseBinding binding;
    private ParseAdapter adapter;

    public static ParseDialog create() {
        return new ParseDialog();
    }

    public void show(FragmentActivity activity) {
        for (Fragment f : activity.getSupportFragmentManager().getFragments()) if (f instanceof ParseDialog) return;
        show(activity.getSupportFragmentManager(), null);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogParseBinding.inflate(inflater, container, false);
    }

    @Override
    protected boolean usesSideSheet() {
        return PlaybackDialog.usesSideSheet(requireActivity());
    }

    @Override
    protected void initView() {
        adapter = new ParseAdapter(this);
        binding.recycler.setAdapter(adapter);
        binding.recycler.setHasFixedSize(true);
        binding.recycler.setItemAnimator(null);
        binding.recycler.addItemDecoration(new SpaceItemDecoration(8));
        PlaybackDialogFocus.selectRow(binding.recycler, adapter.getPosition());
    }

    @Override
    public void onItemClick(Parse item) {
        ((Listener) requireActivity()).onParse(item);
        dismiss();
    }

    @Override
    public void onStart() {
        super.onStart();
        if (adapter.getItemCount() == 0) dismiss();
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration config) {
        super.onConfigurationChanged(config);
        PlaybackDialog.dismissInvalidSideSheet(this);
    }

    public interface Listener {

        void onParse(Parse item);
    }
}
