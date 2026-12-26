package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.core.view.OneShotPreDrawListener;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.ViewTranslationServicesBinding;
import com.fongmi.android.tv.event.ConfigEvent;
import com.fongmi.android.tv.player.audio.AudioTranslationService;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Service;
import com.fongmi.android.tv.ui.adapter.TranslationServiceAdapter;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.ui.custom.SettingsTabs;
import com.fongmi.android.tv.ui.custom.TranslationServiceAutoSort;
import com.fongmi.android.tv.ui.custom.TranslationServiceTabs;
import com.fongmi.android.tv.ui.dialog.TranslationServiceDialog;

import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

public final class TranslationServicesActivity extends BaseActivity {

    private static final String AUDIO = "audio";
    private static final String FOCUSED_SERVICE = "focusedService";

    private ViewTranslationServicesBinding binding;
    private TranslationServiceAutoSort autoSort;
    private TranslationServiceTabs tabs;
    @Nullable private TranslationServiceAdapter<?> moving;
    private int confirmKey;

    public static void start(Activity activity) {
        start(activity, false);
    }

    public static void start(Activity activity, boolean audio) {
        activity.startActivity(new Intent(activity, TranslationServicesActivity.class).putExtra(AUDIO, audio));
    }

    @Override
    protected ViewBinding getBinding() {
        return binding = ViewTranslationServicesBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        TranslationServiceAdapter<Service> subtitles = TranslationServiceAdapter.subtitles(this::openService, this::startSorting);
        TranslationServiceAdapter<AudioTranslationService> audio = TranslationServiceAdapter.audio(this::openAudioService, this::startSorting);
        tabs = new TranslationServiceTabs(binding, subtitles, audio, selected -> onTabChanged());
        autoSort = new TranslationServiceAutoSort(binding, subtitles, audio, tabs::currentList);
        tabs.show(savedInstanceState == null ? getIntent().getBooleanExtra(AUDIO, false) : savedInstanceState.getBoolean(AUDIO));
        focusService(getFocusPosition(savedInstanceState));
    }

    private void onTabChanged() {
        autoSort.cancel();
        if (moving != null) finishSorting(false);
        autoSort.refreshAvailability();
        bindSortFocus();
        if (binding.pager.isLaidOut()) focusService(0);
    }

    private void bindSortFocus() {
        View action = binding.toolbar.findViewById(R.id.autoSort);
        if (action != null) action.setNextFocusDownId(tabs.currentList().getId());
    }

    private int getFocusPosition(@Nullable Bundle state) {
        long id = state == null ? RecyclerView.NO_ID : state.getLong(FOCUSED_SERVICE, RecyclerView.NO_ID);
        if (id == RecyclerView.NO_ID) return 0;
        RecyclerView.Adapter<?> adapter = tabs.currentList().getAdapter();
        for (int i = 0; i < adapter.getItemCount(); i++) if (adapter.getItemId(i) == id) return i;
        return 0;
    }

    private void focusService(int position) {
        RecyclerView list = tabs.currentList();
        list.scrollToPosition(position);
        OneShotPreDrawListener.add(list, () -> requestServiceFocus(list, position));
    }

    private void requestServiceFocus(RecyclerView list, int position) {
        if (list != tabs.currentList()) return;
        RecyclerView.ViewHolder holder = list.findViewHolderForAdapterPosition(position);
        if (holder != null) holder.itemView.requestFocusFromTouch();
    }

    @Override
    protected void initEvent() {
        getSupportFragmentManager().setFragmentResultListener(TranslationServiceDialog.RESULT, this, (key, result) -> tabs.refresh());
    }

    @Override
    protected void onResume() {
        super.onResume();
        tabs.refresh();
        autoSort.refreshAvailability();
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onConfigEvent(ConfigEvent event) {
        if (!event.isVod() || tabs == null) return;
        autoSort.cancel();
        if (moving != null) finishSorting(false);
        tabs.refresh();
        autoSort.refreshAvailability();
    }

    @Override
    protected void onStop() {
        if (moving != null) finishSorting(false);
        autoSort.cancel();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (tabs != null) tabs.release();
        super.onDestroy();
    }

    private void openService(Service service) {
        autoSort.cancel();
        TranslationServiceDialog.show(getSupportFragmentManager(), service);
    }

    private void openAudioService(AudioTranslationService service) {
        autoSort.cancel();
        TranslationServiceDialog.show(getSupportFragmentManager(), service);
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean(AUDIO, tabs.isAudio());
        RecyclerView list = tabs.currentList();
        View focus = list.getFocusedChild();
        if (focus != null) state.putLong(FOCUSED_SERVICE, list.getChildItemId(focus));
    }

    private void startSorting(TranslationServiceAdapter<?> adapter) {
        autoSort.cancel();
        moving = adapter;
        autoSort.setEnabled(false);
    }

    private void finishSorting(boolean save) {
        moving.finishMove(save);
        moving = null;
        autoSort.setEnabled(true);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int key = event.getKeyCode();
        if (confirmKey != 0 && confirmKey == key) {
            if (event.getAction() == KeyEvent.ACTION_UP) confirmKey = 0;
            return true;
        }
        if (moving == null) return dispatchBrowseKeyEvent(event);
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (event.getAction() == KeyEvent.ACTION_DOWN) moveWithRemote(key);
                return true;
            }
            case KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                return true;
            }
            case KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> {
                if (event.getAction() == KeyEvent.ACTION_UP) return super.dispatchKeyEvent(event);
                if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                    confirmKey = key;
                    finishSorting(true);
                }
                return true;
            }
            default -> {
                return super.dispatchKeyEvent(event);
            }
        }
    }

    private boolean dispatchBrowseKeyEvent(KeyEvent event) {
        if (SettingsTabs.onKey(binding.serviceTabs, binding.pager, event)) return true;
        if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP && event.getAction() == KeyEvent.ACTION_DOWN && focusSortFromList()) return true;
        return super.dispatchKeyEvent(event);
    }

    private boolean focusSortFromList() {
        View focused = getCurrentFocus();
        if (focused == null) return false;
        RecyclerView.ViewHolder holder = tabs.currentList().findContainingViewHolder(focused);
        if (holder == null || holder.getBindingAdapterPosition() != 0) return false;
        View action = binding.toolbar.findViewById(R.id.autoSort);
        return action != null && action.requestFocus();
    }

    private void moveWithRemote(int key) {
        int position = moving.moveSelection(key == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1);
        if (position != RecyclerView.NO_POSITION) tabs.currentList().scrollToPosition(position);
    }

    @Override
    protected void onBackInvoked() {
        if (moving != null) finishSorting(false);
        else super.onBackInvoked();
    }
}
