package com.fongmi.android.tv.player.extractor;

import android.net.Uri;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.LiveConfig;
import com.fongmi.android.tv.bean.Core;
import com.fongmi.android.tv.exception.ExtractException;
import com.fongmi.android.tv.setting.LiveSetting;
import com.fongmi.android.tv.utils.ResUtil;
import com.github.catvod.net.Download;
import com.github.catvod.utils.Path;
import com.github.catvod.utils.UriUtil;
import com.google.common.util.concurrent.SettableFuture;
import com.google.gson.JsonObject;
import com.orhanobut.logger.Logger;
import com.tvbus.engine.Listener;
import com.tvbus.engine.TVCore;

import java.io.File;
import java.util.concurrent.CancellationException;

public class TVBus implements Source.Extractor {

    private static final String TAG = TVBus.class.getSimpleName();
    private volatile Configuration configuration;
    private Session session;
    private Core core;
    private long requestId;

    @Override
    public boolean match(Uri uri) {
        return "tvbus".equals(UriUtil.scheme(uri));
    }

    private Session init(Configuration configuration) throws ExtractException {
        try {
            App.get().setHook(configuration.core().getHook());
            return new Session(configuration);
        } catch (RuntimeException | UnsatisfiedLinkError e) {
            ExtractException error = new ExtractException(ResUtil.getString(R.string.error_play_url));
            error.initCause(e);
            throw error;
        } finally {
            App.get().setHook(null);
        }
    }

    private String getPath(String url) {
        File so = new File(Path.so(), UriUtil.path(url));
        if (!Path.exists(so)) Download.create(url, so).get();
        return so.getAbsolutePath();
    }

    @Override
    public String fetch(String url) throws Exception {
        Core config = LiveConfig.get().getHome().getCore();
        long request = beginRequest(config);
        Configuration prepared = configuration;
        if (prepared == null) prepared = new Configuration(config, getPath(config.getSo()), config.getName(), config.getPass());
        Session current = start(request, prepared, url);
        boolean resolved = false;
        try {
            String hls = current.awaitUrl();
            checkRequest(request);
            resolved = true;
            return hls;
        } finally {
            if (!resolved) close(current);
        }
    }

    private synchronized long beginRequest(Core config) throws ExtractException {
        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
        if (core != null && !core.equals(config)) change();
        stop();
        return requestId;
    }

    private synchronized Session start(long request, Configuration prepared, String url) throws ExtractException {
        checkRequest(request);
        closeSession();
        core = prepared.core();
        Session current = init(prepared);
        try {
            checkRequest(request);
            current.start(url);
        } catch (RuntimeException | Error e) {
            current.close();
            throw e;
        }
        configuration = prepared;
        session = current;
        return current;
    }

    private synchronized void checkRequest(long request) {
        if (request != requestId || Thread.currentThread().isInterrupted()) throw new CancellationException();
    }

    private void change() throws ExtractException {
        LiveSetting.putBoot(true);
        App.post(() -> System.exit(0), 100);
        throw new ExtractException(ResUtil.getString(R.string.error_play_url));
    }

    @Override
    public synchronized void stop() {
        requestId++;
        if (session != null) session.stop();
    }

    @Override
    public synchronized void exit() {
        requestId++;
        configuration = null;
        closeSession();
    }

    private synchronized void close(Session current) {
        if (session == current) closeSession();
    }

    private void closeSession() {
        Session previous = session;
        session = null;
        if (previous != null) previous.close();
    }

    private record Configuration(Core core, String library, String name, String pass) {
    }

    private static final class Session implements Listener {

        private final TVCore tvcore;
        private final SettableFuture<String> urlResult = SettableFuture.create();
        private boolean stopped;

        Session(Configuration configuration) {
            Core core = configuration.core();
            tvcore = new TVCore(configuration.library());
            try {
                tvcore.listener(this).auth(core.getAuth()).name(configuration.name()).pass(configuration.pass()).domain(core.getDomain()).broker(core.getBroker());
                for (Core.Option option : core.getOption()) tvcore.option(option.getKey(), option.getValues());
                tvcore.serv(0).play(8902).mode(1).init();
            } catch (RuntimeException | Error e) {
                tvcore.quit();
                throw e;
            }
        }

        void start(String url) {
            tvcore.start(url);
        }

        String awaitUrl() throws Exception {
            String hls = urlResult.get();
            if (hls.startsWith("-")) throw new ExtractException(ResUtil.getString(R.string.error_play_tvbus, hls));
            return hls;
        }

        void stop() {
            if (stopped) return;
            stopped = true;
            urlResult.cancel(false);
            tvcore.stop();
        }

        void close() {
            urlResult.cancel(false);
            tvcore.quit();
        }

        @Override
        public void onPrepared(String result) {
            Logger.t(TAG).d(result);
            if (urlResult.isDone()) return;
            JsonObject json = App.gson().fromJson(result, JsonObject.class);
            if (json.get("hls") != null) urlResult.set(json.get("hls").getAsString());
        }

        @Override
        public void onStop(String result) {
            Logger.t(TAG).d(result);
            if (urlResult.isDone()) return;
            JsonObject json = App.gson().fromJson(result, JsonObject.class);
            String errno = json.get("errno").getAsString();
            if (errno.startsWith("-")) urlResult.set(errno);
        }

        @Override
        public void onInited(String result) {
            Logger.t(TAG).d(result);
        }

        @Override
        public void onStart(String result) {
            Logger.t(TAG).d(result);
        }

        @Override
        public void onInfo(String result) {
        }

        @Override
        public void onQuit(String result) {
        }
    }
}
