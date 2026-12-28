package com.fongmi.android.tv.ui.custom;

import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.util.StateSet;
import android.view.View;

import androidx.annotation.Keep;
import androidx.annotation.RequiresApi;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.shape.MaterialShapeDrawable;
import com.google.android.material.shape.ShapeAppearanceModel;
import com.google.android.material.shape.ShapeAppearancePathProvider;

@Keep
public final class PressRippleDrawable extends RippleDrawable {

    private static final int[] ENABLED_PRESSED = { android.R.attr.state_enabled, android.R.attr.state_pressed };
    private static final ShapeAppearancePathProvider PATH_PROVIDER = new ShapeAppearancePathProvider();

    private final Rect maskBounds = new Rect();
    private final Path maskPath = new Path();
    private ShapeAppearanceModel maskShape;

    public PressRippleDrawable() {
        super(ColorStateList.valueOf(Color.TRANSPARENT), null, null);
    }

    @Override
    protected boolean onStateChange(int[] state) {
        boolean pressed = StateSet.stateSetMatches(ENABLED_PRESSED, state);
        if (pressed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) clearBackgroundEffect();
        return super.onStateChange(pressed ? ENABLED_PRESSED : StateSet.NOTHING);
    }

    @Override
    public void draw(Canvas canvas) {
        View view = getCallback() instanceof View owner && owner.getForeground() == this ? owner : null;
        int scrollX = view == null ? 0 : view.getScrollX();
        int scrollY = view == null ? 0 : view.getScrollY();
        MaterialShapeDrawable mask = getMaterialMask();
        if (mask == null && scrollX == 0 && scrollY == 0) {
            super.draw(canvas);
            return;
        }
        int save = canvas.save();
        canvas.translate(scrollX, scrollY);
        if (mask != null) canvas.clipPath(getMaskPath(mask));
        super.draw(canvas);
        canvas.restoreToCount(save);
    }

    private MaterialShapeDrawable getMaterialMask() {
        if (getCallback() instanceof Chip chip && chip.getChipDrawable() instanceof MaterialShapeDrawable mask) return mask;
        if (getCallback() instanceof MaterialButton button && button.getBackground() instanceof RippleDrawable background && background.findDrawableByLayerId(android.R.id.mask) instanceof MaterialShapeDrawable mask) return mask;
        return null;
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private void clearBackgroundEffect() {
        if (!(getCallback() instanceof View view) || !(view instanceof MaterialButton || view instanceof Chip)) return;
        if (view.getBackground() instanceof RippleDrawable background && background.getEffectColor().getDefaultColor() != Color.TRANSPARENT) background.setEffectColor(ColorStateList.valueOf(Color.TRANSPARENT));
    }

    private Path getMaskPath(MaterialShapeDrawable mask) {
        Rect bounds = mask.getBounds();
        ShapeAppearanceModel shape = mask.getShapeAppearanceModel();
        if (maskShape != shape || !maskBounds.equals(bounds)) {
            maskShape = shape;
            maskBounds.set(bounds);
            PATH_PROVIDER.calculatePath(shape, 1f, new RectF(bounds), maskPath);
        }
        return maskPath;
    }

    @Override
    public ConstantState getConstantState() {
        return null;
    }
}
