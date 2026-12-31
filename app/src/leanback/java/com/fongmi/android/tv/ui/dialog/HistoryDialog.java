package com.fongmi.android.tv.ui.dialog;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Config;
import com.fongmi.android.tv.databinding.DialogHistoryBinding;
import com.fongmi.android.tv.impl.ConfigListener;
import com.fongmi.android.tv.ui.adapter.ConfigAdapter;
import com.fongmi.android.tv.ui.custom.DialogRowLayoutManager;
import com.fongmi.android.tv.ui.custom.SpaceItemDecoration;

public class HistoryDialog extends BaseSideSheetDialog implements ConfigAdapter.OnClickListener {

    private static final String TAG = "config_history";
    private static final String TYPE = "type";
    private static final String READ_ONLY = "readOnly";

    private DialogHistoryBinding binding;
    private ConfigAdapter adapter;

    public static HistoryDialog create() {
        HistoryDialog dialog = new HistoryDialog();
        dialog.setArguments(new Bundle());
        return dialog;
    }

    public HistoryDialog vod() {
        requireArguments().putInt(TYPE, 0);
        return this;
    }

    public HistoryDialog live() {
        requireArguments().putInt(TYPE, 1);
        return this;
    }

    public HistoryDialog wall() {
        requireArguments().putInt(TYPE, 2);
        return this;
    }

    public HistoryDialog readOnly() {
        requireArguments().putBoolean(READ_ONLY, true);
        return this;
    }

    public void show(FragmentActivity activity) {
        FragmentManager manager = activity.getSupportFragmentManager();
        if (!manager.isStateSaved() && manager.findFragmentByTag(TAG) == null) showNow(manager, TAG);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogHistoryBinding.inflate(inflater, container, false);
    }

    @Override
    protected int getWidth(View host) {
        return adapter != null && isReadOnly() ? ListSheetWidth.get(host, binding.recycler, adapter::getLabel) : super.getWidth(host);
    }

    private boolean isReadOnly() {
        return requireArguments().getBoolean(READ_ONLY);
    }

    @Override
    protected void initView() {
        if (getArguments() == null) {
            dismissAllowingStateLoss();
            return;
        }
        adapter = new ConfigAdapter(this);
        binding.recycler.setLayoutManager(new DialogRowLayoutManager(requireContext()));
        binding.recycler.setHasFixedSize(false);
        binding.recycler.addItemDecoration(new SpaceItemDecoration(binding.recycler, R.dimen.dialog_list_spacing));
        binding.recycler.setAdapter(adapter.readOnly(isReadOnly()).addAll(requireArguments().getInt(TYPE)));
        PlaybackDialogFocus.selectRow(binding.recycler, 0);
    }

    @Override
    public void onTextClick(Config item) {
        ((ConfigListener) requireActivity()).setConfig(item);
        dismiss();
    }

    @Override
    public void onDeleteClick(Config item) {
        int position = adapter.remove(item);
        if (position == RecyclerView.NO_POSITION) return;
        int count = adapter.getItemCount();
        if (count == 0) dismiss();
        else PlaybackDialogFocus.selectRow(binding.recycler, Math.min(position, count - 1), R.id.delete);
    }

    @Override
    public void onStart() {
        super.onStart();
        if (adapter != null && adapter.getItemCount() == 0) dismiss();
    }

    @Override
    public void onDestroyView() {
        if (binding != null) binding.recycler.setAdapter(null);
        binding = null;
        adapter = null;
        super.onDestroyView();
    }
}
