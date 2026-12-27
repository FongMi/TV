package com.fongmi.android.tv.player.mpv;

import android.os.Handler;
import android.os.SystemClock;

import androidx.media3.mpvplayer.MpvPlayer;
import androidx.media3.mpvplayer.MpvScriptClient;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class MpvScriptSession {

    public enum State {
        RUNNING, DONE, ERROR, TIMEOUT, LOADING, LOADED
    }

    public record Status(State state, String error) {
    }

    private static final long RESPONSE_TIMEOUT_MS = 10000;
    private static final int LOG_LEVEL_ERROR = 20;
    private static final int MAX_ERROR_LENGTH = 8192;
    private final Map<String, Runner> runners = new HashMap<>();
    private final Map<String, Status> statuses = new HashMap<>();
    private final Map<String, MpvScripts.Item> startupScripts = new HashMap<>();
    private final Set<String> startupLoadFailures = new HashSet<>();
    private final Runnable scriptDataListener = this::onScriptDataChanged;
    private final MpvPlayer player;
    private final Handler handler;
    private long actionGeneration;
    private long startupGeneration;

    MpvScriptSession(MpvPlayer player, List<MpvScripts.Item> items) {
        this.player = player;
        this.handler = new Handler(player.getApplicationLooper());
        player.setLogListener(LOG_LEVEL_ERROR, this::onLogMessage);
        player.addScriptDataListener(scriptDataListener);
        reload(items, true, null);
    }

    private void onScriptDataChanged() {
        for (Runner runner : runners.values()) runner.run();
    }

    private void onLogMessage(String prefix, int level, String text) {
        boolean startupError = false;
        for (MpvScripts.Item item : startupScripts.values()) {
            JSONObject data = startupData(item);
            if (data == null || !prefix.equals(data.optString("name"))) continue;
            startupError = true;
            startupLoadFailures.remove(item.id);
            reportStartupError(item, text);
        }
        if (!startupError && (prefix.startsWith("tv_") || text.contains("/mpv/lua/"))) Notify.show(prefix + ": " + text);
    }

    private void reportStartupError(MpvScripts.Item item, String text) {
        Status previous = statuses.get(item.id);
        String error = text.strip();
        boolean continuation = previous != null && previous.state == State.ERROR && !error.startsWith("Lua error:");
        if (continuation) error = previous.error + "\n" + error;
        updateStatus(item, State.ERROR, error);
        if (!continuation) Notify.show(item.title + ": " + ResUtil.getString(R.string.mpv_script_failed));
    }

    void release() {
        clearStartupState();
        handler.removeCallbacksAndMessages(null);
        for (Runner runner : runners.values()) runner.release();
        runners.clear();
        statuses.clear();
        player.removeScriptDataListener(scriptDataListener);
        player.setLogListener(LOG_LEVEL_ERROR, null);
    }

    void reload(List<MpvScripts.Item> items, boolean reloadStartupScripts, String reloadButtonId) {
        updateRunners(items, reloadButtonId);
        if (reloadStartupScripts) reloadStartupScripts(items);
    }

    private void updateRunners(List<MpvScripts.Item> items, String reloadButtonId) {
        Set<String> activeIds = new HashSet<>();
        Map<String, MpvScripts.Item> buttons = new HashMap<>();
        for (MpvScripts.Item item : items) {
            if (!item.enabled) continue;
            activeIds.add(item.id);
            if (!item.automatic) buttons.put(item.id, item);
        }
        for (String id : new ArrayList<>(runners.keySet())) removeChangedRunner(id, buttons, reloadButtonId);
        statuses.keySet().retainAll(activeIds);
    }

    private void removeChangedRunner(String id, Map<String, MpvScripts.Item> buttons, String reloadButtonId) {
        Runner runner = runners.get(id);
        MpvScripts.Item current = buttons.get(id);
        if (current != null && runner != null && !id.equals(reloadButtonId) && (!current.isCommand() || current.command.equals(runner.item.command))) return;
        runners.remove(id);
        statuses.remove(id);
        if (runner != null) runner.release();
    }

    private void reloadStartupScripts(List<MpvScripts.Item> items) {
        clearStartupState();
        long generation = startupGeneration;
        String scriptGeneration = Long.toString(generation);
        Map<File, MpvScripts.Item> scripts = new LinkedHashMap<>();
        for (MpvScripts.Item item : items) if (item.automatic && item.enabled) prepareStartupScript(item, scriptGeneration, scripts);
        player.setStartupScripts(new ArrayList<>(scripts.keySet()), (file, success) -> onStartupLoadResult(generation, scripts.get(file), success));
    }

    private void clearStartupState() {
        startupGeneration++;
        startupScripts.clear();
        startupLoadFailures.clear();
    }

    private void prepareStartupScript(MpvScripts.Item item, String generation, Map<File, MpvScripts.Item> scripts) {
        try {
            File file = MpvScripts.prepareStartup(item, generation).getAbsoluteFile();
            scripts.put(file, item);
            startupScripts.put(item.id, item);
            updateStatus(item, State.LOADING, "");
        } catch (IOException e) {
            updateStatus(item, State.ERROR, e.getMessage());
            Notify.show(Notify.getError(R.string.mpv_script_error, e));
        }
    }

    private void onStartupLoadResult(long generation, MpvScripts.Item item, boolean success) {
        if (generation != startupGeneration || item == null) return;
        if (success) {
            if (startupLoadFailures.remove(item.id)) updateStatus(item, State.LOADING, "");
            return;
        }
        Status current = status(item.id);
        if (current == null || current.state == State.ERROR) return;
        startupLoadFailures.add(item.id);
        reportStartupError(item, ResUtil.getString(R.string.mpv_script_failed));
    }

    boolean run(MpvScripts.Item item) {
        if (item.automatic || !item.enabled) return false;
        try {
            item = currentItem(item.id);
        } catch (JSONException e) {
            updateStatus(item, State.ERROR, e.getMessage());
            return false;
        }
        if (item == null || item.automatic || !item.enabled) return false;
        Runner runner = runners.get(item.id);
        if (runner == null) runner = createRunner(item);
        if (runner == null) return false;
        runner.item = item;
        runner.enqueue();
        return true;
    }

    private Runner createRunner(MpvScripts.Item item) {
        Runner runner = new Runner(item, Long.toString(++actionGeneration));
        runners.put(item.id, runner);
        try {
            File runnerFile = MpvScripts.prepareRunner(item, runner.generation);
            runner.script = player.openScript(runnerFile.getAbsolutePath(), runner, runner::onLoadFailed);
            if (runner.script != null) return runner;
        } catch (IOException e) {
            releaseRunner(runner);
            updateStatus(item, State.ERROR, e.getMessage());
            return null;
        }
        releaseRunner(runner);
        return null;
    }

    private void releaseRunner(Runner runner) {
        runners.remove(runner.item.id);
        runner.release();
    }

    private MpvScripts.Item currentItem(String id) throws JSONException {
        for (MpvScripts.Item item : MpvScripts.read()) if (item.id.equals(id)) return item;
        return null;
    }

    Status status(String id) {
        MpvScripts.Item item = startupScripts.get(id);
        Status previous = statuses.get(id);
        if (item != null && (previous == null || previous.state == State.LOADING)) {
            JSONObject data = startupData(item);
            if (data != null) {
                State state = switch (data.optString("state")) {
                    case "loaded" -> State.LOADED;
                    case "error" -> State.ERROR;
                    default -> State.LOADING;
                };
                updateStatus(item, state, data.optString("message"));
            }
        }
        return statuses.get(id);
    }

    private JSONObject startupData(MpvScripts.Item item) {
        String value = player.getScriptData(item.statusKey());
        if (value == null) return null;
        try {
            JSONObject data = new JSONObject(value);
            return data.optString("generation").equals(Long.toString(startupGeneration)) ? data : null;
        } catch (JSONException e) {
            updateStatus(item, State.ERROR, e.getMessage());
            return null;
        }
    }

    List<String> bindings() throws JSONException {
        return player.getScriptBindings().stream().filter(name -> !MpvAnime4k.isBinding(name) && !name.matches("tv_[a-f0-9]{32}/run")).toList();
    }

    private void updateStatus(MpvScripts.Item item, State state, String error) {
        Status previous = statuses.get(item.id);
        if (error != null) {
            if (!item.isCommand()) error = error.replace(item.source().getAbsolutePath(), item.fileName);
            if (error.length() > MAX_ERROR_LENGTH) error = error.substring(0, MAX_ERROR_LENGTH);
        }
        statuses.put(item.id, new Status(state, error != null ? error : previous == null ? "" : previous.error));
    }

    private final class Runner implements Runnable {

        private MpvScripts.Item item;
        private final String generation;
        private int pending;
        private int completed;
        private boolean running;
        private boolean waiting;
        private final Runnable timeout = this::run;
        private MpvScriptClient script;
        private long deadline;

        private Runner(MpvScripts.Item item, String generation) {
            this.item = item;
            this.generation = generation;
        }

        private void onLoadFailed() {
            if (!runners.remove(item.id, this)) return;
            release();
            updateStatus(item, State.ERROR, ResUtil.getString(R.string.mpv_script_unavailable));
        }

        private void enqueue() {
            pending++;
            if (waiting) return;
            waiting = true;
            scheduleTimeout();
            handler.post(this);
        }

        private void release() {
            cancelPending();
            if (script != null) script.close();
        }

        @Override
        public void run() {
            if (!waiting) return;
            try {
                dispatch();
            } catch (JSONException e) {
                cancelPending();
                updateStatus(item, State.ERROR, e.getMessage());
                Notify.show(Notify.getError(R.string.mpv_script_error, e));
            }
        }

        private void dispatch() throws JSONException {
            JSONObject status = readStatus();
            updateCompletion(status);
            if (pending == 0 && !running) stopWaiting();
            else if (SystemClock.uptimeMillis() >= deadline) onTimeout();
            else if (status != null && script != null && script.isLoaded() && !running) runPending(status);
        }

        private void scheduleTimeout() {
            deadline = SystemClock.uptimeMillis() + RESPONSE_TIMEOUT_MS;
            handler.removeCallbacks(timeout);
            handler.postAtTime(timeout, deadline);
        }

        private void onTimeout() {
            cancelPending();
            updateStatus(item, State.TIMEOUT, null);
            Notify.show(item.title + ": " + ResUtil.getString(R.string.mpv_script_timeout));
        }

        private JSONObject readStatus() throws JSONException {
            String value = player.getScriptData(item.statusKey());
            JSONObject status = value == null ? null : new JSONObject(value);
            return status != null && !generation.equals(status.optString("generation")) ? null : status;
        }

        private void updateCompletion(JSONObject status) throws JSONException {
            if (status != null && running && status.getInt("completed") > completed) {
                completed = status.getInt("completed");
                running = false;
                if (status.getString("state").equals("error")) {
                    updateStatus(item, State.ERROR, status.getString("message"));
                    Notify.show(item.title + ": " + ResUtil.getString(R.string.mpv_script_failed));
                } else {
                    updateStatus(item, State.DONE, null);
                }
                scheduleTimeout();
            }
        }

        private void runPending(JSONObject status) throws JSONException {
            MpvScripts.Item current = currentItem(item.id);
            if (current == null || current.automatic || !current.enabled) {
                cancelPending();
                return;
            }
            completed = status.getInt("completed");
            if (!player.runScriptBinding(item.binding())) {
                cancelPending();
                updateStatus(item, State.ERROR, ResUtil.getString(R.string.mpv_script_unavailable));
                Notify.show(R.string.mpv_script_unavailable);
                return;
            }
            running = true;
            updateStatus(item, State.RUNNING, null);
            pending--;
        }

        private void cancelPending() {
            pending = 0;
            stopWaiting();
        }

        private void stopWaiting() {
            waiting = false;
            handler.removeCallbacks(this);
            handler.removeCallbacks(timeout);
        }
    }
}
