package com.fongmi.android.tv.ui.dialog;

import android.content.res.Configuration;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.databinding.DialogLivePlaybackSideBinding;
import com.fongmi.android.tv.ui.adapter.EpisodeAdapter;
import com.fongmi.android.tv.ui.base.ViewType;

import java.util.ArrayList;
import java.util.List;

public class EpisodeListDialog extends PlaybackSheetDialog implements EpisodeAdapter.OnClickListener {

    private static final String TAG = "episode-list";

    private DialogLivePlaybackSideBinding binding;
    private EpisodeAdapter adapter;
    private List<Episode> episodes;

    public static EpisodeListDialog create() {
        return new EpisodeListDialog();
    }

    public EpisodeListDialog episodes(List<Episode> episodes) {
        this.episodes = new ArrayList<>(episodes);
        return this;
    }

    public void show(FragmentActivity activity) {
        FragmentManager manager = activity.getSupportFragmentManager();
        if (!manager.isStateSaved() && manager.findFragmentByTag(TAG) == null) showNow(manager, TAG);
    }

    @Override
    protected boolean hasDialogContent() {
        return episodes != null;
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogLivePlaybackSideBinding.inflate(inflater, container, false);
    }

    @Override
    protected boolean usesSideSheet() {
        return PlaybackDialog.usesSideSheet(requireActivity());
    }

    @Override
    protected boolean limitsHeightToHalf() {
        return true;
    }

    @Override
    protected int getSideSheetWidth(View host) {
        return ListSheetWidth.get(host, binding.getRoot(), adapter::getLabel);
    }

    @Override
    protected void initView() {
        setRecyclerView();
        adapter.addAll(episodes);
        binding.getRoot().scrollToPosition(adapter.getPosition());
    }

    private void setRecyclerView() {
        binding.getRoot().setHasFixedSize(true);
        binding.getRoot().setItemAnimator(null);
        binding.getRoot().setAdapter(adapter = new EpisodeAdapter(this, ViewType.GRID));
    }

    @Override
    public void onItemClick(Episode item) {
        ((EpisodeAdapter.OnClickListener) requireActivity()).onItemClick(item);
        dismiss();
    }

    @Override
    public void onDestroyView() {
        if (binding != null) binding.getRoot().setAdapter(null);
        binding = null;
        adapter = null;
        super.onDestroyView();
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration config) {
        super.onConfigurationChanged(config);
        PlaybackDialog.dismissInvalidSideSheet(this);
    }
}
