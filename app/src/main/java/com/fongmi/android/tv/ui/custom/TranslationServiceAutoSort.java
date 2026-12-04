package com.fongmi.android.tv.ui.custom;

import android.view.MenuItem;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.ViewTranslationServicesBinding;
import com.fongmi.android.tv.player.audio.AudioTranslationProbe;
import com.fongmi.android.tv.player.audio.AudioTranslationService;
import com.fongmi.android.tv.player.subtitle.SubtitleTranslationProbe;
import com.fongmi.android.tv.setting.AudioTranslationSetting;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Service;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.ServiceOption;
import com.fongmi.android.tv.ui.adapter.TranslationServiceAdapter;
import com.fongmi.android.tv.utils.Notify;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

public final class TranslationServiceAutoSort {

    private final ViewTranslationServicesBinding binding;
    private final TranslationServiceAdapter<Service> subtitles;
    private final TranslationServiceAdapter<AudioTranslationService> audio;
    private final Supplier<RecyclerView> currentList;
    private final MenuItem action;
    @Nullable private final TextView actionView;
    @Nullable private Run<?> active;

    public TranslationServiceAutoSort(ViewTranslationServicesBinding binding, TranslationServiceAdapter<Service> subtitles, TranslationServiceAdapter<AudioTranslationService> audio, Supplier<RecyclerView> currentList) {
        this.binding = binding;
        this.subtitles = subtitles;
        this.audio = audio;
        this.currentList = currentList;
        action = binding.toolbar.getMenu().findItem(R.id.autoSort);
        actionView = (TextView) action.getActionView();
        if (actionView != null) actionView.setOnClickListener(view -> onClick(action));
        binding.toolbar.setOnMenuItemClickListener(this::onClick);
    }

    public void setEnabled(boolean enabled) {
        action.setEnabled(enabled);
        if (actionView != null) actionView.setEnabled(enabled);
    }

    public void refreshAvailability() {
        action.setVisible(canReorder());
    }

    private boolean canReorder() {
        return currentList.get().getAdapter() == audio ? audio.canReorder() : subtitles.canReorder();
    }

    private boolean onClick(MenuItem item) {
        if (item.getItemId() != R.id.autoSort) return false;
        if (!canReorder()) return true;
        if (active != null) cancel();
        else if (currentList.get().getAdapter() == audio) startAudio();
        else startSubtitles();
        return true;
    }

    private void startSubtitles() {
        List<ServiceOption> options = SubtitleTranslationSetting.getOptions();
        List<ServiceOption> ready = options.stream().filter(ServiceOption::isReady).toList();
        if (ready.isEmpty()) {
            Notify.show(R.string.translation_no_service);
            return;
        }
        Run<Service> run = new Run<>(Service.class, subtitles, timings -> SubtitleTranslationSetting.applyProbeOrder(options, timings));
        activate(run);
        String language = SubtitleTranslationSetting.getTargetLanguage();
        for (ServiceOption option : ready) startSubtitleProbe(run, option, language);
    }

    private void startSubtitleProbe(Run<Service> run, ServiceOption option, String language) {
        SubtitleTranslationProbe probe = new SubtitleTranslationProbe();
        startProbe(run, option.service(), () -> probe.run(option.config(), language).elapsedNanos(), probe::cancel);
    }

    private void startAudio() {
        List<AudioTranslationSetting.ServiceOption> options = AudioTranslationSetting.getOptions();
        List<AudioTranslationSetting.ServiceOption> ready = options.stream().filter(AudioTranslationSetting.ServiceOption::isReady).toList();
        if (ready.isEmpty()) {
            Notify.show(R.string.audio_translation_enable_service);
            return;
        }
        Run<AudioTranslationService> run = new Run<>(AudioTranslationService.class, audio, timings -> AudioTranslationSetting.applyProbeOrder(options, timings));
        activate(run);
        String language = AudioTranslationSetting.getTargetLanguage();
        for (AudioTranslationSetting.ServiceOption option : ready) startAudioProbe(run, option.selection("en").withTargetLanguage(language));
    }

    private void startAudioProbe(Run<AudioTranslationService> run, AudioTranslationService.Selection selection) {
        AudioTranslationProbe probe = new AudioTranslationProbe(binding.getRoot().getResources());
        startProbe(run, selection.service(), () -> probe.measureLatency(selection), probe::cancel);
    }

    private void activate(Run<?> run) {
        active = run;
        updateAction();
    }

    private <T extends Enum<T>> void startProbe(Run<T> run, T service, LongSupplier probe, Runnable cancel) {
        run.pending.put(service, cancel);
        run.adapter.setProbing(service, true);
        new Thread(() -> runProbe(run, service, probe), "Translation service speed test").start();
    }

    private <T extends Enum<T>> void runProbe(Run<T> run, T service, LongSupplier probe) {
        long elapsed = probe.getAsLong();
        App.post(() -> onResult(run, service, elapsed));
    }

    private <T extends Enum<T>> void onResult(Run<T> run, T service, long elapsed) {
        if (active != run) return;
        run.pending.remove(service);
        run.adapter.setProbing(service, false);
        if (elapsed > 0) run.timings.put(service, elapsed);
        if (run.pending.isEmpty()) finish(run);
    }

    private <T extends Enum<T>> void finish(Run<T> run) {
        reset();
        if (run.timings.isEmpty()) Notify.show(R.string.translation_auto_sort_failed);
        else if (!run.applyOrder.test(run.timings)) Notify.show(R.string.translation_auto_sort_changed);
        else showOrder(run.adapter);
    }

    private void showOrder(TranslationServiceAdapter<?> adapter) {
        adapter.reloadOrder();
        RecyclerView list = currentList.get();
        if (list.getAdapter() == adapter) list.scrollToPosition(0);
        Notify.show(R.string.translation_auto_sort_done);
    }

    public void cancel() {
        Run<?> run = active;
        if (run == null) return;
        reset();
        run.cancel();
    }

    private void reset() {
        active = null;
        updateAction();
    }

    private void updateAction() {
        int title = active == null ? R.string.translation_auto_sort : R.string.translation_stop_test;
        action.setTitle(title);
        if (actionView != null) actionView.setText(title);
    }

    private static final class Run<T extends Enum<T>> {

        private final TranslationServiceAdapter<T> adapter;
        private final Predicate<Map<T, Long>> applyOrder;
        private final EnumMap<T, Runnable> pending;
        private final EnumMap<T, Long> timings;

        private Run(Class<T> type, TranslationServiceAdapter<T> adapter, Predicate<Map<T, Long>> applyOrder) {
            this.adapter = adapter;
            this.applyOrder = applyOrder;
            pending = new EnumMap<>(type);
            timings = new EnumMap<>(type);
        }

        private void cancel() {
            pending.forEach(this::cancelProbe);
            pending.clear();
        }

        private void cancelProbe(T service, Runnable cancel) {
            adapter.setProbing(service, false);
            cancel.run();
        }
    }
}
