package com.fongmi.android.tv.ui.dialog;

import android.content.res.Configuration;
import android.os.Bundle;
import android.text.Layout;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.LayoutRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.OneShotPreDrawListener;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.LiveConfig;
import com.fongmi.android.tv.bean.Channel;
import com.fongmi.android.tv.bean.Config;
import com.fongmi.android.tv.bean.Live;
import com.fongmi.android.tv.databinding.DialogHistoryBinding;
import com.fongmi.android.tv.databinding.DialogLivePlaybackSideBinding;
import com.fongmi.android.tv.impl.ConfigListener;
import com.fongmi.android.tv.impl.LiveListener;
import com.fongmi.android.tv.ui.custom.SpaceItemDecoration;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.sidesheet.SideSheetDialog;

import java.util.ArrayList;
import java.util.List;

public final class LivePlaybackListDialog extends BaseListSheetDialog {

    private static final String TAG = "live_playback_list";
    private static final String KIND = "kind";
    private static final String BOTTOM_ROW = "bottom_row";

    private enum Kind { SITE, CONFIG, LINE }

    private RecyclerView recycler;
    private int contentWidth;

    public static boolean canShowSideSheet(FragmentActivity activity) {
        return PlaybackDialog.usesSideSheet(activity);
    }

    public static boolean canShowLines(FragmentActivity activity) {
        return canShowSideSheet(activity) || isPortrait(activity);
    }

    private static boolean isPortrait(FragmentActivity activity) {
        return Util.isMobile() && activity.getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT && !activity.isInPictureInPictureMode();
    }

    public static void showSites(FragmentActivity activity) {
        show(activity, Kind.SITE, 0);
    }

    public static void showConfigs(FragmentActivity activity) {
        show(activity, Kind.CONFIG, 0);
    }

    public static void showLines(FragmentActivity activity, @LayoutRes int bottomRow) {
        show(activity, Kind.LINE, bottomRow);
    }

    private static void show(FragmentActivity activity, Kind kind, @LayoutRes int bottomRow) {
        FragmentManager manager = activity.getSupportFragmentManager();
        if (manager.isStateSaved() || manager.findFragmentByTag(TAG) != null) return;
        Bundle args = new Bundle();
        args.putString(KIND, kind.name());
        args.putInt(BOTTOM_ROW, bottomRow);
        LivePlaybackListDialog dialog = new LivePlaybackListDialog();
        dialog.setArguments(args);
        dialog.showNow(manager, TAG);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        if (!isSideSheet()) {
            DialogHistoryBinding binding = DialogHistoryBinding.inflate(inflater, container, false);
            recycler = binding.getRoot();
            return binding;
        }
        DialogLivePlaybackSideBinding binding = DialogLivePlaybackSideBinding.inflate(inflater, container, false);
        recycler = binding.getRoot();
        return binding;
    }

    @Override
    protected boolean usesSideSheet() {
        return canShowSideSheet(requireActivity());
    }

    private boolean isSideSheet() {
        return requireDialog() instanceof SideSheetDialog;
    }

    @Override
    protected int getSideSheetWidth(View host) {
        return Math.min(contentWidth, host.getWidth() / 3);
    }

    @Override
    protected void initView() {
        Kind kind = Kind.valueOf(requireArguments().getString(KIND));
        if (requireDialog() instanceof BottomSheetDialog bottomSheet) {
            if (kind != Kind.LINE || !isPortrait(requireActivity()) || requireArguments().getInt(BOTTOM_ROW) == 0) {
                dismissAllowingStateLoss();
                return;
            }
            bottomSheet.getBehavior().setDraggable(false);
        }
        switch (kind) {
            case SITE -> bindSites();
            case CONFIG -> bindConfigs();
            case LINE -> bindLines();
        }
    }

    private void bindSites() {
        LiveListener listener = (LiveListener) requireActivity();
        List<Choice> choices = new ArrayList<>();
        for (Live item : LiveConfig.get().getLives()) choices.add(new Choice(item.getName(), () -> listener.setLive(item)));
        bind(choices, LiveConfig.getHomeIndex());
    }

    private void bindConfigs() {
        ConfigListener listener = (ConfigListener) requireActivity();
        List<Config> configs = Config.getAll(1);
        List<Choice> choices = new ArrayList<>();
        for (Config item : configs) choices.add(new Choice(item.getDesc(), () -> listener.setConfig(item)));
        bind(choices, configs.indexOf(LiveConfig.get().getConfig()));
    }

