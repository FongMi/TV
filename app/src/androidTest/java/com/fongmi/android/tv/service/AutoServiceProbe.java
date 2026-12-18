package com.fongmi.android.tv.service;

import android.os.Handler;
import android.os.Process;
import android.os.SystemClock;

import androidx.annotation.Nullable;

import androidx.media3.common.Player;
import androidx.media3.common.Timeline;
import androidx.media3.mpvplayer.MpvPlayer;
import androidx.media3.session.MediaBrowser;
import androidx.media3.session.MediaSession;

import com.fongmi.android.tv.server.Server;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Collection;

import is.xyz.mpv.MPVLib;

/** Read-only state for distinguishing real service owners from the opt-in probe. */
final class AutoServiceProbe {

    static JSONObject capture(@Nullable MediaBrowser browser, boolean detached) throws Exception {
        JSONObject result = new JSONObject().put("readerVersion", 4).put("pid", Process.myPid()).put("uid", Process.myUid()).put("elapsedMs", SystemClock.elapsedRealtime()).put("uptimeMs", SystemClock.uptimeMillis()).put("fixturePresent", browser != null).put("fixtureDetached", detached).put("fixtureControllerConnected", browser != null && browser.isConnected());
        PlaybackService service = Server.get().getService();
        result.put("servicePresent", service != null);
        if (service == null) return result;
        result.put("serviceIdentity", Integer.toHexString(System.identityHashCode(service)));
        MediaClients clients = (MediaClients) field(PlaybackService.class, service, "clients");
        result.put("browserBound", field(MediaClients.class, clients, "browserBound"));
        result.put("playerCallbackCount", ((Collection<?>) field(PlaybackService.class, service, "playerCallbacks")).size());
        result.put("activityBindingPresent", field(PlaybackService.class, service, "binding") != null);
        Object navigation = field(PlaybackService.class, service, "navigation");
        Object owner = navigation == null ? null : field(navigation.getClass(), navigation, "owner");
        result.put("navigationOwner", owner == null ? JSONObject.NULL : owner.getClass().getName());
        JSONArray connected = new JSONArray();
        JSONObject packages = new JSONObject();
        MediaSession session = (MediaSession) field(PlaybackService.class, service, "session");
        if (session != null) {
            for (MediaSession.ControllerInfo info : session.getConnectedControllers()) {
                String packageName = info.getPackageName();
                connected.put(packageName);
                if (clients.isExternal(info, service.getPackageName())) packages.put(packageName, packages.optInt(packageName) + 1);
            }
            Object impl = field(MediaSession.class, session, "impl");
            result.put("controllerManagers", new JSONObject().put("modern", manager(impl, "sessionStub")).put("legacyTransport", manager(impl, "sessionLegacyStub")).put("legacyBrowser", manager(impl, "browserServiceLegacyStub")));
            result.put("legacyTimeout", timeout(impl));
        }
        result.put("controllerPackages", packages);
        result.put("sessionControllers", connected);
        Player player = service.player().getPlayer();
        result.put("player", player == null ? JSONObject.NULL : player(player));
        if (player instanceof MpvPlayer) result.put("mpv", mpv());
        if (!detached && browser != null && browser.isConnected()) result.put("controller", player(browser));
        return result;
    }

    private static JSONObject mpv() throws Exception {
        JSONObject result = new JSONObject();
        for (String property : new String[]{"mpv-version", "ffmpeg-version", "path", "pause", "core-idle", "idle-active", "paused-for-cache", "seeking", "time-pos", "audio-pts", "video-pts", "vo-configured", "current-vo", "current-ao", "video", "audio", "vid", "aid", "video-sync", "android-surface-size", "demuxer-cache-state"}) {
            String value = MPVLib.getPropertyString(property);
            result.put(property, value == null ? JSONObject.NULL : value);
        }
        return result;
    }

