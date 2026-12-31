package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.graphics.Rect;
import android.os.Parcelable;
import android.util.AttributeSet;
import android.view.FocusFinder;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.Nullable;
import androidx.core.view.OneShotPreDrawListener;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Channel;
import com.fongmi.android.tv.bean.EpgData;
import com.fongmi.android.tv.databinding.ItemEpgDateBinding;
import com.fongmi.android.tv.databinding.ViewEpgGuideBinding;
import com.fongmi.android.tv.ui.adapter.EpgDataAdapter;
import com.fongmi.android.tv.utils.EpgLayout;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

public class EpgGuideView extends FrameLayout {

    private final ViewEpgGuideBinding binding;
    private EpgDataAdapter adapter;
    private IntConsumer onContentWidthChanged;
    private NavigableMap<LocalDate, List<EpgData>> programs;
    private LocalDate today;
    private LocalDate date;
    private long catchupStart;
    private EpgData selected;

    public EpgGuideView(Context context, AttributeSet attrs) {
        super(context, attrs);
        binding = ViewEpgGuideBinding.inflate(LayoutInflater.from(context), this, true);
        binding.epgPrograms.setItemAnimator(null);
    }

    public void setOnProgramClickListener(Consumer<EpgData> onProgram) {
        binding.epgPrograms.setAdapter(adapter = new EpgDataAdapter(onProgram));
    }

    public void setOnContentWidthChangedListener(IntConsumer listener) {
        onContentWidthChanged = listener;
    }

    public void applyLiveLayout(View livePanel) {
        View groups = livePanel.findViewById(R.id.group);
        View channels = livePanel.findViewById(R.id.channel);
        View rail = binding.epgDateRail;
        copyPadding(this, livePanel);
        copyPadding(rail, groups);
        rail.setMinimumWidth(Math.max(rail.getMinimumWidth(), groups.getLayoutParams().width));
        copyPadding(binding.epgPrograms, channels);
        binding.epgPrograms.setTranslationX(channels.getTranslationX());
    }

    private static void copyPadding(View target, View source) {
        target.setPadding(source.getPaddingLeft(), source.getPaddingTop(), source.getPaddingRight(), source.getPaddingBottom());
    }

    private int getContentWidth(List<EpgData> items) {
        View programs = binding.epgPrograms;
        int inset = getPaddingStart() + getPaddingEnd() + programs.getPaddingStart() + programs.getPaddingEnd();
        return inset + binding.epgDateRail.getLayoutParams().width + EpgDataAdapter.getContentWidth(binding.epgPrograms, items);
    }

    public void open(Channel channel, List<EpgData> items, ZoneId zoneId, @Nullable EpgData selected) {
        setGuide(channel, items, zoneId, selected);
        OneShotPreDrawListener.add(this, () -> getDateTab(date).requestFocus());
    }

    public DisplayState saveDisplayState() {
        return new DisplayState(date, binding.epgPrograms.getLayoutManager().onSaveInstanceState(), binding.epgDateRail.getScrollY());
    }

    public void restoreDisplayState(DisplayState state, Channel channel, List<EpgData> items, ZoneId zoneId, @Nullable EpgData selected) {
        date = state.date();
        setGuide(channel, items, zoneId, selected);
        if (!date.equals(state.date())) return;
        binding.epgPrograms.getLayoutManager().onRestoreInstanceState(state.programs());
        OneShotPreDrawListener.add(this, () -> binding.epgDateRail.scrollTo(0, state.dateScroll()));
    }

    public void setGuide(Channel channel, List<EpgData> items, ZoneId zoneId, @Nullable EpgData selected) {
        LocalDate now = LocalDate.now(zoneId);
        NavigableMap<LocalDate, List<EpgData>> days = groupPrograms(items, zoneId, now);
        boolean rebuild = programs == null || !today.equals(now) || !programs.keySet().equals(days.keySet());
        LocalDate previous = date;
        today = now;
        catchupStart = channel.getCatchupStart(today, zoneId);
        this.selected = selected;
        programs = days;
        if (date == null || !days.containsKey(date)) date = getOpeningDate(zoneId);
        if (rebuild) bindDates();
        showPrograms(!date.equals(previous));
    }

