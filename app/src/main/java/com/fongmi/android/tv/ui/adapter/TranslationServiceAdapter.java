package com.fongmi.android.tv.ui.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.ItemTranslationServiceBinding;
import com.fongmi.android.tv.player.audio.AudioTranslationService;
import com.fongmi.android.tv.setting.AudioTranslationSetting;
import com.fongmi.android.tv.setting.SubtitleServiceSetting;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Service;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.Util;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

public final class TranslationServiceAdapter<T extends Enum<T>> extends RecyclerView.Adapter<TranslationServiceAdapter.ViewHolder> {

    private static final Object STATUS = new Object();

    private final List<T> services = new ArrayList<>();
    private final EnumMap<T, Status> statuses;
    private final EnumSet<T> probing;
    private final Supplier<List<Option<T>>> options;
    private final ToIntFunction<T> label;
    private final BooleanSupplier configuredOrder;
    @Nullable private final Consumer<List<T>> save;
    private final Consumer<T> open;
    @Nullable private final Consumer<TranslationServiceAdapter<?>> sort;
    @Nullable private T moving;
    private int originalPosition;

    public static TranslationServiceAdapter<Service> subtitles(Consumer<Service> open, @Nullable Consumer<TranslationServiceAdapter<?>> sort) {
        return new TranslationServiceAdapter<>(Service.class,
                () -> SubtitleTranslationSetting.getOptions().stream().map(option -> new Option<>(option.service(), option.enabled(), option.isReady())).toList(),
                service -> service.label, SubtitleTranslationSetting::usesConfiguredOrder, SubtitleTranslationSetting::putPriority, open, sort);
    }

    public static TranslationServiceAdapter<AudioTranslationService> audio(Consumer<AudioTranslationService> open, @Nullable Consumer<TranslationServiceAdapter<?>> sort) {
        return new TranslationServiceAdapter<>(AudioTranslationService.class,
                () -> AudioTranslationSetting.getOptions().stream().map(option -> new Option<>(option.service(), option.enabled(), option.isReady())).toList(),
                service -> service.label, AudioTranslationSetting::usesConfiguredOrder, AudioTranslationSetting::putPriority, open, sort);
    }

    public static TranslationServiceAdapter<SubtitleServiceSetting.Service> subtitleSources(Consumer<SubtitleServiceSetting.Service> open) {
        return new TranslationServiceAdapter<>(SubtitleServiceSetting.Service.class,
                () -> SubtitleServiceSetting.getOptions().stream().map(option -> new Option<>(option.service(), option.enabled(), option.isReady())).toList(),
                service -> service.label, () -> false, null, open, null);
    }

    private TranslationServiceAdapter(Class<T> type, Supplier<List<Option<T>>> options, ToIntFunction<T> label, BooleanSupplier configuredOrder, @Nullable Consumer<List<T>> save,
                                      Consumer<T> open, @Nullable Consumer<TranslationServiceAdapter<?>> sort) {
        this.options = options;
        this.label = label;
        this.configuredOrder = configuredOrder;
        this.save = save;
        this.open = open;
        this.sort = sort;
        statuses = new EnumMap<>(type);
        probing = EnumSet.noneOf(type);
        setHasStableIds(true);
        List<Option<T>> current = options.get();
        for (Option<T> option : current) services.add(option.service());
        updateStatuses(current);
    }

    public void refreshStatus() {
        updateStatuses(options.get());
    }

    public void setProbing(T service, boolean running) {
        boolean changed = running ? probing.add(service) : probing.remove(service);
        int position = indexOf(service);
        if (changed && position >= 0) notifyItemChanged(position, STATUS);
    }

    public void reloadOrder() {
        List<Option<T>> current = options.get();
        List<T> order = current.stream().map(Option::service).toList();
        removeMissingServices(order);
        for (int i = 0; i < order.size(); i++) putService(order.get(i), i);
        updateStatuses(current);
    }

    private void removeMissingServices(List<T> order) {
        for (int i = services.size() - 1; i >= 0; i--) {
            T service = services.get(i);
            if (!order.contains(service)) removeService(service, i);
        }
    }

    private void removeService(T service, int position) {
        if (moving == service) moving = null;
        statuses.remove(service);
        probing.remove(service);
        services.remove(position);
        notifyItemRemoved(position);
    }

    private void putService(T service, int index) {
        int previous = indexOf(service);
        if (previous >= 0) {
            moveItem(previous, index);
        } else {
            services.add(index, service);
            notifyItemInserted(index);
        }
    }

