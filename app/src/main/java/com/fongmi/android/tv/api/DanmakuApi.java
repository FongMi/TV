package com.fongmi.android.tv.api;

import android.net.Uri;
import android.text.TextUtils;

import androidx.collection.ArrayMap;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Danmaku;
import com.fongmi.android.tv.impl.ApiCallback;
import com.fongmi.android.tv.setting.DanmakuSetting;
import com.fongmi.android.tv.utils.ResUtil;
import com.github.catvod.net.OkHttp;
import com.github.catvod.utils.Trans;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import okhttp3.Call;
import okhttp3.Response;

public final class DanmakuApi {

    private static final AtomicInteger NEXT_TAG = new AtomicInteger();
    private static final DanmakuApi AUTOMATIC = new DanmakuApi();

    private final String tag = DanmakuApi.class.getSimpleName() + NEXT_TAG.incrementAndGet();
    private final AtomicInteger requestId = new AtomicInteger();

    public static boolean canSearch() {
        return DanmakuSetting.isLoad() && DanmakuSetting.isAuto() && !TextUtils.isEmpty(DanmakuSetting.getEffectiveApiUrl());
    }

    public static void cancelAutomaticSearch() {
        AUTOMATIC.cancel();
    }

    public static void search(String name, String episode, Consumer<Danmaku> found) {
        AUTOMATIC.search(name, episode, items -> items.stream().findFirst().ifPresent(found), error -> {});
    }

    public void cancel() {
        requestId.incrementAndGet();
        OkHttp.cancel(tag);
    }

    public void search(String name, String episode, Consumer<List<Danmaku>> success, Consumer<Exception> error) {
        cancel();
        int id = requestId.get();
        Call call;
        try {
            call = newCall(name, episode);
        } catch (IllegalArgumentException e) {
            ApiCallback.post(id, requestId, () -> error.accept(new IOException(ResUtil.getString(R.string.error_play_url), e)));
            return;
        }
        call.enqueue(new ApiCallback<>(id, requestId, response -> Danmaku.arrayFrom(read(response)), success, error));
    }

    private Call newCall(String name, String episode) {
        name = Trans.t2s(name);
        episode = Trans.t2s(episode);
        String url = DanmakuSetting.getEffectiveApiUrl();
        return url.contains("{name}") || url.contains("{episode}") ? getCall(url, name, episode) : postCall(url, name, episode);
    }

    private Call getCall(String url, String name, String episode) {
        return OkHttp.newCall(url.replace("{name}", Uri.encode(name)).replace("{episode}", Uri.encode(episode)), tag);
    }

    private Call postCall(String url, String name, String episode) {
        ArrayMap<String, String> params = new ArrayMap<>();
        params.put("name", name);
        params.put("episode", episode);
        return OkHttp.newCall(url, OkHttp.toBody(params), tag);
    }

    private static String read(Response response) throws IOException {
        String text = response.body().string();
        if (!response.isSuccessful()) throw new IOException("HTTP " + response.code() + " " + response.message());
        if (TextUtils.isEmpty(text)) throw new IOException(ResUtil.getString(R.string.error_empty));
        return text;
    }
}
