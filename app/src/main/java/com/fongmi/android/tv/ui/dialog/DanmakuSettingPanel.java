package com.fongmi.android.tv.ui.dialog;

import android.view.View;
import android.widget.CompoundButton;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.media3.ui.danmaku.DanmakuConfig;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogDanmakuSettingBinding;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.player.subtitle.ExternalFont;
import com.fongmi.android.tv.setting.DanmakuSetting;
import com.fongmi.android.tv.utils.SliderUtil;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.slider.Slider;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.LongConsumer;

final class DanmakuSettingPanel {

    private final DialogDanmakuSettingBinding binding;
    private final PlayerManager player;
    private final ExternalFontSelector fontSelector;
    private long timeOffsetMs;
    private int currentTab;

    DanmakuSettingPanel(DialogDanmakuSettingBinding binding, PlayerManager player, ExternalFontSelector fontSelector) {
        this.binding = binding;
        this.player = player;
        this.fontSelector = fontSelector;
        this.timeOffsetMs = player.getDanmakuConfig().timeOffsetMs;
    }

    void bind() {
        bindAppearance();
        bindTiming();
        bindDensity();
        bindDisplay();
        SettingPanelViews.bindTabs(binding.tabGroup, getTabs(), this::showTab);
        bindReset();
        showTab(0);
        PlaybackDialogFocus.selectFirstTab(binding.getRoot(), binding.tabGroup, binding.tabAppearance);
    }

    void release() {
        binding.tabGroup.clearOnButtonCheckedListeners();
    }

    void onFontSelected(@Nullable ExternalFont.Item font) {
        DanmakuSetting.putFont(font);
        applyConfig();
    }

    private void bindAppearance() {
        var appearance = binding.appearance;
        fontSelector.bind(appearance.fontGroup, DanmakuSetting.getFont());
        setupSwitch(appearance.textBoldSwitch, DanmakuSetting.isTextBold(), DanmakuSetting::putTextBold);
        setupFloat(appearance.textSizeSlider, appearance.textSizeValue, DanmakuSetting.getTextScale(), "%.1f", DanmakuSetting::putTextScale);
        setupFloat(appearance.alphaSlider, appearance.alphaValue, DanmakuSetting.getTransparency(), "%.2f", DanmakuSetting::putTransparency);
        setupFloat(appearance.shadowAlphaSlider, appearance.shadowAlphaValue, DanmakuSetting.getShadowTransparency(), "%.2f", DanmakuSetting::putShadowTransparency);
        setupFloat(appearance.strokeWidthSlider, appearance.strokeWidthValue, DanmakuSetting.getStrokeWidthMultiplier(), "%.2f", DanmakuSetting::putStrokeWidthMultiplier);
        setupFloat(appearance.projectionOffsetXSlider, appearance.projectionOffsetXValue, DanmakuSetting.getProjectionOffsetX(), "%.2f", DanmakuSetting::putProjectionOffsetX);
        setupFloat(appearance.projectionOffsetYSlider, appearance.projectionOffsetYValue, DanmakuSetting.getProjectionOffsetY(), "%.2f", DanmakuSetting::putProjectionOffsetY);
        setupFloat(appearance.projectionAlphaSlider, appearance.projectionAlphaValue, DanmakuSetting.getProjectionTransparency(), "%.2f", DanmakuSetting::putProjectionTransparency);
        bindStyleMode();
        bindColorMode();
    }

    private void bindTiming() {
        var timing = binding.timing;
        setupMs(timing.timeOffsetSlider, timing.timeOffsetValue, timeOffsetMs, value -> timeOffsetMs = value);
        setupMs(timing.durationSlider, timing.durationValue, DanmakuSetting.getDurationMs(), DanmakuSetting::putDurationMs);
        setupMs(timing.fixedDurationSlider, timing.fixedDurationValue, DanmakuSetting.getFixedDurationMs(), DanmakuSetting::putFixedDurationMs);
    }

