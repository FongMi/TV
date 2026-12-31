package com.fongmi.android.tv.ui.dialog;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogSubtitleSourcesBinding;
import com.fongmi.android.tv.setting.SubtitleServiceSetting;
import com.fongmi.android.tv.setting.SubtitleServiceSetting.Option;
import com.fongmi.android.tv.setting.SubtitleServiceSetting.Service;

import java.util.List;

public final class SubtitleSourcesDialog extends PlaybackSheetDialog {

    static final String RESULT = "subtitle_source_selected";

    private static final String TAG = "subtitle_sources";
    private static final String SOURCE = "source";

    private DialogSubtitleSourcesBinding binding;

    static void show(FragmentManager manager, @Nullable Service selected) {
        if (manager.isStateSaved() || manager.findFragmentByTag(TAG) != null) return;
        SubtitleSourcesDialog dialog = new SubtitleSourcesDialog();
        Bundle args = new Bundle();
        putSource(args, selected);
        dialog.setArguments(args);
        dialog.show(manager, TAG);
    }

    @Nullable
    static Service getSource(Bundle bundle) {
        String name = bundle.getString(SOURCE);
        return name == null ? null : Service.valueOf(name);
    }

    static void putSource(Bundle bundle, @Nullable Service service) {
        if (service != null) bundle.putString(SOURCE, service.name());
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogSubtitleSourcesBinding.inflate(inflater, container, false);
    }

    @Override
    protected boolean usesSideSheet() {
        return PlaybackDialog.usesSubtitleSideSheet(requireActivity());
    }

    @Override
    protected boolean allowsSheetDragging() {
        return false;
    }

    @Override
    protected int getSideSheetWidth(View host) {
        return ListSheetWidth.get(host, binding.services);
    }

    @Override
    protected void initView() {
        List<Option> options = SubtitleServiceSetting.getReadyOptions();
        Service source = getSource(requireArguments());
        Service selected = options.stream().anyMatch(option -> option.service() == source) ? source : null;
        binding.empty.setVisibility(options.isEmpty() ? View.VISIBLE : View.GONE);
        addSource(null, selected);
        for (Option option : options) addSource(option.service(), selected);
    }

    private void addSource(@Nullable Service service, @Nullable Service selected) {
        int label = service == null ? R.string.subtitle_source_all : service.label;
        View item = PlaybackDialog.addActionRow(binding.services, getText(label), view -> selectSource(service));
        if (service != selected) return;
        PlaybackDialog.markActionSelected(item);
        item.post(item::requestFocus);
    }

    private void selectSource(@Nullable Service service) {
        Bundle result = new Bundle();
        putSource(result, service);
        getParentFragmentManager().setFragmentResult(RESULT, result);
        dismiss();
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }
}
