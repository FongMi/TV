package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.TypedArray;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;

import androidx.annotation.DrawableRes;
import androidx.annotation.IdRes;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.widget.LinearLayoutCompat;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.player.mpv.MpvScripts;
import com.fongmi.android.tv.setting.FullscreenControlLayout;
import com.fongmi.android.tv.setting.FullscreenControlLayout.Entry;
import com.fongmi.android.tv.ui.dialog.FullscreenControlDialog;
import com.fongmi.android.tv.utils.KeyUtil;
import com.fongmi.android.tv.utils.Util;
import com.github.catvod.utils.Prefers;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

public final class FullscreenControlsView extends LinearLayoutCompat implements SharedPreferences.OnSharedPreferenceChangeListener {

    private static final int LAYOUT_VOD = 0;
    private static final int LAYOUT_LIVE = 1;
    private static final int LAYOUT_CAST = 2;

    private final Map<String, FrameLayout> slots = new LinkedHashMap<>();
    private final List<Action> actions = new ArrayList<>();
    private final Runnable updateShortcuts = this::updateShortcuts;
    private final String layoutKey;
    private Map<String, MpvScripts.Item> scripts = Collections.emptyMap();
    private List<MpvScripts.Item> pendingScripts = Collections.emptyList();
    private PlaybackButtonsView commands;
    private View edit;
    private List<Entry> entries;
    private Consumer<List<Entry>> layoutListener;
    private Runnable iconModeListener;
    private Runnable shortcutsListener;
    private boolean iconMode;

    public FullscreenControlsView(Context context, AttributeSet attrs) {
        super(context, attrs);
        TypedArray a = context.obtainStyledAttributes(attrs, R.styleable.FullscreenControlsView);
        int layout = a.getInt(R.styleable.FullscreenControlsView_controlLayout, LAYOUT_VOD);
        a.recycle();
        layoutKey = switch (layout) {
            case LAYOUT_LIVE -> FullscreenControlLayout.LIVE_PREFERENCE_KEY;
            case LAYOUT_CAST -> FullscreenControlLayout.CAST_PREFERENCE_KEY;
            default -> FullscreenControlLayout.VOD_PREFERENCE_KEY;
        };
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        bindEditor();
        for (int i = 0; i < getChildCount(); i++) registerButton(getChildAt(i), i);
        loadLayout();
        updateDisplayMode();
    }

    private void bindEditor() {
        edit = findViewById(R.id.edit_controls);
        if (edit == null) return;
        edit.setOnClickListener(view -> FullscreenControlDialog.show(this));
        edit.setOnFocusChangeListener((view, focused) -> {
            if (!focused) view.setVisibility(GONE);
        });
        if (edit instanceof PlaybackControlView control) control.bindAction(Action.EDIT_CONTROLS);
    }