    private void bindDensity() {
        var density = binding.density;
        setupInt(density.maxOnScreenSlider, density.maxOnScreenValue, DanmakuSetting.getMaxOnScreen(), String::valueOf, DanmakuSetting::putMaxOnScreen);
        setupFloat(density.scrollAreaSlider, density.scrollAreaValue, DanmakuSetting.getScrollAreaRatio(), "%.2f", DanmakuSetting::putScrollAreaRatio);
        setupFloat(density.scrollGapSlider, density.scrollGapValue, DanmakuSetting.getScrollGapRatio(), "%.1f", DanmakuSetting::putScrollGapRatio);
        setupFloat(density.lineSpacingSlider, density.lineSpacingValue, DanmakuSetting.getLineSpacing(), "%.1f", DanmakuSetting::putLineSpacing);
        setupInt(density.maxScrollLinesSlider, density.maxScrollLinesValue, DanmakuSetting.getMaxScrollLines(), this::linesText, DanmakuSetting::putMaxScrollLines);
        setupInt(density.maxTopLinesSlider, density.maxTopLinesValue, DanmakuSetting.getMaxTopLines(), this::linesText, DanmakuSetting::putMaxTopLines);
        setupInt(density.maxBottomLinesSlider, density.maxBottomLinesValue, DanmakuSetting.getMaxBottomLines(), this::linesText, DanmakuSetting::putMaxBottomLines);
        updateDependentControls();
    }

    private void bindDisplay() {
        var display = binding.display;
        setupSwitch(display.showScrollSwitch, DanmakuSetting.isShowScroll(), DanmakuSetting::putShowScroll, this::updateDependentControls);
        setupSwitch(display.showTopSwitch, DanmakuSetting.isShowTop(), DanmakuSetting::putShowTop, this::updateDependentControls);
        setupSwitch(display.showBottomSwitch, DanmakuSetting.isShowBottom(), DanmakuSetting::putShowBottom, this::updateDependentControls);
        setupSwitch(display.showReverseSwitch, DanmakuSetting.isShowReverse(), DanmakuSetting::putShowReverse, this::updateDependentControls);
        setupSwitch(display.showPositionedSwitch, DanmakuSetting.isShowPositioned(), DanmakuSetting::putShowPositioned, null);
        setupSwitch(display.showSubtitleSwitch, DanmakuSetting.isShowSubtitle(), DanmakuSetting::putShowSubtitle, null);
        setupSwitch(display.showSpecialSwitch, DanmakuSetting.isShowSpecial(), DanmakuSetting::putShowSpecial, null);
    }

    private void bindReset() {
        binding.reset.setOnClickListener(this::onReset);
        binding.reset.setOnLongClickListener(this::onResetLong);
    }

    private boolean onResetLong(View view) {
        resetAll();
        return true;
    }

    private void onReset(View view) {
        switch (currentTab) {
            case 0 -> resetAppearance();
            case 1 -> resetTiming();
            case 2 -> resetDensity();
            case 3 -> resetDisplay();
        }
    }

    private void resetAppearance() {
        DanmakuSetting.resetAppearance();
        bindAppearance();
        applyConfig();
    }

    private void resetTiming() {
        DanmakuSetting.resetTiming();
        timeOffsetMs = 0;
        bindTiming();
        applyConfig();
    }

    private void resetDensity() {
        DanmakuSetting.resetDensity();
        bindDensity();
        applyConfig();
    }

    private void resetDisplay() {
        DanmakuSetting.resetDisplay();
        bindDisplay();
        updateDependentControls();
        applyConfig();
    }

    private void showTab(int index) {
        View[] roots = {binding.appearance.getRoot(), binding.timing.getRoot(), binding.density.getRoot(), binding.display.getRoot()};
        MaterialButton[] tabs = getTabs();
        for (int i = 0; i < roots.length; i++) roots[i].setVisibility(index == i ? View.VISIBLE : View.GONE);
        binding.reset.setNextFocusDownId(tabs[currentTab = index].getId());
    }

