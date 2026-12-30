package com.fongmi.android.tv.ui.activity;

import static androidx.fragment.app.FragmentTransaction.TRANSIT_FRAGMENT_OPEN;
import static androidx.lifecycle.Lifecycle.State.RESUMED;
import static androidx.lifecycle.Lifecycle.State.STARTED;

import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentTransaction;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.ui.fragment.BackupFragment;
import com.fongmi.android.tv.ui.fragment.ModuleFragment;
import com.fongmi.android.tv.ui.fragment.SettingDanmakuFragment;
import com.fongmi.android.tv.ui.fragment.SettingFragment;
import com.fongmi.android.tv.ui.fragment.SettingOutputFragment;
import com.fongmi.android.tv.ui.fragment.SettingPlayerFragment;
import com.fongmi.android.tv.ui.fragment.SettingPreloadFragment;
import com.fongmi.android.tv.ui.fragment.SubtitleServicesFragment;
import com.fongmi.android.tv.ui.fragment.TranslationServicesFragment;
import com.fongmi.android.tv.ui.fragment.VodFragment;

import java.util.function.Supplier;

public enum HomePage {

    VOD(0, null, VodFragment::newInstance),
    SETTING(1, VOD, SettingFragment::newInstance),
    PLAYER(2, SETTING, SettingPlayerFragment::newInstance),
    DANMAKU(3, PLAYER, SettingDanmakuFragment::newInstance),
    PRELOAD(4, PLAYER, SettingPreloadFragment::newInstance),
    OUTPUT(5, PLAYER, SettingOutputFragment::newInstance),
    MODULE(6, SETTING, ModuleFragment::newInstance),
    TRANSLATION(7, PLAYER, TranslationServicesFragment::newInstance),
    SUBTITLE(8, PLAYER, SubtitleServicesFragment::new),
    BACKUP(9, SETTING, BackupFragment::new);

    private final String tag;
    private final HomePage parent;
    private final Supplier<Fragment> factory;

    HomePage(int id, HomePage parent, Supplier<Fragment> factory) {
        this.tag = "android:switcher:" + id;
        this.parent = parent;
        this.factory = factory;
    }

    @Nullable
    static HomePage parentOf(Fragment fragment) {
        for (HomePage page : values()) if (page.tag.equals(fragment.getTag())) return page.parent;
        return null;
    }

    boolean show(FragmentManager manager) {
        if (manager.isDestroyed() || manager.isStateSaved()) return false;
        Fragment current = manager.getPrimaryNavigationFragment();
        Fragment target = manager.findFragmentByTag(tag);
        if (target != null && current == target) return true;
        FragmentTransaction transaction = manager.beginTransaction().setReorderingAllowed(true).setTransition(TRANSIT_FRAGMENT_OPEN);
        if (current != null) transaction.hide(current).setMaxLifecycle(current, STARTED);
        if (target == null) {
            target = factory.get();
            transaction.add(R.id.container, target, tag);
        } else {
            transaction.show(target);
        }
        transaction.setMaxLifecycle(target, RESUMED).setPrimaryNavigationFragment(target).commitNow();
        return true;
    }
}
