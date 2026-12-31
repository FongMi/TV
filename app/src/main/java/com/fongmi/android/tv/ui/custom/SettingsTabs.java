package com.fongmi.android.tv.ui.custom;

import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.IdRes;
import androidx.annotation.StringRes;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.viewpager.widget.ViewPager;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.tabs.TabLayout;

import java.util.function.IntConsumer;

public final class SettingsTabs {

    private SettingsTabs() {
    }

    public static void add(TabLayout tabs, @IdRes int id, @StringRes int title) {
        tabs.addTab(tabs.newTab().setId(id).setText(title));
        View tab = tabs.findViewById(id);
        tab.setForeground(AppCompatResources.getDrawable(tab.getContext(), R.drawable.ripple_settings_tab));
    }

    public static void bind(TabLayout tabs, ViewPager pager, IntConsumer onSelected) {
        if (Util.isLeanback()) tabs.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        tabs.addOnTabSelectedListener(new TabLayout.ViewPagerOnTabSelectedListener(pager));
        pager.addOnPageChangeListener(new TabLayout.TabLayoutOnPageChangeListener(tabs) {
            @Override
            public void onPageSelected(int position) {
                super.onPageSelected(position);
                onSelected.accept(position);
            }
        });
    }

    public static boolean onKey(TabLayout tabs, ViewPager pager, KeyEvent event) {
        int key = event.getKeyCode();
        if (key != KeyEvent.KEYCODE_DPAD_LEFT && key != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
        if (event.getAction() == KeyEvent.ACTION_DOWN) switchTab(tabs, pager, key);
        return true;
    }

    private static void switchTab(TabLayout tabs, ViewPager pager, int key) {
        int secondKey = tabs.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT;
        int page = key == secondKey ? 1 : 0;
        if (pager.getCurrentItem() != page) pager.setCurrentItem(page, true);
    }

    public static void release(TabLayout tabs, ViewPager pager) {
        pager.clearOnPageChangeListeners();
        tabs.clearOnTabSelectedListeners();
        pager.setAdapter(null);
    }
}
