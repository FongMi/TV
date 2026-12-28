package com.fongmi.android.tv.ui.dialog;

import android.view.View;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.media3.mpvplayer.MpvPlayer;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.ViewDeinterlaceBinding;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.Util;
import com.github.catvod.utils.Task;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.concurrent.CancellationException;

final class MpvDeinterlaceSettingPanel {

    private final ViewDeinterlaceBinding binding;
    private final MpvPlayer player;
    @Nullable private ListenableFuture<Void> pending;
    private boolean resetting;

    MpvDeinterlaceSettingPanel(ViewDeinterlaceBinding binding, MpvPlayer player) {
        this.binding = binding;
        this.player = player;
    }

    void bind() {
        binding.getRoot().setVisibility(View.VISIBLE);
        binding.deinterlaceToggle.setOnClickListener(this::onClick);
        update();
    }

    void release() {
        binding.deinterlaceToggle.setOnClickListener(null);
        pending = null;
        binding.getRoot().setVisibility(View.GONE);
    }

    private void onClick(View view) {
        if (!resetting && pending == null && player.supportsDeinterlacing()) {
            ListenableFuture<Void> change = player.setDeinterlacingEnabled(binding.deinterlaceToggle.isChecked());
            pending = change;
            Futures.addCallback(change, Task.callback(result -> onFinished(change, null), error -> onFinished(change, error)), ContextCompat.getMainExecutor(view.getContext()));
        }
        update();
    }

    void update() {
        boolean available = player.supportsDeinterlacing();
        binding.deinterlaceToggle.setChecked(player.isDeinterlacingEnabled());
        binding.deinterlaceToggle.setEnabled(available || pending != null && Util.isLeanback());
        DialogActions.setActionFocusable(binding.deinterlaceToggle, available || pending != null);
        binding.deinterlaceToggle.setClickable(available && pending == null && !resetting);
    }

    boolean isUpdatePending() {
        return pending != null;
    }

    void setResetting(boolean resetting) {
        this.resetting = resetting;
    }

    private void onFinished(ListenableFuture<Void> change, @Nullable Throwable error) {
        if (pending != change) return;
        pending = null;
        update();
        if (error != null && !(error instanceof CancellationException)) Notify.show(Notify.getError(R.string.player_deinterlace, error));
    }
}
