package com.fongmi.android.tv.ui.custom;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.IdRes;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager.widget.PagerAdapter;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.ViewTranslationServicesBinding;
import com.fongmi.android.tv.ui.adapter.TranslationServiceAdapter;
import com.google.android.material.tabs.TabLayout;

import java.util.List;
import java.util.function.Consumer;

public final class TranslationServiceTabs {

    private final ViewTranslationServicesBinding binding;
    private final List<RecyclerView> lists;
    private final Consumer<Boolean> onChanged;
    private int selectedPage = -1;

    public TranslationServiceTabs(ViewTranslationServicesBinding binding, TranslationServiceAdapter<?> subtitles, TranslationServiceAdapter<?> audio, Consumer<Boolean> onChanged) {
        this.binding = binding;
        this.onChanged = onChanged;
        lists = List.of(newList(R.id.services, subtitles), newList(R.id.audioServiceList, audio));
        binding.pager.setAdapter(new Pages());
        bindTabs();
    }

    private void bindTabs() {
        TabLayout tabs = binding.serviceTabs;
        SettingsTabs.add(tabs, R.id.subtitleServices, R.string.translation_subtitle_tab);
        SettingsTabs.add(tabs, R.id.audioServices, R.string.translation_audio_tab);
        SettingsTabs.bind(tabs, binding.pager, this::selectPage);
    }

    private RecyclerView newList(@IdRes int id, TranslationServiceAdapter<?> adapter) {
        RecyclerView list = (RecyclerView) LayoutInflater.from(binding.pager.getContext()).inflate(R.layout.view_translation_service_list, binding.pager, false);
        list.setId(id);
        list.setLayoutManager(new LinearLayoutManager(list.getContext()));
        list.setAdapter(adapter);
        return list;
    }

    public RecyclerView currentList() {
        return lists.get(binding.pager.getCurrentItem());
    }

    public boolean isAudio() {
        return binding.pager.getCurrentItem() == 1;
    }

    public void show(boolean audioTab) {
        binding.pager.setCurrentItem(audioTab ? 1 : 0, false);
        selectPage(binding.pager.getCurrentItem());
    }

    private void selectPage(int position) {
        if (selectedPage == position) return;
        selectedPage = position;
        onChanged.accept(position == 1);
        refresh();
    }

    public void refresh() {
        TranslationServiceAdapter<?> adapter = (TranslationServiceAdapter<?>) currentList().getAdapter();
        adapter.reloadOrder();
    }

    public void release() {
        SettingsTabs.release(binding.serviceTabs, binding.pager);
        for (RecyclerView list : lists) list.setAdapter(null);
    }

    private final class Pages extends PagerAdapter {

        @Override
        public int getCount() {
            return lists.size();
        }

        @NonNull
        @Override
        public Object instantiateItem(@NonNull ViewGroup container, int position) {
            RecyclerView list = lists.get(position);
            container.addView(list);
            return list;
        }

        @Override
        public void destroyItem(@NonNull ViewGroup container, int position, @NonNull Object page) {
            container.removeView((View) page);
        }

        @Override
        public boolean isViewFromObject(@NonNull View view, @NonNull Object page) {
            return view == page;
        }
    }
}