    private void updateStatuses(List<Option<T>> options) {
        for (Option<T> option : options) updateStatus(option);
    }

    private void updateStatus(Option<T> option) {
        Status status = Status.of(option);
        Status previous = statuses.put(option.service(), status);
        int position = indexOf(option.service());
        if (position >= 0 && previous != null && previous != status) notifyItemChanged(position, STATUS);
    }

    private int indexOf(T service) {
        return services.indexOf(service);
    }

    private void setMoving(@Nullable T service) {
        T previous = moving;
        moving = service;
        if (previous == service) return;
        if (previous != null) notifyItemChanged(indexOf(previous), STATUS);
        if (service != null) notifyItemChanged(indexOf(service), STATUS);
    }

    private boolean startMove(T service) {
        if (sort != null && moving == null && canReorder()) {
            originalPosition = indexOf(service);
            setMoving(service);
            sort.accept(this);
        }
        return true;
    }

    public int moveSelection(int delta) {
        int from = indexOf(moving);
        int to = from + delta;
        return moveItem(from, to) ? to : RecyclerView.NO_POSITION;
    }

    public void finishMove(boolean commit) {
        if (commit) saveOrder();
        else moveItem(indexOf(moving), originalPosition);
        setMoving(null);
        refreshStatus();
    }

    public boolean moveItem(int from, int to) {
        if (from < 0 || from >= services.size() || to < 0 || to >= services.size() || from == to) return false;
        services.add(to, services.remove(from));
        notifyItemMoved(from, to);
        return true;
    }

    public void saveOrder() {
        if (save != null && canReorder()) save.accept(List.copyOf(services));
    }

    public boolean canReorder() {
        return save != null && !configuredOrder.getAsBoolean();
    }

    @Override
    public long getItemId(int position) {
        return services.get(position).ordinal();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemTranslationServiceBinding binding = ItemTranslationServiceBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false);
        if (Util.isLeanback() && parent.getId() == R.id.services) {
            View row = binding.getRoot();
            int inset = ResUtil.dp2px(parent.getContext(), 16);
            row.setPaddingRelative(inset, row.getPaddingTop(), inset, row.getPaddingBottom());
        }
        return new ViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        T service = services.get(position);
        ItemTranslationServiceBinding binding = holder.binding;
        binding.serviceName.setText(label.applyAsInt(service));
        bindStatus(binding, service);
        binding.getRoot().setOnClickListener(view -> {
            if (moving == null) open.accept(service);
        });
        if (sort != null) binding.getRoot().setOnLongClickListener(view -> startMove(service));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position, @NonNull List<Object> payloads) {
        if (payloads.contains(STATUS)) bindStatus(holder.binding, services.get(position));
        else onBindViewHolder(holder, position);
    }

    private void bindStatus(ItemTranslationServiceBinding binding, T service) {
        Status status = service == moving ? Status.MOVING : statuses.get(service);
        boolean running = probing.contains(service);
        ViewGroup row = binding.getRoot();
        binding.serviceStatus.setImageResource(status.icon);
        binding.serviceStatus.setVisibility(running ? View.GONE : View.VISIBLE);
        binding.serviceProgress.setVisibility(running ? View.VISIBLE : View.GONE);
        ViewCompat.setStateDescription(row, row.getContext().getString(running ? R.string.module_testing : status.label));
        row.setSelected(status == Status.MOVING);
    }

    @Override
    public int getItemCount() {
        return services.size();
    }

    private enum Status {
        ENABLED(R.drawable.ic_action_check, R.string.translation_enabled),
        DISABLED(R.drawable.ic_translation_disabled, R.string.translation_disabled),
        SETUP_REQUIRED(R.drawable.ic_translation_setup, R.string.translation_needs_setup),
        MOVING(R.drawable.ic_translation_move, R.string.translation_sorting);

        @DrawableRes private final int icon;
        @StringRes private final int label;

        Status(@DrawableRes int icon, @StringRes int label) {
            this.icon = icon;
            this.label = label;
        }

        private static Status of(Option<?> option) {
            if (!option.enabled()) return DISABLED;
            return option.ready() ? ENABLED : SETUP_REQUIRED;
        }
    }

    private record Option<T>(T service, boolean enabled, boolean ready) {
    }

    static final class ViewHolder extends RecyclerView.ViewHolder {

        private final ItemTranslationServiceBinding binding;

        ViewHolder(ItemTranslationServiceBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
