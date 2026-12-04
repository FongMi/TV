package com.fongmi.android.tv.ui.fragment;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.databinding.ViewTranslationServicesBinding;
import com.fongmi.android.tv.event.ConfigEvent;
import com.fongmi.android.tv.player.audio.AudioTranslationService;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Service;
import com.fongmi.android.tv.ui.activity.TranslationServicesActivity;
import com.fongmi.android.tv.ui.adapter.TranslationServiceAdapter;
import com.fongmi.android.tv.ui.base.BaseFragment;
import com.fongmi.android.tv.ui.custom.TranslationServiceAutoSort;
import com.fongmi.android.tv.ui.custom.TranslationServiceTabs;
import com.fongmi.android.tv.ui.dialog.TranslationServiceDialog;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

public final class TranslationServicesFragment extends BaseFragment {

    private static final String AUDIO = "audio";

    private ViewTranslationServicesBinding binding;
    private TranslationServiceAutoSort autoSort;
    private ItemTouchHelper touchHelper;
    private ServiceDrag dragSorting;
    private TranslationServiceTabs tabs;
    private boolean showAudio;

    public static TranslationServicesFragment newInstance() {
        return newInstance(false);
    }

    public static TranslationServicesFragment newInstance(boolean audio) {
        TranslationServicesFragment fragment = new TranslationServicesFragment();
        Bundle arguments = new Bundle();
        arguments.putBoolean(AUDIO, audio);
        fragment.setArguments(arguments);
        return fragment;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Bundle state = savedInstanceState == null ? getArguments() : savedInstanceState;
        showAudio = state != null && state.getBoolean(AUDIO);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = ViewTranslationServicesBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        TranslationServiceAdapter<Service> subtitles = TranslationServiceAdapter.subtitles(this::openService, null);
        TranslationServiceAdapter<AudioTranslationService> audio = TranslationServiceAdapter.audio(this::openAudioService, null);
        tabs = new TranslationServiceTabs(binding, subtitles, audio, this::onTabChanged);
        autoSort = new TranslationServiceAutoSort(binding, subtitles, audio, tabs::currentList);
        dragSorting = new ServiceDrag();
        touchHelper = new ItemTouchHelper(dragSorting);
        tabs.show(showAudio);
        if (requireActivity() instanceof TranslationServicesActivity activity) {
            binding.toolbar.setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material);
            binding.toolbar.setNavigationContentDescription(androidx.appcompat.R.string.abc_action_bar_up_description);
            binding.toolbar.setNavigationOnClickListener(view -> activity.finish());
        }
    }

    @Override
    protected void initEvent() {
        EventBus.getDefault().register(this);
        getChildFragmentManager().setFragmentResultListener(TranslationServiceDialog.RESULT, getViewLifecycleOwner(), (key, result) -> refreshServices());
    }

    private void openService(Service service) {
        autoSort.cancel();
        TranslationServiceDialog.show(getChildFragmentManager(), service);
    }

    private void openAudioService(AudioTranslationService service) {
        autoSort.cancel();
        TranslationServiceDialog.show(getChildFragmentManager(), service);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean(AUDIO, showAudio);
    }

    private void onTabChanged(boolean audio) {
        showAudio = audio;
        autoSort.cancel();
        dragSorting.finishDrag();
        touchHelper.attachToRecyclerView(tabs.currentList());
        autoSort.refreshAvailability();
    }

    private final class ServiceDrag extends ItemTouchHelper.SimpleCallback {

        @Nullable private TranslationServiceAdapter<?> dragging;
        private boolean moved;

        private ServiceDrag() {
            super(ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0);
        }

        @Override
        public int getMovementFlags(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder holder) {
            if (holder.getBindingAdapter() instanceof TranslationServiceAdapter<?> adapter && !adapter.canReorder()) return 0;
            return super.getMovementFlags(recyclerView, holder);
        }

        @Override
        public void onSelectedChanged(@Nullable RecyclerView.ViewHolder holder, int actionState) {
            super.onSelectedChanged(holder, actionState);
            if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && holder != null && holder.getBindingAdapter() instanceof TranslationServiceAdapter<?> adapter) {
                dragging = adapter;
                autoSort.cancel();
                autoSort.setEnabled(false);
                binding.pager.requestDisallowInterceptTouchEvent(true);
            } else {
                finishDrag();
            }
        }

        @Override
        public boolean onMove(@NonNull RecyclerView view, @NonNull RecyclerView.ViewHolder item, @NonNull RecyclerView.ViewHolder target) {
            if (dragging == null || item.getBindingAdapter() != dragging || target.getBindingAdapter() != dragging) return false;
            boolean changed = dragging.moveItem(item.getBindingAdapterPosition(), target.getBindingAdapterPosition());
            moved |= changed;
            return changed;
        }

        @Override
        public void onSwiped(@NonNull RecyclerView.ViewHolder holder, int direction) {
        }

        private void finishDrag() {
            TranslationServiceAdapter<?> adapter = dragging;
            if (adapter == null) return;
            if (moved) {
                adapter.saveOrder();
                App.post(adapter::refreshStatus);
            }
            dragging = null;
            moved = false;
            binding.pager.requestDisallowInterceptTouchEvent(false);
            autoSort.setEnabled(true);
        }

        private void cancelDrag() {
            moved = false;
            finishDrag();
        }
    }

    private void refreshServices() {
        if (tabs == null || isHidden() || dragSorting.dragging != null) return;
        tabs.refresh();
        autoSort.refreshAvailability();
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        if (hidden && autoSort != null) autoSort.cancel();
        else if (!hidden) refreshServices();
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshServices();
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onConfigEvent(ConfigEvent event) {
        if (!event.isVod() || tabs == null) return;
        autoSort.cancel();
        dragSorting.cancelDrag();
        refreshServices();
    }

    @Override
    public void onStop() {
        if (autoSort != null) autoSort.cancel();
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        EventBus.getDefault().unregister(this);
        if (autoSort != null) autoSort.cancel();
        if (dragSorting != null) dragSorting.finishDrag();
        if (touchHelper != null) touchHelper.attachToRecyclerView(null);
        if (tabs != null) tabs.release();
        touchHelper = null;
        dragSorting = null;
        tabs = null;
        autoSort = null;
        binding = null;
        super.onDestroyView();
    }
}
