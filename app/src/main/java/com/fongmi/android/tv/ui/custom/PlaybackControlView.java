package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.icu.text.BreakIterator;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.Nullable;
import androidx.appcompat.content.res.AppCompatResources;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.playback.PlaybackAction;
import com.fongmi.android.tv.ui.custom.FullscreenControlsView.Action;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.textview.MaterialTextView;

public class PlaybackControlView extends MaterialTextView {

    private final Paint badge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int iconSize;
    private final int iconMinWidth;
    private Action action;
    private Drawable icon;
    private String symbol;
    private boolean iconMode;

    public PlaybackControlView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        iconSize = getResources().getDimensionPixelSize(R.dimen.fullscreen_control_icon_size);
        iconMinWidth = Util.isMobile() ? getResources().getDimensionPixelSize(R.dimen.fullscreen_control_icon_min_width) : 0;
    }

    public void setControlIcon(@DrawableRes int resource) {
        icon = AppCompatResources.getDrawable(getContext(), resource).mutate();
        invalidate();
    }

    void bindAction(Action action) {
        this.action = action;
        setControlIcon(action.icon);
    }

    void setIconMode(boolean iconMode) {
        if (this.iconMode == iconMode) return;
        this.iconMode = iconMode;
        if (iconMode && icon == null) updateSymbol(getText());
        requestLayout();
        invalidate();
    }

    @Override
    public boolean performClick() {
        if (!canShowClickHint()) return super.performClick();
        CharSequence playPause = action == Action.PLAY_PAUSE ? getText() : null;
        boolean handled = super.performClick();
        if (handled) showActionHint(playPause != null ? playPause : getActionLabel());
        return handled;
    }

    private boolean canShowClickHint() {
        return iconMode && isEnabled() && isShown() && hasOnClickListeners() && (action == null || action.showsClickHint());
    }

    public boolean performOptionClick() {
        return super.performClick();
    }

    private CharSequence getActionLabel() {
        CharSequence text = getText();
        if (action == null || action == Action.PLAY_PAUSE || action == Action.COMMANDS) return text;
        CharSequence label = getContext().getText(action.label);
        return TextUtils.isEmpty(text) || TextUtils.equals(label, text) ? label : getContext().getString(R.string.control_action_value_hint, label, text);
    }

    private CharSequence withToggleState(CharSequence label) {
        if (action == null || !action.isToggle()) return label;
        return getContext().getString(isSelected() ? R.string.control_action_on_hint : R.string.control_action_off_hint, label);
    }

    private void showActionHint(CharSequence label) {
        if (TextUtils.isEmpty(label)) return;
        TextView message = getRootView().findViewById(R.id.message);
        if (message == null) return;
        PlaybackAction.showHint(message, withToggleState(label));
    }

    @Override
    protected void onTextChanged(CharSequence text, int start, int before, int count) {
        super.onTextChanged(text, start, before, count);
        if (iconMode && icon == null) updateSymbol(text);
    }

    private void updateSymbol(CharSequence text) {
        String title = text.toString().trim();
        if (title.isEmpty()) {
            symbol = null;
            return;
        }
        BreakIterator iterator = BreakIterator.getCharacterInstance();
        iterator.setText(title);
        symbol = title.substring(0, iterator.next());
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        super.onMeasure(widthSpec, heightSpec);
        if (!iconMode) return;
        int width = Math.max(getSuggestedMinimumWidth(), getPaddingLeft() + iconSize + getPaddingRight());
        setMeasuredDimension(resolveSizeAndState(Math.max(iconMinWidth, width), widthSpec, 0), getMeasuredHeightAndState());
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (!iconMode) {
            super.onDraw(canvas);
            return;
        }
        int left = (getWidth() + getPaddingLeft() - getPaddingRight() - iconSize) / 2;
        int top = (getHeight() + getPaddingTop() - getPaddingBottom() - iconSize) / 2;
        if (icon == null) {
            drawSymbol(canvas, left, top);
        } else {
            icon.setBounds(left, top, left + iconSize, top + iconSize);
            icon.setTint(getCurrentTextColor());
            icon.draw(canvas);
        }
    }

    private void drawSymbol(Canvas canvas, int left, int top) {
        if (symbol == null) return;
        float border = iconSize / 16f;
        float radius = iconSize / 5f;
        badge.setColor(getCurrentTextColor());
        badge.setStyle(Paint.Style.STROKE);
        badge.setStrokeWidth(border);
        canvas.drawRoundRect(left + border, top + border, left + iconSize - border, top + iconSize - border, radius, radius, badge);
        badge.setStyle(Paint.Style.FILL);
        badge.setTypeface(getTypeface());
        badge.setTextSize(iconSize * 0.65f);
        float x = left + (iconSize - badge.measureText(symbol)) / 2;
        float y = top + (iconSize - badge.ascent() - badge.descent()) / 2;
        canvas.drawText(symbol, x, y, badge);
    }
}
