package com.fongmi.android.tv.server;

import android.util.Log;

import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.service.PlaybackService;
import com.github.catvod.Proxy;
import com.github.catvod.utils.Task;
import com.github.catvod.utils.Util;

public class Server {

    private static final String TAG = Server.class.getSimpleName();

    private volatile PlaybackService service;
    private volatile Nano nano;
    private VodConfig local;

    private static class Loader {
        static volatile Server INSTANCE = new Server();
    }

    public static Server get() {
        return Loader.INSTANCE;
    }

    public PlaybackService getService() {
        return service;
    }

    public void setService(PlaybackService service) {
        this.service = service;
    }

    public String getAddress() {
        return getAddress(false);
    }

    public String getPageAddress(String tab) {
        return getAddress(false) + "/?tab=" + tab;
    }

    public String getAddress(String path) {
        return getAddress(true) + path;
    }

    public String getAddress(boolean local) {
        return "http://" + (local ? "127.0.0.1" : Util.getIp()) + ":" + Proxy.getPort();
    }

    public synchronized boolean startLocal(VodConfig config) {
        if (nano != null || Thread.currentThread().isInterrupted()) return false;
        if (!start(config, 0)) return false;
        local = config;
        return true;
    }

    public synchronized boolean start() {
        if (local != null) stopServer();
        if (nano != null) return true;
        for (int i = 9978; i < 9999; i++) if (start(null, i)) return true;
        return false;
    }

    private boolean start(VodConfig config, int port) {
        try {
            nano = config == null ? new Nano(port, this) : new Nano(config);
            nano.start(500);
            Proxy.set(nano.getListeningPort());
            return true;
        } catch (Throwable e) {
            if (config != null) Log.w(TAG, "Failed to start local server", e);
            if (nano != null) nano.stop();
            nano = null;
            return false;
        }
    }

    boolean isCurrent(Nano current) {
        return nano == current;
    }

    public synchronized boolean stopLocal(VodConfig config) {
        if (local == null || local != config) return false;
        stopServer();
        return true;
    }

    public synchronized void stop() {
        LogSession.get().stop();
        service = null;
        stopServer();
    }

    private void stopServer() {
        VodConfig config = local;
        local = null;
        Nano current = nano;
        nano = null;
        try {
            if (config != null) config.releaseSites();
        } finally {
            if (current != null) Task.execute(current::stop);
        }
    }
}
