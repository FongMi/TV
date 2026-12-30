package com.fongmi.android.tv.ui.dialog;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Danmaku;
import com.fongmi.android.tv.databinding.DialogDanmakuBinding;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.setting.DanmakuSetting;
import com.fongmi.android.tv.ui.adapter.DanmakuAdapter;
import com.fongmi.android.tv.ui.custom.SpaceItemDecoration;
import com.fongmi.android.tv.utils.FileChooser;
import com.fongmi.android.tv.utils.FileUtil;

public final class DanmakuDialog extends BaseListSheetDialog implements DanmakuAdapter.OnClickListener {

    private DialogDanmakuBinding binding;
    private PlayerManager player;
    private Uri pendingDanmaku;

    public static DanmakuDialog create() {
        return new DanmakuDialog();
    }

    public void show(FragmentActivity activity) {
        FragmentManager manager = activity.getSupportFragmentManager();
        if (manager.isStateSaved()) return;
        for (Fragment fragment : manager.getFragments()) if (fragment instanceof DanmakuDialog) return;
        show(manager, null);
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) pendingDanmaku = savedInstanceState.getParcelable("danmaku");
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putParcelable("danmaku", pendingDanmaku);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogDanmakuBinding.inflate(inflater, container, false);
    }

    @Override
    protected boolean usesSideSheet() {
        return PlaybackDialog.usesSideSheet(requireActivity());
    }

    @Override
    protected void initView() {
        binding.recycler.setItemAnimator(null);
        binding.recycler.addItemDecoration(new SpaceItemDecoration(binding.recycler, R.dimen.dialog_list_spacing));
        PlaybackDialog.observe(this, this::bindPlayer);
    }

    private void bindPlayer(PlayerManager player) {
        this.player = player;
        if (player == null) return;
        DanmakuAdapter adapter = new DanmakuAdapter(this);
        binding.recycler.setAdapter(adapter.addAll(player.getDanmakus()));
        PlaybackDialogFocus.selectRow(binding.recycler, adapter.getSelected());
        binding.recycler.setVisibility(adapter.getItemCount() == 0 ? View.GONE : View.VISIBLE);
        binding.search.setVisibility(player.getMetadata() == null || TextUtils.isEmpty(DanmakuSetting.getEffectiveApiUrl()) ? View.GONE : View.VISIBLE);
        applyPendingDanmaku();
    }

    @Override
    protected void initEvent() {
        binding.search.setOnClickListener(this::onSearch);
        binding.choose.setOnClickListener(this::onChoose);
        binding.setting.setOnClickListener(this::onSetting);
        binding.content.setOnClickListener(this::onContent);
    }

    private void onSearch(View view) {
        FragmentActivity activity = requireActivity();
        dismissNow();
        DanmakuSearchDialog.create().show(activity);
    }

    private void onContent(View view) {
        FragmentActivity activity = requireActivity();
        dismissNow();
        PlaybackContentDialog.create().type(PlaybackContentDialog.DANMAKU).show(activity);
    }

    private void onChoose(View view) {
        if (!PlaybackDialog.isCurrentPlayer(this, player)) return;
        FileChooser.from(launcher).show(new String[]{"text/*", "application/xml", "application/json", ".xml", ".json"});
        player.pause();
    }

    private void onSetting(View view) {
        DanmakuSettingDialog.create().show(getActivity());
        dismiss();
    }

    @Override
    public void onItemClick(Danmaku item) {
        if (!PlaybackDialog.isCurrentPlayer(this, player)) return;
        player.toggleDanmaku(item);
        dismiss();
    }

    private final ActivityResultLauncher<Intent> launcher = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> FileChooser.getUri(result, this::setDanmaku));

    private void setDanmaku(Uri uri) {
        if (!isAdded()) return;
        pendingDanmaku = uri;
        applyPendingDanmaku();
    }

    private void applyPendingDanmaku() {
        if (pendingDanmaku == null || !PlaybackDialog.isCurrentPlayer(this, player)) return;
        Uri uri = pendingDanmaku;
        pendingDanmaku = null;
        player.setDanmaku(Danmaku.from(FileUtil.getDisplayName(uri), uri.toString()));
        dismiss();
    }

    @Override
    public void onDestroyView() {
        binding = null;
        player = null;
        super.onDestroyView();
    }
}
