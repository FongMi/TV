package com.fongmi.android.tv.ui.dialog;

import android.app.Dialog;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Handler;
import android.os.Looper;
import android.view.ContextThemeWrapper;
import android.view.View;

import androidx.core.os.HandlerCompat;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentManager;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.ui.activity.PlaybackActivity;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.color.DynamicColors;
import com.google.android.material.color.DynamicColorsOptions;
import com.google.android.material.sidesheet.SideSheetDialog;

import java.util.function.BooleanSupplier;

final class PlaybackSheetAppearance {

    private static final Handler MAIN_THREAD = HandlerCompat.createAsync(Looper.getMainLooper());

    private final DialogFragment owner;
    private final BooleanSupplier changesPresentation;
    private final BooleanSupplier usesSideSheet;
    private final Runnable refresh = this::refresh;
    private int nightMode;
    private boolean followTheme;
    private boolean rebuilding;

    PlaybackSheetAppearance(DialogFragment owner, BooleanSupplier changesPresentation, BooleanSupplier usesSideSheet) {
        this.owner = owner;
        this.changesPresentation = changesPresentation;
        this.usesSideSheet = usesSideSheet;
    }

    Context context(Context context, boolean followTheme) {
        this.followTheme = followTheme && Util.isMobile() && owner.getActivity() instanceof PlaybackActivity;
        nightMode = getNightMode();
        if (!this.followTheme) return context;
        Configuration override = new Configuration();
        override.fontScale = 0;
        override.uiMode = nightMode;
        ContextThemeWrapper themed = new ContextThemeWrapper(context, context.getTheme());
        themed.applyOverrideConfiguration(override);
        int color = Setting.getDynamicColor();
        return color == 0 ? themed : DynamicColors.wrapContextIfAvailable(themed, new DynamicColorsOptions.Builder().setContentBasedSource(color).build());
    }

    void schedule() {
        if (!followTheme && !changesPresentation.getAsBoolean()) return;
        cancel();
        MAIN_THREAD.post(refresh);
    }

    void cancel() {
        MAIN_THREAD.removeCallbacks(refresh);
    }

    boolean isRebuilding() {
        return rebuilding;
    }

    private int getNightMode() {
        return followTheme ? owner.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK : 0;
    }

    private void refresh() {
        Dialog dialog = owner.getDialog();
        if (!owner.isResumed() || dialog == null || !dialog.isShowing()) return;
        boolean presentationChanged = changesPresentation.getAsBoolean() && (dialog instanceof SideSheetDialog) != usesSideSheet.getAsBoolean();
        if (!presentationChanged && nightMode == getNightMode()) return;
        FragmentManager manager = owner.getParentFragmentManager();
        if (manager.isStateSaved() || manager.isDestroyed() || PlaybackChoiceDialog.isOpen(owner)) return;
        int tab = selectedTab();
        rebuilding = true;
        try {
            manager.beginTransaction().detach(owner).commitNow();
            manager.beginTransaction().attach(owner).commitNow();
            restoreTab(tab);
        } finally {
            rebuilding = false;
        }
    }

    private int selectedTab() {
        View view = owner.getView();
        return view != null && view.findViewById(R.id.tabGroup) instanceof MaterialButtonToggleGroup group ? group.getCheckedButtonId() : View.NO_ID;
    }

    private void restoreTab(int selected) {
        View view = owner.getView();
        if (view == null || selected == View.NO_ID) return;
        View tab = view.findViewById(selected);
        if (tab != null && tab.isEnabled() && tab.getVisibility() == View.VISIBLE && tab.getParent() instanceof MaterialButtonToggleGroup group) group.check(selected);
    }
}
