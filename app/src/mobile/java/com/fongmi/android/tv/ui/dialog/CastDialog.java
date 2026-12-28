package com.fongmi.android.tv.ui.dialog;

import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.Constant;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.CastVideo;
import com.fongmi.android.tv.bean.Config;
import com.fongmi.android.tv.bean.Device;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.dlna.DLNACast;
import com.fongmi.android.tv.impl.Callback;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.server.Server;
import com.fongmi.android.tv.service.PlaybackService;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;
import com.github.catvod.net.OkHttp;

import java.io.IOException;

import okhttp3.Call;
import okhttp3.FormBody;
import okhttp3.OkHttpClient;
import okhttp3.Response;

public class CastDialog extends DeviceDialog {

    private final OkHttpClient client;

    private CastVideo video;

    public CastDialog() {
        client = OkHttp.client(Constant.TIMEOUT_SYNC);
    }

    public static CastDialog create(PlayerManager player) {
        return createInternal(player, player.isVod());
    }

    public static CastDialog createLive(PlayerManager player) {
        return createInternal(player, false);
    }

    private static CastDialog createInternal(PlayerManager player, boolean app) {
        CastVideo video = CastVideo.create(player, app ? player.getPosition() : C.TIME_UNSET);
        Bundle args = new Bundle();
        args.putBoolean("app", app);
        args.putString("video", App.gson().toJson(video));
        if (app) args.putString("config", Config.vod().toString());
        CastDialog dialog = new CastDialog();
        dialog.setArguments(args);
        return dialog;
    }

    public CastDialog history(History history) {
        String id = history.getVodId();
        String url = CastVideo.toRemoteUrl(id.startsWith("/") ? "file://" + id : id);
        if (!id.equals(url)) {
            history = history.copy();
            history.setKey(history.getKey().replace(id, url));
            if (id.equals(history.getEpisodeUrl())) history.setEpisodeUrl(url);
        }
        requireArguments().putString("history", history.toString());
        return this;
    }

    public void show(FragmentActivity activity) {
        FragmentManager manager = activity.getSupportFragmentManager();
        if (manager.isStateSaved()) return;
        for (Fragment fragment : manager.getFragments()) if (fragment instanceof CastDialog) return;
        show(manager, null);
    }

    @Override
    protected boolean canAdaptSheet() {
        return false;
    }

    @Override
    protected boolean followsPlaybackTheme() {
        return true;
    }

    @Override
    protected boolean usesSideSheet() {
        return PlaybackDialog.usesSideSheet(requireActivity());
    }

    @Override
    protected boolean includeAppDevices() {
        return requireArguments().getBoolean("app");
    }

    @Override
    protected boolean includeDlnaDevices() {
        return true;
    }

    @Override
    protected void initView() {
        video = App.gson().fromJson(requireArguments().getString("video"), CastVideo.class);
        super.initView();
        binding.title.setText(R.string.device_cast_title);
    }

    @Override
    public void onItemClick(Device item) {
        requestLocalNetwork(() -> cast(item));
    }

    private void cast(Device item) {
        if (!accepts(item)) return;
        int id = beginOperation(item, R.string.device_cast_pending);
        if (id == 0) return;
        Callback callback = getCallback(id);
        if (item.isDLNA()) new DLNACast(video, callback).cast(item);
        else OkHttp.newCall(client, item.getIp().concat("/action?do=cast"), buildBody()).enqueue(callback);
    }

    private PlayerManager getSourcePlayer() {
        PlaybackService service = Server.get().getService();
        PlayerManager player = service == null ? null : service.player();
        if (player == null || player.isReleased() || player.isEmpty()) return null;
        return video.equals(CastVideo.create(player, video.position())) ? player : null;
    }

    private Callback getCallback(int id) {
        PlayerManager player = getSourcePlayer();
        MediaItem source = player == null ? null : player.getCurrentMediaItem();
        return new Callback() {
            @Override
            public void success() {
                success(null);
            }

            @Override
            public void success(String message) {
                if (!completeOperation(id)) return;
                if (source != null && !player.isReleased() && source == player.getCurrentMediaItem()) ((Listener) requireActivity()).onCasted();
                if (message != null) Notify.show(message);
                dismiss();
            }

            @Override
            public void error(String msg) {
                if (completeOperation(id)) Notify.show(msg);
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) {
                try (Response res = response) {
                    boolean accepted = res.isSuccessful() && res.body() != null && res.body().string().equals("OK");
                    App.post(() -> {
                        if (accepted) success();
                        else error(ResUtil.getString(R.string.device_offline));
                    });
                } catch (IOException e) {
                    onFailure(call, e);
                }
            }

            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                App.post(() -> error(e.getMessage()));
            }
        };
    }

    private History getCastHistory() {
        History history = History.objectFrom(requireArguments().getString("history"));
        PlayerManager player = getSourcePlayer();
        if (player != null) history.setPosition(player.getPosition());
        return history;
    }

    private FormBody buildBody() {
        History history = getCastHistory();
        Bundle args = requireArguments();
        return new FormBody.Builder().add("device", Device.get().toString()).add("config", args.getString("config")).add("history", history.toString()).build();
    }

    public interface Listener {

        void onCasted();
    }
}
