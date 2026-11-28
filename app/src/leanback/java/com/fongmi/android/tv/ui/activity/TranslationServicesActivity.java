package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.core.view.OneShotPreDrawListener;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.ViewTranslationServicesBinding;
import com.fongmi.android.tv.player.audio.AudioTranslationService;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Service;
import com.fongmi.android.tv.ui.adapter.TranslationServiceAdapter;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.ui.custom.TranslationServiceAutoSort;
import com.fongmi.android.tv.ui.custom.TranslationServiceTabs;
import com.fongmi.android.tv.ui.dialog.TranslationServiceDialog;

public final class TranslationServicesActivity extends BaseActivity {

    private static final String AUDIO = "audio";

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
        binding = ViewTranslationServicesBinding.inflate(getLayoutInflater());
        binding.getRoot().setFitsSystemWindows(true);
        return binding;
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        TranslationServiceAdapter<Service> subtitles = TranslationServiceAdapter.subtitles(this::openService, this::startSorting);
        TranslationServiceAdapter<AudioTranslationService> audio = TranslationServiceAdapter.audio(this::openAudioService, this::startSorting);
        tabs = new TranslationServiceTabs(binding, subtitles, audio, selected -> onTabChanged());
        autoSort = new TranslationServiceAutoSort(binding, subtitles, audio, tabs::currentList);
        tabs.show(savedInstanceState == null ? getIntent().getBooleanExtra(AUDIO, false) : savedInstanceState.getBoolean(AUDIO));
        OneShotPreDrawListener.add(binding.pager, this::focusFirstService);
    }

    private void onTabChanged() {
        autoSort.cancel();
        if (moving != null) finishSorting(false);
        bindPageFocus();
    }

    private void bindPageFocus() {
        int listId = tabs.currentList().getId();
        binding.subtitleServices.setNextFocusDownId(listId);
        binding.audioServices.setNextFocusDownId(listId);
        View action = binding.toolbar.findViewById(R.id.autoSort);
        if (action == null) return;
        action.setNextFocusDownId(listId);
        binding.subtitleServices.setNextFocusUpId(R.id.autoSort);
        binding.audioServices.setNextFocusUpId(R.id.autoSort);
    }

    private void focusFirstService() {
        RecyclerView list = tabs.currentList();
        LinearLayoutManager layout = (LinearLayoutManager) list.getLayoutManager();
        RecyclerView.ViewHolder first = list.findViewHolderForAdapterPosition(layout.findFirstVisibleItemPosition());
        if (first != null) first.itemView.requestFocusFromTouch();
    }

    @Override
    protected void initEvent() {
        getSupportFragmentManager().setFragmentResultListener(TranslationServiceDialog.RESULT, this, (key, result) -> tabs.refreshStatus());
    }

    @Override
    protected void onResume() {
        super.onResume();
        tabs.refreshStatus();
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
    }

    private void startSorting(TranslationServiceAdapter<?> adapter) {
        autoSort.cancel();
        moving = adapter;
        autoSort.setEnabled(false);
        binding.sortHint.setVisibility(View.VISIBLE);
    }

    private void finishSorting(boolean save) {
        moving.finishMove(save);
        moving = null;
        autoSort.setEnabled(true);
        binding.sortHint.setVisibility(View.GONE);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int key = event.getKeyCode();
        if (confirmKey != 0 && confirmKey == key) {
            if (event.getAction() == KeyEvent.ACTION_UP) confirmKey = 0;
            return true;
        }
        if (moving == null) return super.dispatchKeyEvent(event);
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