    private MaterialButton[] getTabs() {
        return new MaterialButton[]{binding.tabAppearance, binding.tabTiming, binding.tabDensity, binding.tabDisplay};
    }

    private void resetAll() {
        DanmakuSetting.resetAppearance();
        DanmakuSetting.resetTiming();
        timeOffsetMs = 0;
        DanmakuSetting.resetDensity();
        DanmakuSetting.resetDisplay();
        bindAppearance();
        bindTiming();
        bindDensity();
        bindDisplay();
        updateDependentControls();
        applyConfig();
    }

    private void updateStyleSubSettings(int mode) {
        var appearance = binding.appearance;
        applyVisible(mode == DanmakuConfig.STYLE_SHADOW, appearance.shadowAlphaRow, appearance.shadowAlphaSlider);
        applyVisible(mode == DanmakuConfig.STYLE_STROKE, appearance.strokeWidthRow, appearance.strokeWidthSlider);
        applyVisible(mode == DanmakuConfig.STYLE_PROJECTION, appearance.projectionOffsetXRow, appearance.projectionOffsetXSlider, appearance.projectionOffsetYRow, appearance.projectionOffsetYSlider, appearance.projectionAlphaRow, appearance.projectionAlphaSlider);
    }

    private void applyVisible(boolean visible, View... views) {
        int visibility = visible ? View.VISIBLE : View.GONE;
        for (View view : views) view.setVisibility(visibility);
    }

    private void bindStyleMode() {
        int mode = DanmakuSetting.getStyleMode();
        ChipGroup group = binding.appearance.styleChipGroup;
        group.setOnCheckedStateChangeListener(null);
        group.check(styleChipForMode(mode));
        group.setOnCheckedStateChangeListener(this::onStyleModeChecked);
        updateStyleSubSettings(mode);
    }

    private void onStyleModeChecked(ChipGroup group, List<Integer> checkedIds) {
        if (checkedIds.isEmpty()) return;
        int mode = styleModeForChip(checkedIds.get(0));
        DanmakuSetting.putStyleMode(mode);
        updateStyleSubSettings(mode);
        applyConfig();
    }

    private void updateDependentControls() {
        var density = binding.density;
        applyEnabled(density.maxScrollLinesRow, density.maxScrollLinesSlider, DanmakuSetting.isShowScroll() || DanmakuSetting.isShowReverse());
        applyEnabled(density.maxTopLinesRow, density.maxTopLinesSlider, DanmakuSetting.isShowTop());
        applyEnabled(density.maxBottomLinesRow, density.maxBottomLinesSlider, DanmakuSetting.isShowBottom());
    }

    private void applyEnabled(View row, Slider slider, boolean enabled) {
        row.setAlpha(enabled ? 1f : 0.38f);
        slider.setEnabled(enabled);
    }

    private void applyConfig() {
        if (!player.isReleased()) player.setDanmakuConfig(DanmakuSetting.getConfig().buildUpon().setTimeOffsetMs(timeOffsetMs).build());
    }

    private int styleChipForMode(int mode) {
        var appearance = binding.appearance;
        if (mode == DanmakuConfig.STYLE_NONE) return appearance.styleNone.getId();
        if (mode == DanmakuConfig.STYLE_SHADOW) return appearance.styleShadow.getId();
        if (mode == DanmakuConfig.STYLE_PROJECTION) return appearance.styleProjection.getId();
        return appearance.styleStroke.getId();
    }

    private int styleModeForChip(int chipId) {
        var appearance = binding.appearance;
        if (chipId == appearance.styleNone.getId()) return DanmakuConfig.STYLE_NONE;
        if (chipId == appearance.styleShadow.getId()) return DanmakuConfig.STYLE_SHADOW;
        if (chipId == appearance.styleProjection.getId()) return DanmakuConfig.STYLE_PROJECTION;
        return DanmakuConfig.STYLE_STROKE;
    }

