package com.fongmi.android.tv.ui.dialog;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.databinding.DialogPlayerEngineBinding;
import com.fongmi.android.tv.playback.PlaybackAction;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.ui.activity.PlaybackActivity;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.Util;
import com.github.catvod.utils.RuntimeModule;

public final class PlayerEngineDialog extends PlaybackSheetDialog {

    private static final String FULLSCREEN = "fullscreen";
    private static final int FULLSCREEN_WIDTH_DP = 360;

    private final DialogHostLayout bottomSheetWidth = new DialogHostLayout(this::applyBottomSheetWidth);
    private DialogPlayerEngineBinding binding;
    private PlayerManager player;

    public static void setText(TextView view) {
        setText(view, null);
    }

    public static void setText(TextView view, PlayerManager player) {
        PlaybackAction.setPlaybackMode(player, view);
    }

    public static void show(FragmentActivity activity) {
        show(activity, Util.isFullscreen(activity));
    }

    public static void show(FragmentActivity activity, boolean fullscreen) {
        FragmentManager manager = activity.getSupportFragmentManager();
        if (manager.isStateSaved()) return;
        for (Fragment fragment : manager.getFragments()) if (fragment instanceof PlayerEngineDialog) return;
        Bundle args = new Bundle();
        args.putBoolean(FULLSCREEN, fullscreen);
        PlayerEngineDialog dialog = new PlayerEngineDialog();
        dialog.setArguments(args);
        dialog.show(manager, null);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogPlayerEngineBinding.inflate(inflater, container, false);
    }

    @Override
    public void onStart() {
        super.onStart();
        Bundle args = getArguments();
        if (args != null && args.getBoolean(FULLSCREEN)) bottomSheetWidth.start(requireActivity());
    }

    @Override
    public void onStop() {
        bottomSheetWidth.stop();
        super.onStop();
    }

    private void applyBottomSheetWidth(View host) {
        View sheet = requireDialog().findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (sheet == null) return;
        int width = ResUtil.isLand(host.getContext()) ? Math.min(host.getWidth(), ResUtil.dp2px(host.getContext(), FULLSCREEN_WIDTH_DP)) : ViewGroup.LayoutParams.MATCH_PARENT;
        ViewGroup.LayoutParams params = sheet.getLayoutParams();
        if (params.width == width) return;
        params.width = width;
        sheet.setLayoutParams(params);
    }

    @Override
    protected void initView() {
        PlaybackDialog.observe(this, this::bindPlayer);
    }

    private void bindPlayer(PlayerManager player) {
        this.player = player;
        if (player == null) return;
        int engine = PlaybackAction.getEngine(player);
        boolean mpv = RuntimeModule.MPV.isInstalled();
        binding.mpv.setVisibility(mpv ? View.VISIBLE : View.GONE);
        binding.exo.setChecked(engine == PlayerSetting.ENGINE_EXO);
        binding.mpv.setChecked(mpv && engine == PlayerSetting.ENGINE_MPV);
        (binding.mpv.isChecked() ? binding.mpv : binding.exo).requestFocus();
    }

    @Override
    protected void initEvent() {
        binding.debug.setOnClickListener(this::selectDebug);
        binding.other.setOnClickListener(this::selectOther);
        binding.exo.setOnClickListener(view -> selectEngine(PlayerSetting.ENGINE_EXO));
        binding.mpv.setOnClickListener(view -> selectEngine(PlayerSetting.ENGINE_MPV));
    }

    private void selectDebug(View view) {
        PlaybackActivity activity = getPlaybackActivity();
        if (activity == null) return;
        activity.toggleDebugView();
        dismiss();
    }

    private void selectOther(View view) {
        PlaybackActivity activity = getPlaybackActivity();
        if (activity != null) activity.onChoose();
        dismiss();
    }

    private void selectEngine(int engine) {
        if (!PlaybackDialog.isCurrentPlayer(this, player)) return;
        player.setEngine(engine);
        dismiss();
    }

    @Override
    public void onDestroyView() {
        binding = null;
        player = null;
        super.onDestroyView();
    }

    private PlaybackActivity getPlaybackActivity() {
        FragmentActivity activity = getActivity();
        return activity instanceof PlaybackActivity owner ? owner : null;
    }
}
