package com.fongmi.android.tv.ui.dialog;

import android.os.Parcelable;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.databinding.DialogPlaybackContentBinding;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.ui.activity.PlaybackActivity;

import java.util.Objects;

public final class PlaybackContentDialog {

    public static final int SUBTITLE = 0;
    public static final int DANMAKU = 1;

    private static final String TAG = "playback_content";
    private int type;

    public static PlaybackContentDialog create() {
        return new PlaybackContentDialog();
    }

    public PlaybackContentDialog type(int type) {
        this.type = type;
        return this;
    }

    public void show(FragmentActivity activity) {
        if (!(activity instanceof PlaybackActivity)) return;
        FragmentManager manager = activity.getSupportFragmentManager();
        if (manager.isStateSaved() || manager.getFragments().stream().anyMatch(Sheet.class::isInstance)) return;
        State state = new ViewModelProvider(activity).get(State.class);
        state.tab = type;
        Sheet next = PlaybackDialog.usesSideSheet(activity) ? new SideSheet() : new BottomSheet();
        next.showNow(manager, TAG);
    }

    private abstract static class Sheet extends PlaybackSheetDialog {

        private DialogPlaybackContentBinding binding;
        private PlaybackContentPanel panel;

        @Override
        protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
            return binding = DialogPlaybackContentBinding.inflate(inflater, container, false);
        }

        @Override
        protected boolean limitsHeightToHalf() {
            return true;
        }

        @Override
        protected boolean usesSideSheet() {
            return PlaybackDialog.usesSideSheet(requireActivity());
        }

        @Override
        protected boolean updatesSheetPresentation() {
            return true;
        }

        @Override
        protected void initView() {
            panel = new PlaybackContentPanel(binding, (PlaybackActivity) requireActivity());
            panel.bind();
        }

        @Override
        public void onResume() {
            super.onResume();
            if (panel != null) panel.start();
        }

        @Override
        public void onPause() {
            if (panel != null) panel.stop();
            super.onPause();
        }

        @Override
        public void onDestroyView() {
            if (panel != null) panel.release();
            panel = null;
            binding = null;
            super.onDestroyView();
        }
    }

    public static final class BottomSheet extends Sheet {
    }

    public static final class SideSheet extends Sheet {
    }

    public static final class State extends ViewModel {

        final Parcelable[] scroll = new Parcelable[2];
        final String[] keyword = {"", ""};
        final boolean[] follow = {true, true};
        boolean hintShown;
        String media;
        int tab;

        void prepare(PlayerManager player) {
            String current = player.getKey() + "\n" + player.getUrl();
            if (Objects.equals(media, current)) return;
            media = current;
            for (int i = 0; i < scroll.length; i++) {
                scroll[i] = null;
                keyword[i] = "";
                follow[i] = true;
            }
        }
    }
}