    private void bindColorMode() {
        var appearance = binding.appearance;
        updateColorChips(DanmakuSetting.getColorMode());
        appearance.colorDefault.setOnClickListener(this::onColorClick);
        appearance.colorColorful.setOnClickListener(this::onColorClick);
        appearance.colorGradient.setOnClickListener(this::onColorClick);
        appearance.colorBoxed.setOnClickListener(this::onColorClick);
    }

    private void updateColorChips(int mask) {
        var appearance = binding.appearance;
        appearance.colorDefault.setChecked(mask == 0);
        appearance.colorColorful.setChecked((mask & DanmakuConfig.COLOR_MODE_COLORFUL) != 0);
        appearance.colorGradient.setChecked((mask & DanmakuConfig.COLOR_MODE_GRADIENT) != 0);
        appearance.colorBoxed.setChecked((mask & DanmakuConfig.COLOR_MODE_BOXED) != 0);
        appearance.colorOverrideHint.setVisibility(mask == 0 ? View.GONE : View.VISIBLE);
    }

    private void onColorClick(View view) {
        var appearance = binding.appearance;
        int mask = DanmakuConfig.COLOR_MODE_DEFAULT;
        if (view != appearance.colorDefault) {
            if (appearance.colorColorful.isChecked()) mask |= DanmakuConfig.COLOR_MODE_COLORFUL;
            if (appearance.colorGradient.isChecked()) mask |= DanmakuConfig.COLOR_MODE_GRADIENT;
            if (appearance.colorBoxed.isChecked()) mask |= DanmakuConfig.COLOR_MODE_BOXED;
        }
        updateColorChips(mask);
        DanmakuSetting.putColorMode(mask);
        applyConfig();
    }

    private void setupFloat(Slider slider, TextView label, float value, String format, Consumer<Float> setter) {
        setupSlider(slider, label, value, sliderValue -> String.format(Locale.getDefault(), format, sliderValue), setter);
    }

    private void setupInt(Slider slider, TextView label, int value, IntFunction<String> formatter, IntConsumer setter) {
        setupSlider(slider, label, value, sliderValue -> formatter.apply(sliderValue.intValue()), sliderValue -> setter.accept(sliderValue.intValue()));
    }

    private void setupMs(Slider slider, TextView label, long valueMs, LongConsumer setter) {
        setupSlider(slider, label, valueMs, sliderValue -> String.format(Locale.getDefault(), "%.1fs", sliderValue / 1000f), sliderValue -> setter.accept(sliderValue.longValue()));
    }

    private void setupSlider(Slider slider, TextView label, float initial, Function<Float, String> formatter, Consumer<Float> setter) {
        float clamped = SliderUtil.snap(slider, initial);
        slider.clearOnChangeListeners();
        slider.setLabelFormatter(formatter::apply);
        SliderUtil.setValue(slider, clamped);
        label.setText(formatter.apply(clamped));
        slider.addOnChangeListener((source, value, fromUser) -> {
            if (!fromUser) return;
            float snapped = SliderUtil.snap(source, value);
            setter.accept(snapped);
            label.setText(formatter.apply(snapped));
            applyConfig();
        });
    }

    private void setupSwitch(CompoundButton button, boolean value, Consumer<Boolean> setter, Runnable after) {
        button.setOnCheckedChangeListener(null);
        button.setChecked(value);
        button.setOnCheckedChangeListener((source, checked) -> {
            setter.accept(checked);
            if (after != null) after.run();
            applyConfig();
        });
    }

    private void setupSwitch(CompoundButton button, boolean value, Consumer<Boolean> setter) {
        setupSwitch(button, value, setter, null);
    }

    private String linesText(int value) {
        return value == 0 ? binding.getRoot().getContext().getString(R.string.danmaku_auto) : String.valueOf(value);
    }

}