    private void registerButton(View button, int position) {
        if (button == edit) return;
        Action action = Action.find(button.getId());
        if (action == null) return;
        actions.add(action);
        wrapButton(action, button, position);
        if (button instanceof PlaybackControlView control) control.bindAction(action);
        if (button instanceof PlaybackButtonsView manager) {
            commands = manager;
            commands.setShortcutListener(this::onShortcutsChanged);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        Prefers.getPrefers().registerOnSharedPreferenceChangeListener(this);
        loadLayout();
        updateDisplayMode();
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(updateShortcuts);
        Prefers.getPrefers().unregisterOnSharedPreferenceChangeListener(this);
        super.onDetachedFromWindow();
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences preferences, String key) {
        if (key == null || layoutKey.equals(key)) loadLayout();
        if (key == null || FullscreenControlLayout.ICON_MODE_KEY.equals(key)) updateDisplayMode();
    }

    private void wrapButton(Action action, View button, int position) {
        LayoutParams params = (LayoutParams) button.getLayoutParams();
        removeViewAt(position);
        addSlot(action.name(), button, position, params);
    }

    private void addSlot(String key, View button, int position, LayoutParams params) {
        FrameLayout slot = new FrameLayout(getContext());
        LayoutParams slotParams = new LayoutParams(params.width, params.height, params.weight);
        slotParams.gravity = params.gravity;
        FrameLayout.LayoutParams buttonParams = new FrameLayout.LayoutParams(params.width, params.height);
        buttonParams.setMargins(params.leftMargin, params.topMargin, params.rightMargin, params.bottomMargin);
        if (params.isMarginRelative()) {
            buttonParams.setMarginStart(params.getMarginStart());
            buttonParams.setMarginEnd(params.getMarginEnd());
        }
        addView(slot, position, slotParams);
        slot.addView(button, buttonParams);
        slots.put(key, slot);
    }

    public View getButton(Action action) {
        return slots.get(action.name()).getChildAt(0);
    }

    public List<Entry> getEntries() {
        return new ArrayList<>(entries);
    }

    public List<Entry> getDefaultShortcutEntries() {
        List<Entry> shortcuts = new ArrayList<>(scripts.size());
        for (Map.Entry<String, MpvScripts.Item> entry : scripts.entrySet()) {
            String key = entry.getKey();
            MpvScripts.Item item = entry.getValue();
            shortcuts.add(new Entry(key, slots.get(key).getChildAt(0).getId(), item.title, true));
        }
        return shortcuts;
    }

    public void setShortcutsListener(@Nullable Runnable listener) {
        shortcutsListener = listener;
    }

    @Nullable
    public Entry findShortcut(String id) {
        String key = FullscreenControlLayout.scriptKey(id);
        for (Entry entry : entries) if (key.equals(entry.key())) return entry;
        return null;
    }

    public boolean setShortcutVisible(String id, boolean visible) {
        Entry entry = findShortcut(id);
        if (entry == null) return false;
        List<Entry> layout = getEntries();
        layout.set(layout.indexOf(entry), entry.withVisibility(visible));
        saveLayout(layout);
        return true;
    }

    public void setLayoutListener(@Nullable Consumer<List<Entry>> listener) {
        layoutListener = listener;
    }

    public void saveLayout(List<Entry> layout) {
        if (entries.equals(layout)) return;
        String previous = Prefers.getString(layoutKey);
        Prefers.put(layoutKey, FullscreenControlLayout.write(previous, layout));
        loadLayout();
    }

    public void resetLayout() {
        Prefers.remove(layoutKey);
        loadLayout();
    }

    public boolean isIconMode() {
        return iconMode;
    }

    public void setIconModeListener(@Nullable Runnable listener) {
        iconModeListener = listener;
    }

    public void setIconMode(boolean iconMode) {
        if (Prefers.getBoolean(FullscreenControlLayout.ICON_MODE_KEY) != iconMode) Prefers.put(FullscreenControlLayout.ICON_MODE_KEY, iconMode);
        updateDisplayMode();
    }

    private void updateDisplayMode() {
        boolean icons = Prefers.getBoolean(FullscreenControlLayout.ICON_MODE_KEY);
        if (iconMode == icons) return;
        iconMode = icons;
        if (edit instanceof PlaybackControlView control) control.setIconMode(icons);
        for (FrameLayout slot : slots.values()) {
            View button = slot.getChildAt(0);
            if (button instanceof PlaybackControlView control) control.setIconMode(icons);
            else if (button instanceof PlaybackButtonsView manager) manager.setIconMode(icons);
        }
        if (iconModeListener != null) iconModeListener.run();
    }

    private void onShortcutsChanged(List<MpvScripts.Item> items) {
        pendingScripts = items;
        removeCallbacks(updateShortcuts);
        post(updateShortcuts);
    }

    private void updateShortcuts() {
        Map<String, MpvScripts.Item> next = new LinkedHashMap<>();
        for (MpvScripts.Item item : pendingScripts) if (!item.automatic) next.put(FullscreenControlLayout.scriptKey(item.id), item);
        for (String key : scripts.keySet()) if (!next.containsKey(key)) removeView(slots.remove(key));
        scripts = next;
        for (Map.Entry<String, MpvScripts.Item> entry : scripts.entrySet()) bindShortcut(entry.getKey(), entry.getValue());
        loadLayout();
        if (shortcutsListener != null) shortcutsListener.run();
    }

    private void bindShortcut(String key, MpvScripts.Item item) {
        FrameLayout slot = slots.get(key);
        PlaybackControlView button;
        if (slot == null) {
            button = commands.createShortcut(this, item);
            addSlot(key, button, -1, (LayoutParams) button.getLayoutParams());
        } else {
            button = (PlaybackControlView) slot.getChildAt(0);
            commands.bindShortcut(button, item);
        }
        button.setIconMode(iconMode);
        button.setVisibility(commands.isShortcutAvailable(item) ? VISIBLE : GONE);
    }

    private void loadLayout() {
        List<Entry> layout = FullscreenControlLayout.read(Prefers.getString(layoutKey), defaultEntries());
        if (layout.equals(entries)) return;
        entries = layout;
        applyLayout();
        if (layoutListener != null) layoutListener.accept(getEntries());
    }

    private List<Entry> defaultEntries() {
        List<Entry> defaults = new ArrayList<>(slots.size());
        for (Action action : actions) defaults.add(new Entry(action.name(), action.id, getActionLabel(action), true));
        defaults.addAll(getDefaultShortcutEntries());
        return defaults;
    }

    private String getActionLabel(Action action) {
        int label = action == Action.COMMANDS ? commands.getManagerTitle() : action.label;
        return getContext().getString(label);
    }

    private void applyLayout() {
        boolean reordering = false;
        int offset = edit == null ? 0 : 1;
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            View slot = slots.get(entry.key());
            slot.setVisibility(entry.visible() ? VISIBLE : GONE);
            reordering = reordering || getChildAt(i + offset) != slot;
            if (reordering) slot.bringToFront();
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (super.dispatchKeyEvent(event)) return true;
        if (!KeyUtil.isActionDown(event) || !event.hasNoModifiers()) return false;
        if (KeyUtil.isLeftKey(event)) return moveShortcutFocus(FOCUS_LEFT);
        if (KeyUtil.isRightKey(event)) return moveShortcutFocus(FOCUS_RIGHT);
        return false;
    }

    private boolean moveShortcutFocus(int direction) {
        View target = findShortcutFocus(findFocus(), direction, true);
        if (target == null) return false;
        if (target != edit) return target.requestFocus(direction);
        edit.setVisibility(VISIBLE);
        if (edit.requestFocus(direction)) return true;
        edit.setVisibility(GONE);
        return false;
    }

    @Override
    public View focusSearch(View focused, int direction) {
        View target = findShortcutFocus(focused, direction, false);
        return target == null ? super.focusSearch(focused, direction) : target;
    }

    @Nullable
    private View findShortcutFocus(View focused, int direction, boolean revealEditor) {
        if (!Util.isLeanback() || (direction != FOCUS_LEFT && direction != FOCUS_RIGHT)) return null;
        List<View> focusable = getFocusTargets();
        int position = focusable.indexOf(focused);
        if (position < 0) return null;
        boolean forward = (direction == FOCUS_RIGHT) != (getLayoutDirection() == LAYOUT_DIRECTION_RTL);
        int next = position + (forward ? 1 : -1);
        if (revealEditor && next < 0 && edit != null && focused != edit) return edit;
        return focusable.get(Math.floorMod(next, focusable.size()));
    }

    public View getFocusTarget(@Nullable View preferred) {
        List<View> focusable = getFocusTargets();
        if (focusable.contains(preferred)) return preferred;
        for (View target : focusable) if (target != edit) return target;
        if (edit != null) edit.setVisibility(VISIBLE);
        return edit;
    }

    private List<View> getFocusTargets() {
        ArrayList<View> focusable = new ArrayList<>();
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == VISIBLE) child.addFocusables(focusable, FOCUS_FORWARD, FOCUSABLES_ALL);
        }
        return focusable;
    }

    public enum Action {
        EDIT_CONTROLS(R.id.edit_controls, R.string.control_customize, R.drawable.ic_setting_sort),
        EPISODES(R.id.episodes, R.string.detail_episode, R.drawable.ic_action_content),
        PARSE(R.id.parse, R.string.parse, R.drawable.ic_control_parse),
        PLAYER(R.id.player, R.string.player_engine, R.drawable.ic_control_player),
        DECODER(R.id.decoder, R.string.decoder_action, R.drawable.ic_control_decoder),
        SWITCH_SOURCE(R.id.switch_source, R.string.play_change, R.drawable.ic_control_change),
        RESET(R.id.reset, R.string.play_reset, R.drawable.ic_action_refresh),
        REPLAY(R.id.replay, R.string.play_replay, R.drawable.ic_control_replay),
        REPEAT(R.id.repeat, R.string.play_repeat, R.drawable.ic_control_repeat),
        SPEED(R.id.speed, R.string.play_speed, R.drawable.ic_control_speed),
        SCALE(R.id.scale, R.string.control_scale, R.drawable.ic_control_scale),
        TEXT(R.id.text, R.string.play_track_text, R.drawable.ic_control_subtitles),
        AUDIO(R.id.audio, R.string.play_track_audio, R.drawable.ic_action_audio),
        VIDEO(R.id.video, R.string.play_track_video, R.drawable.ic_browse_movie),
        DANMAKU(R.id.danmaku, R.string.danmaku, R.drawable.ic_control_danmaku_settings),
        EDITION(R.id.edition, R.string.play_edition, R.drawable.ic_control_edition),
        CHAPTER(R.id.chapter, R.string.play_chapter, R.drawable.ic_control_chapter),
        DISC_MENU(R.id.disc_menu, R.string.play_disc_menu, R.drawable.ic_control_disc),
        OPENING(R.id.opening, R.string.play_op, R.drawable.ic_control_opening),
        ENDING(R.id.ending, R.string.play_ed, R.drawable.ic_control_ending),
        TIMER(R.id.sleep_timer, R.string.play_timer, R.drawable.ic_control_timer),
        COMMANDS(R.id.commands, R.string.exo_command_buttons, R.drawable.ic_control_terminal),
        NEXT(R.id.next, R.string.play_next, R.drawable.ic_control_next),
        PREV(R.id.prev, R.string.play_prev, R.drawable.ic_control_previous),
        CONFIG(R.id.config, R.string.play_config, R.drawable.ic_action_setting),
        HOME(R.id.home, R.string.control_live_source, R.drawable.ic_browse_tv),
        LINE(R.id.line, R.string.control_live_line, R.drawable.ic_control_line),
        PLAY_PAUSE(R.id.playPause, R.string.pause, R.drawable.ic_control_play),
        INVERT(R.id.invert, R.string.play_invert, R.drawable.ic_control_invert),
        ACROSS(R.id.across, R.string.play_across, R.drawable.ic_control_across),
        CHANGE(R.id.change, R.string.play_change, R.drawable.ic_control_auto_line);

        @IdRes private final int id;
        @StringRes public final int label;
        @DrawableRes public final int icon;

        Action(@IdRes int id, @StringRes int label, @DrawableRes int icon) {
            this.id = id;
            this.label = label;
            this.icon = icon;
        }

        public boolean isToggle() {
            return this == REPEAT || this == INVERT || this == ACROSS || this == CHANGE;
        }

        boolean showsClickHint() {
            return switch (this) {
                case SCALE -> Util.isLeanback();
                case OPENING, ENDING, RESET, REPLAY, REPEAT, NEXT, PREV, LINE, PLAY_PAUSE, INVERT, ACROSS, CHANGE -> true;
                default -> false;
            };
        }

        @Nullable
        private static Action find(@IdRes int id) {
            for (Action action : values()) if (action.id == id) return action;
            return null;
        }
    }
}
