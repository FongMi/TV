package com.fongmi.android.tv.ui.dialog;

import android.app.Dialog;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;

import androidx.activity.ComponentDialog;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.sidesheet.SideSheetDialog;

public abstract class BaseBottomSheetDialog extends BottomSheetDialogFragment {

    private final OnBackPressedCallback backCallback = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            onBackInvoked();
        }
    };
    private final PlaybackSheetAppearance appearance = new PlaybackSheetAppearance(this, this::updatesSheetPresentation, this::usesSideSheet);
    private DialogHostLayout hostLayout;
    private View insetContent;
    private int keyboardHeight;
    private boolean usesFullscreenInsets;

    protected abstract ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container);

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!hasDialogContent()) {
            setShowsDialog(false);
            dismissAllowingStateLoss();
        }
    }

    protected boolean hasDialogContent() {
        return true;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        Context context = appearance.context(requireContext(), followsPlaybackTheme());
        boolean fullscreen = Util.isFullscreen(getActivity());
        if (usesSideSheet()) return BaseSideSheetDialog.createDialog(context, fullscreen, 0);
        usesFullscreenInsets = fullscreen && Util.isMobile() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R;
        BottomSheetDialog dialog = createBottomSheet(context, savedInstanceState);
        Window window = dialog.getWindow();
        if (window == null) return dialog;
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        if (fullscreen) Util.hideSystemUI(window);
        return dialog;
    }

    protected boolean followsPlaybackTheme() {
        return false;
    }

    protected boolean updatesSheetPresentation() {
        return false;
    }

    final void refreshSheetAppearance() {
        appearance.schedule();
    }

    protected final boolean isRebuildingSheet() {
        return appearance.isRebuilding();
    }

    @Override
    public void onResume() {
        super.onResume();
        appearance.schedule();
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration config) {
        super.onConfigurationChanged(config);
        appearance.schedule();
    }

    private BottomSheetDialog createBottomSheet(Context context, Bundle savedInstanceState) {
        int theme = usesFullscreenInsets ? R.style.ThemeOverlay_FullscreenBottomSheetDialog : getTheme();
        if (Util.isMobile()) return new MobileBottomSheetDialog(context, theme);
        return (BottomSheetDialog) super.onCreateDialog(savedInstanceState);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return getShowsDialog() ? getBinding(inflater, container).getRoot() : null;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        setupBackDispatcher();
        initView();
        initEvent();
    }

    @Override
    public void onStart() {
        super.onStart();
        Dialog dialog = getDialog();
        DialogButtonFocus.bind(dialog);
        if (dialog instanceof SideSheetDialog sideSheet) watchSideSheetWidth(sideSheet);
        else if (dialog instanceof BottomSheetDialog bottomSheet) setSheet(bottomSheet);
    }

    @Override
    public void onStop() {
        if (hostLayout != null) hostLayout.stop();
        if (insetContent != null) ViewCompat.setOnApplyWindowInsetsListener(insetContent, null);
        hostLayout = null;
        insetContent = null;
        keyboardHeight = 0;
        super.onStop();
    }

    protected void initView() {
    }

    protected void initEvent() {
    }

    protected void onBackInvoked() {
    }

    protected final void setBackCallbackEnabled(boolean enabled) {
        backCallback.setEnabled(enabled);
    }

    protected boolean limitsHeightToHalf() {
        return false;
    }

    protected boolean allowsSheetDragging() {
        return true;
    }

    protected boolean usesSideSheet() {
        return false;
    }

    protected int getSideSheetWidth(View host) {
        return BaseSideSheetDialog.getDefaultWidth(host);
    }

    protected boolean fillsMaxHeight() {
        return true;
    }

    protected final void updateSheetSize() {
        if (hostLayout != null) hostLayout.update();
    }

    private void watchSideSheetWidth(SideSheetDialog sheet) {
        hostLayout = new DialogHostLayout(host -> BaseSideSheetDialog.setWidth(sheet, getSideSheetWidth(host)));
        hostLayout.start(requireActivity());
    }

    private void setSheet(BottomSheetDialog dialog) {
        FrameLayout sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (sheet == null) return;
        BottomSheetBehavior<FrameLayout> behavior = BottomSheetBehavior.from(sheet);
        if (!Util.isMobile() && !allowsSheetDragging()) behavior.setDraggable(false);
        if (limitsHeightToHalf()) watchSheetHeight(sheet, behavior);
        if (usesFullscreenInsets || hostLayout != null) watchSheetInsets(sheet);
        behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
        behavior.setSkipCollapsed(true);
    }

    private void watchSheetHeight(FrameLayout sheet, BottomSheetBehavior<FrameLayout> behavior) {
        ViewGroup.LayoutParams params = sheet.getLayoutParams();
        params.height = fillsMaxHeight() ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT;
        sheet.setLayoutParams(params);
        hostLayout = new DialogHostLayout(host -> applySheetHeight(sheet, behavior, host.getHeight()));
        hostLayout.start(requireActivity());
    }

    private void watchSheetInsets(FrameLayout sheet) {
        insetContent = requireView();
        ViewCompat.setOnApplyWindowInsetsListener(insetContent, (view, insets) -> applySheetInsets(sheet, insets));
        ViewCompat.requestApplyInsets(insetContent);
    }

    private WindowInsetsCompat applySheetInsets(FrameLayout sheet, WindowInsetsCompat insets) {
        int keyboard = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom;
        if (usesFullscreenInsets && sheet.getPaddingBottom() != keyboard) sheet.setPaddingRelative(sheet.getPaddingStart(), sheet.getPaddingTop(), sheet.getPaddingEnd(), keyboard);
        if (hostLayout != null) {
            int navigation = usesFullscreenInsets ? 0 : insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom;
            keyboardHeight = Math.max(0, keyboard - navigation);
            updateSheetSize();
        }
        return insets;
    }

    private void applySheetHeight(FrameLayout sheet, BottomSheetBehavior<FrameLayout> behavior, int hostHeight) {
        int height = hostHeight / 2 + keyboardHeight;
        if (height == behavior.getMaxHeight()) return;
        behavior.setMaxHeight(height);
        sheet.requestLayout();
    }

    private void setupBackDispatcher() {
        if (requireDialog() instanceof ComponentDialog dialog) dialog.getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(), backCallback);
    }

    @Override
    public void onDestroyView() {
        appearance.cancel();
        backCallback.setEnabled(false);
        super.onDestroyView();
    }
}