    private NavigableMap<LocalDate, List<EpgData>> groupPrograms(List<EpgData> items, ZoneId zoneId, LocalDate today) {
        NavigableMap<LocalDate, List<EpgData>> days = new TreeMap<>();
        for (EpgData item : items) days.computeIfAbsent(getDate(item, zoneId, today), day -> new ArrayList<>()).add(item);
        return days;
    }

    private LocalDate getDate(EpgData item, ZoneId zoneId, LocalDate today) {
        return item.getStartTime() > 0 ? Instant.ofEpochMilli(item.getStartTime()).atZone(zoneId).toLocalDate() : today;
    }

    private LocalDate getOpeningDate(ZoneId zoneId) {
        LocalDate opening = selected == null ? today : getDate(selected, zoneId, today);
        if (programs.containsKey(opening)) return opening;
        LocalDate nearest = programs.floorKey(today);
        return nearest == null ? programs.firstKey() : nearest;
    }

    private void bindDates() {
        View focusedTab = binding.epgDates.findFocus();
        binding.epgDates.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(getContext());
        for (LocalDate day : programs.keySet()) bindDate(inflater, day);
        updateDateWidth();
        View tab = focusedTab == null ? null : getDateTab(focusedTab.getTag());
        if (tab == null) tab = getDateTab(date);
        if (focusedTab != null) tab.requestFocus();
        revealDate(tab);
    }

    private void bindDate(LayoutInflater inflater, LocalDate day) {
        ItemEpgDateBinding tab = ItemEpgDateBinding.inflate(inflater, binding.epgDates, true);
        tab.getRoot().setText(EpgLayout.getDateLabel(getContext(), today, day));
        tab.getRoot().setTag(day);
        tab.getRoot().setOnClickListener(view -> selectDate(view, day));
    }

    private void updateDateWidth() {
        View rail = binding.epgDateRail;
        int spec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        rail.measure(spec, spec);
        int width = rail.getMeasuredWidth();
        ViewGroup.LayoutParams params = rail.getLayoutParams();
        if (params.width == width) return;
        params.width = width;
        rail.setLayoutParams(params);
    }

    private View getDateTab(Object day) {
        return binding.epgDates.findViewWithTag(day);
    }

    private void selectDate(View tab, LocalDate day) {
        revealDate(tab);
        if (day.equals(date)) return;
        date = day;
        showPrograms(true);
    }

    private void showPrograms(boolean scroll) {
        for (int i = 0; i < binding.epgDates.getChildCount(); i++) {
            View tab = binding.epgDates.getChildAt(i);
            tab.setSelected(date.equals(tab.getTag()));
        }
        List<EpgData> items = programs.get(date);
        adapter.setPrograms(items, catchupStart, selected);
        if (scroll) {
            LinearLayoutManager layout = (LinearLayoutManager) binding.epgPrograms.getLayoutManager();
            layout.scrollToPositionWithOffset(Math.max(items.indexOf(selected), 0), 0);
        }
        if (onContentWidthChanged != null) onContentWidthChanged.accept(getContentWidth(items));
    }

    private void revealDate(View tab) {
        OneShotPreDrawListener.add(tab, () -> tab.requestRectangleOnScreen(new Rect(0, 0, tab.getWidth(), tab.getHeight()), true));
    }

    public void setSelected(@Nullable EpgData selected) {
        this.selected = selected;
        adapter.setSelected(selected);
    }

    @Override
    public View focusSearch(View focused, int direction) {
        if (focused.getParent() == binding.epgDates) return findDateFocus(focused, direction);
        if (focused.getParent() == binding.epgPrograms && direction == FOCUS_LEFT) return getDateTab(date);
        if (focused.getParent() == binding.epgPrograms && direction == FOCUS_UP) return focused;
        View next = FocusFinder.getInstance().findNextFocus(this, focused, direction);
        return next == null ? focused : next;
    }

    private View findDateFocus(View focused, int direction) {
        if (direction == FOCUS_RIGHT) {
            LinearLayoutManager layout = (LinearLayoutManager) binding.epgPrograms.getLayoutManager();
            View row = layout.findViewByPosition(layout.findFirstVisibleItemPosition());
            return row == null ? focused : row;
        }
        if (direction != FOCUS_UP && direction != FOCUS_DOWN) return focused;
        View next = FocusFinder.getInstance().findNextFocus(binding.epgDates, focused, direction);
        return next == null ? focused : next;
    }

    public record DisplayState(LocalDate date, Parcelable programs, int dateScroll) {
    }
}
