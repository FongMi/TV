package com.fongmi.android.tv.ui.dialog;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.media3.common.MediaEdition;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogEditionBinding;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.ui.adapter.EditionAdapter;
import com.fongmi.android.tv.ui.custom.SpaceItemDecoration;

import java.util.Collections;

public final class EditionDialog extends BaseListSheetDialog implements EditionAdapter.OnClickListener {

    private static final String TAG = "media-edition";

    private final EditionAdapter adapter;
    private DialogEditionBinding binding;
    private PlayerManager player;

    public EditionDialog() {
        this.adapter = new EditionAdapter(this);
    }

    public static EditionDialog create() {
        return new EditionDialog();
    }

    public void show(FragmentActivity activity) {
        FragmentManager manager = activity.getSupportFragmentManager();
        if (!manager.isStateSaved() && manager.findFragmentByTag(TAG) == null) showNow(manager, TAG);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogEditionBinding.inflate(inflater, container, false);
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
        binding.recycler.setItemAnimator(null);
        binding.recycler.setAdapter(adapter);
        binding.recycler.addItemDecoration(new SpaceItemDecoration(binding.recycler, R.dimen.dialog_list_spacing));
        binding.title.setText(R.string.dialog_select_edition);
        PlaybackDialog.observe(this, this::bindPlayer);
    }

    private void bindPlayer(PlayerManager player) {
        this.player = player;
        if (player == null) return;
        adapter.addAll(player.getCurrentMediaEditions());
        updateSheetSize();
        PlaybackDialogFocus.selectRow(binding.recycler, adapter.getSelected());
        binding.recycler.setVisibility(adapter.getItemCount() == 0 ? View.GONE : View.VISIBLE);
    }

    @Override
    public void onItemClick(MediaEdition item) {
        if (!PlaybackDialog.isCurrentPlayer(this, player)) return;
        player.selectEdition(item);
        dismiss();
    }

    @Override
    public void onDestroyView() {
        binding.recycler.setAdapter(null);
        adapter.addAll(Collections.emptyList());
        binding = null;
        player = null;
        super.onDestroyView();
    }
}