    private static JSONObject manager(Object impl, String name) throws Exception {
        try {
            Object stub = field(Class.forName("androidx.media3.session.MediaSessionImpl"), impl, name);
            if (stub == null) return new JSONObject().put("present", false);
            JSONArray controllers = new JSONArray();
            for (Object value : connected(stub)) controllers.put(controller((MediaSession.ControllerInfo) value));
            return new JSONObject().put("present", true).put("controllers", controllers);
        } catch (Exception e) {
            return error(e);
        }
    }

    private static JSONObject timeout(Object impl) throws Exception {
        try {
            Object stub = field(Class.forName("androidx.media3.session.MediaSessionImpl"), impl, "sessionLegacyStub");
            Handler handler = (Handler) field(stub.getClass(), stub, "connectionTimeoutHandler");
            int what = (int) field(handler.getClass(), null, "MSG_CONNECTION_TIMED_OUT");
            JSONArray messages = new JSONArray();
            for (Object value : connected(stub)) {
                MediaSession.ControllerInfo info = (MediaSession.ControllerInfo) value;
                messages.put(controller(info).put("disconnectPending", handler.hasMessages(what, info)));
            }
            StringBuilder queue = new StringBuilder();
            handler.dump(line -> queue.append(line).append('\n'), "");
            return new JSONObject().put("timeoutMs", field(stub.getClass(), stub, "connectionTimeoutMs")).put("messageWhat", what).put("handlerIdentity", Integer.toHexString(System.identityHashCode(handler))).put("controllerMessages", messages).put("queueDump", queue.toString());
        } catch (Exception e) {
            return error(e);
        }
    }

    private static Collection<?> connected(Object stub) throws Exception {
        Method accessor = stub.getClass().getMethod("getConnectedControllersManager");
        accessor.setAccessible(true);
        Object manager = accessor.invoke(stub);
        Method connected = manager.getClass().getMethod("getConnectedControllers");
        connected.setAccessible(true);
        return (Collection<?>) connected.invoke(manager);
    }

    private static JSONObject controller(MediaSession.ControllerInfo info) throws Exception {
        Object remote = field(MediaSession.ControllerInfo.class, info, "remoteUserInfo");
        Method pid = remote.getClass().getMethod("getPid");
        pid.setAccessible(true);
        return new JSONObject().put("package", info.getPackageName()).put("uid", info.getUid()).put("pid", pid.invoke(remote)).put("version", info.getControllerVersion()).put("interfaceVersion", info.getInterfaceVersion()).put("identity", Integer.toHexString(System.identityHashCode(info))).put("callbackPresent", field(MediaSession.ControllerInfo.class, info, "controllerCb") != null);
    }

    private static JSONObject error(Exception error) throws Exception {
        StringWriter trace = new StringWriter();
        error.printStackTrace(new PrintWriter(trace));
        return new JSONObject().put("error", error.toString()).put("stackTrace", trace.toString());
    }

    private static JSONObject player(Player player) throws Exception {
        JSONObject result = new JSONObject().put("position", player.getCurrentPosition()).put("contentPosition", player.getContentPosition()).put("bufferedPosition", player.getBufferedPosition()).put("duration", player.getDuration()).put("liveOffset", player.getCurrentLiveOffset()).put("state", player.getPlaybackState()).put("playWhenReady", player.getPlayWhenReady()).put("isPlaying", player.isPlaying()).put("suppression", player.getPlaybackSuppressionReason());
        Timeline timeline = player.getCurrentTimeline();
        result.put("windows", timeline.getWindowCount()).put("periods", timeline.getPeriodCount());
        int index = player.getCurrentMediaItemIndex();
        if (!timeline.isEmpty() && index >= 0 && index < timeline.getWindowCount()) {
            Timeline.Window window = timeline.getWindow(index, new Timeline.Window());
            result.put("window", new JSONObject().put("isLive", window.isLive()).put("dynamic", window.isDynamic).put("seekable", window.isSeekable).put("durationMs", window.getDurationMs()).put("defaultPositionMs", window.getDefaultPositionMs()).put("positionInFirstPeriodMs", window.getPositionInFirstPeriodMs()).put("windowStartTimeMs", window.windowStartTimeMs));
        }
        return result;
    }

    private static Object field(Class<?> owner, Object target, String name) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }
}
