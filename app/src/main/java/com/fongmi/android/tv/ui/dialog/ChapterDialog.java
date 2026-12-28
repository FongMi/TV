package com.fongmi.android.tv.ui.dialog;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.media3.common.MediaChapter;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogChapterBinding;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.ui.adapter.ChapterAdapter;
import com.fongmi.android.tv.ui.custom.SpaceItemDecoration;

public final class ChapterDialog extends BaseListSheetDialog implements ChapterAdapter.OnClickListener {

    private final ChapterAdapter adapter = new ChapterAdapter(this);
    private DialogChapterBinding binding;
    private PlayerManager player;

    public static ChapterDialog create() {
        return new ChapterDialog();
    }

    public void show(FragmentActivity activity) {
        FragmentManager manager = activity.getSupportFragmentManager();
        if (manager.isStateSaved()) return;
        for (Fragment fragment : manager.getFragments()) if (fragment instanceof ChapterDialog) return;
        show(manager, null);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogChapterBinding.inflate(inflater, container, false);
    }

    @Override
    protected boolean usesSideSheet() {
        return PlaybackDialog.usesSideSheet(requireActivity());
    }

    @Override
    protected int getSideSheetWidth(View host) {
        return ListSheetWidth.get(host, binding.recycler, adapter::getLabel);
    }

    @Override
    protected void initView() {
        binding.recycler.setAdapter(adapter);
        binding.recycler.setItemAnimator(null);
        binding.recycler.addItemDecoration(new SpaceItemDecoration(binding.recycler, R.dimen.dialog_list_spacing));
        binding.title.setText(R.string.dialog_select_chapter);
        PlaybackDialog.observe(this, this::bindPlayer);
    }

    private void bindPlayer(PlayerManager player) {
        this.player = player;
        if (player == null) return;
        adapter.addAll(player.getCurrentMediaChapters());
        updateSheetSize();
        PlaybackDialogFocus.selectRow(binding.recycler, adapter.getSelected());
        binding.recycler.setVisibility(adapter.getItemCount() == 0 ? View.GONE : View.VISIBLE);
    }

    @Override
    public void onItemClick(MediaChapter item) {
        if (!PlaybackDialog.isCurrentPlayer(this, player)) return;
        player.selectChapter(item);
        dismiss();
    }

    @Override
    public void onDestroyView() {
        binding = null;
        player = null;
        super.onDestroyView();
    }
}
