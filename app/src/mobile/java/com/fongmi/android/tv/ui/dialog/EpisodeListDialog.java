package com.fongmi.android.tv.ui.dialog;

import android.content.res.Configuration;
import android.graphics.Paint;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.databinding.DialogLivePlaybackSideBinding;
import com.fongmi.android.tv.ui.adapter.EpisodeAdapter;
import com.fongmi.android.tv.ui.base.ViewType;
import com.fongmi.android.tv.utils.ResUtil;

import java.util.List;

public class EpisodeListDialog extends BaseBottomSheetDialog implements EpisodeAdapter.OnClickListener {

    private DialogLivePlaybackSideBinding binding;
    private EpisodeAdapter adapter;
    private List<Episode> episodes;

    public static EpisodeListDialog create() {
        return new EpisodeListDialog();
    }

    public EpisodeListDialog episodes(List<Episode> episodes) {
        this.episodes = episodes;
        return this;
    }

    public void show(FragmentActivity activity) {
        for (Fragment f : activity.getSupportFragmentManager().getFragments()) if (f instanceof EpisodeListDialog) return;
        show(activity.getSupportFragmentManager(), null);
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
        int minWidth = ResUtil.dp2px(host.getContext(), 200);
        Paint paint = new Paint();
        paint.setTextSize((int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 14, host.getResources().getDisplayMetrics()));
        for (Episode item : episodes) minWidth = Math.max(minWidth, (int) paint.measureText(item.getName()));
        return Math.min(minWidth, host.getWidth() / 3);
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
    public void onConfigurationChanged(@NonNull Configuration config) {
        super.onConfigurationChanged(config);
        PlaybackDialog.dismissInvalidSideSheet(this);
    }
}
