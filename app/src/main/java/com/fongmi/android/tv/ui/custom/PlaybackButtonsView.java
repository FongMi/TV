package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import androidx.annotation.StringRes;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.player.exo.ExoCommand;
import com.fongmi.android.tv.player.mpv.MpvScripts;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.ui.activity.PlaybackActivity;
import com.fongmi.android.tv.ui.dialog.PlaybackButtonsDialog;
import com.fongmi.android.tv.utils.Notify;
import com.github.catvod.utils.Prefers;

import org.json.JSONException;

import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

public final class PlaybackButtonsView extends LinearLayout implements SharedPreferences.OnSharedPreferenceChangeListener {

    private final Observer<PlayerManager> playerObserver = this::updateVisibility;
    private LiveData<PlayerManager> players;
    private PlaybackControlView managerButton;
    private int activeEngine = -1;
    private Consumer<List<MpvScripts.Item>> shortcutListener;
    private boolean iconMode;

    public PlaybackButtonsView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(HORIZONTAL);
        setVisibility(GONE);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        Prefers.getPrefers().registerOnSharedPreferenceChangeListener(this);
        refresh();
        if (activity() instanceof PlaybackActivity activity) {
            players = activity.getPlaybackPlayerState();
            players.observe(activity, playerObserver);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (players != null) players.removeObserver(playerObserver);
        players = null;
        setVisibility(GONE);
        Prefers.getPrefers().unregisterOnSharedPreferenceChangeListener(this);
        super.onDetachedFromWindow();
    }

    private FragmentActivity activity() {
        Context context = getContext();
        while (context instanceof ContextWrapper wrapper && !(context instanceof FragmentActivity)) context = wrapper.getBaseContext();
        return context instanceof FragmentActivity activity ? activity : null;
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences preferences, String key) {
        if (key == null || MpvScripts.PREFERENCE_KEY.equals(key)) refresh();
    }

    void setShortcutListener(Consumer<List<MpvScripts.Item>> listener) {
        shortcutListener = listener;
    }

    void setIconMode(boolean iconMode) {
        this.iconMode = iconMode;
        if (managerButton != null) managerButton.setIconMode(iconMode);
    }

    private void refresh() {
        if (managerButton == null) addManagerButton();
        managerButton.setText(getManagerTitle());
        managerButton.setContentDescription(null);
        bindShortcuts();
    }

    private void addManagerButton() {
        managerButton = createButton(this);
        managerButton.bindAction(FullscreenControlsView.Action.COMMANDS);
        managerButton.setIconMode(iconMode);
        managerButton.setOnClickListener(view -> showManager());
        addView(managerButton);
    }

    @StringRes
    public int getManagerTitle() {
        int engine = activeEngine < 0 ? PlayerSetting.getEngine() : activeEngine;
        return engine == PlayerSetting.ENGINE_MPV ? R.string.mpv_script_buttons : R.string.exo_command_buttons;
    }

    private void bindShortcuts() {
        if (shortcutListener == null) return;
        List<MpvScripts.Item> items;
        try {
            items = MpvScripts.read();
        } catch (JSONException e) {
            managerButton.setContentDescription(Notify.getError(activeEngine == PlayerSetting.ENGINE_EXO ? R.string.exo_command_error : R.string.mpv_script_error, e));
            items = Collections.emptyList();
        }
        shortcutListener.accept(items);
    }

    boolean isShortcutAvailable(MpvScripts.Item item) {
        return activeEngine == PlayerSetting.ENGINE_MPV || (activeEngine == PlayerSetting.ENGINE_EXO && supportsExo(item));
    }

    private boolean supportsExo(MpvScripts.Item item) {
        return item.isCommand() && ExoCommand.isSupported(item.command);
    }

    PlaybackControlView createShortcut(ViewGroup parent, MpvScripts.Item item) {
        PlaybackControlView view = createButton(parent);
        bindShortcut(view, item);
        return view;
    }

    void bindShortcut(PlaybackControlView view, MpvScripts.Item button) {
        view.setText(button.title);
        view.setAlpha(button.enabled ? 1f : 0.5f);
        view.setContentDescription(button.enabled ? null : button.title + " · " + getContext().getString(R.string.mpv_script_disabled));
        view.setOnClickListener(v -> run(button));
        view.setOnLongClickListener(v -> {
            showManager(button.id);
            return true;
        });
    }

    private PlaybackControlView createButton(ViewGroup parent) {
        PlaybackControlView view = (PlaybackControlView) LayoutInflater.from(getContext()).inflate(R.layout.view_mpv_script_button, parent, false);
        view.setId(View.generateViewId());
        view.setNextFocusDownId(view.getId());
        return view;
    }

    private void updateVisibility(PlayerManager manager) {
        int engine = manager == null ? -1 : manager.getEngine();
        if (activeEngine != engine) {
            activeEngine = engine;
            refresh();
        }
        setVisibility(engine == PlayerSetting.ENGINE_MPV || engine == PlayerSetting.ENGINE_EXO ? VISIBLE : GONE);
    }

    public void showManager() {
        showManager(null);
    }

    private void showManager(String id) {
        FragmentActivity activity = activity();
        if (activity != null) PlaybackButtonsDialog.show(activity, id);
    }

    private void run(MpvScripts.Item item) {
        FragmentActivity activity = activity();
        PlayerManager manager = activity instanceof PlaybackActivity playback ? playback.getPlaybackPlayer() : null;
        if (manager == null) {
            Notify.show(activeEngine == PlayerSetting.ENGINE_MPV ? R.string.mpv_script_unavailable : R.string.exo_command_unavailable);
            return;
        }
        if (manager.getEngine() == PlayerSetting.ENGINE_MPV) {
            if (!manager.runMpvScript(item)) Notify.show(R.string.mpv_script_unavailable);
        } else if (manager.getEngine() == PlayerSetting.ENGINE_EXO) {
            ExoCommand.Result result = manager.runExoCommand(item, ((PlaybackActivity) activity).getPlaybackPlayerView());
            if (result == ExoCommand.Result.UNAVAILABLE) Notify.show(R.string.exo_command_unavailable);
            else if (result == ExoCommand.Result.UNSUPPORTED) Notify.show(R.string.exo_command_unsupported);
        }
    }
}