    private void bindLines() {
        LineListener listener = (LineListener) requireActivity();
        Channel channel = listener.getLiveChannel();
        if (channel == null || channel.getUrls().size() < 2) {
            dismissAllowingStateLoss();
            return;
        }
        List<Choice> choices = new ArrayList<>();
        for (int i = 0; i < channel.getUrls().size(); i++) {
            int position = i;
            choices.add(new Choice(channel.getLine(position), () -> listener.selectLiveLine(channel, position)));
        }
        bind(choices, channel.getIndex());
    }

    private void bind(List<Choice> choices, int selected) {
        if (choices.isEmpty()) {
            dismissAllowingStateLoss();
            return;
        }
        recycler.setItemAnimator(null);
        if (isSideSheet()) {
            contentWidth = measureContent(choices);
            if (Util.isLeanback()) recycler.addItemDecoration(new SpaceItemDecoration(1, 8));
        } else {
            recycler.addItemDecoration(new SpaceItemDecoration(1, 12));
        }
        recycler.setAdapter(new ChoiceAdapter(choices, selected));
        selectRow(selected >= 0 && selected < choices.size() ? selected : 0);
    }

    private void selectRow(int position) {
        RecyclerView list = recycler;
        list.scrollToPosition(position);
        if (Util.isLeanback()) OneShotPreDrawListener.add(list, () -> {
            RecyclerView.ViewHolder holder = list.findViewHolderForAdapterPosition(position);
            if (holder != null) holder.itemView.requestFocus();
        });
    }

    private int measureContent(List<Choice> choices) {
        TextView row = inflateRow(recycler);
        ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) row.getLayoutParams();
        int insets = recycler.getPaddingStart() + recycler.getPaddingEnd() + row.getCompoundPaddingStart() + row.getCompoundPaddingEnd() + params.getMarginStart() + params.getMarginEnd();
        int width = getResources().getDimensionPixelSize(R.dimen.live_playback_list_min_width);
        for (Choice choice : choices) width = Math.max(width, (int) Math.ceil(Layout.getDesiredWidth(choice.label(), row.getPaint())) + insets);
        return width;
    }

    private TextView inflateRow(ViewGroup parent) {
        int layout = isSideSheet() ? R.layout.adapter_live_playback_choice : requireArguments().getInt(BOTTOM_ROW);
        return (TextView) LayoutInflater.from(parent.getContext()).inflate(layout, parent, false);
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (getView() == null) return;
        requireView().post(this::dismissInvalidSheet);
    }

    private void dismissInvalidSheet() {
        if (!isAdded() || getDialog() == null) return;
        if (isSideSheet() ? !canShowSideSheet(requireActivity()) : !isPortrait(requireActivity())) dismissAllowingStateLoss();
    }

    @Override
    public void onDestroyView() {
        recycler = null;
        super.onDestroyView();
    }

    private record Choice(String label, Runnable action) {}

    private final class ChoiceAdapter extends RecyclerView.Adapter<ChoiceHolder> {

        private final List<Choice> choices;
        private final int selected;

        ChoiceAdapter(List<Choice> choices, int selected) {
            this.choices = choices;
            this.selected = selected;
        }

        @Override
        public int getItemCount() {
            return choices.size();
        }

        @NonNull
        @Override
        public ChoiceHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            TextView row = inflateRow(parent);
            row.getLayoutParams().width = ViewGroup.LayoutParams.MATCH_PARENT;
            row.setNextFocusUpId(View.NO_ID);
            row.setNextFocusDownId(View.NO_ID);
            return new ChoiceHolder(row);
        }

        @Override
        public void onBindViewHolder(@NonNull ChoiceHolder holder, int position) {
            Choice choice = choices.get(position);
            holder.row.setText(choice.label());
            holder.row.setSelected(position == selected);
            holder.row.setOnClickListener(view -> {
                dismiss();
                choice.action().run();
            });
        }
    }

    private static final class ChoiceHolder extends RecyclerView.ViewHolder {

        private final TextView row;

        ChoiceHolder(TextView row) {
            super(row);
            this.row = row;
        }
    }

    public interface LineListener {
        @Nullable Channel getLiveChannel();
        void selectLiveLine(Channel channel, int position);
    }
}
