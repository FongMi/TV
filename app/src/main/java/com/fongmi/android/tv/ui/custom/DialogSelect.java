package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.graphics.Color;
import android.text.TextUtils;
import android.text.method.SingleLineTransformationMethod;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;

public final class DialogSelect extends MaterialAutoCompleteTextView {

    private int checked = -1;
    private int labelWidth;

    public DialogSelect(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    public void ellipsizeMiddle() {
        setTransformationMethod(new SingleLineTransformationMethod() {
            @Override
            public CharSequence getTransformation(CharSequence source, View view) {
                CharSequence label = super.getTransformation(source, view);
                return labelWidth > 0 ? TextUtils.ellipsize(label, getPaint(), labelWidth, TextUtils.TruncateAt.MIDDLE, true, null) : label;
            }
        });
        addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> updateLabelWidth());
    }

    private void updateLabelWidth() {
        int width = getWidth() - getCompoundPaddingLeft() - getCompoundPaddingRight();
        if (width <= 0 || width == labelWidth) return;
        labelWidth = width;
        setText(getText(), false);
    }

    public void setOptions(String[] labels) {
        if (Util.isLeanback()) setAdapter(new OptionAdapter(labels));
        else setSimpleItems(labels);
    }

    public void setChoice(int position, String label) {
        checked = position;
        setText(label, false);
    }

    @Override
    public void showDropDown() {
        boolean opening = !isPopupShowing();
        super.showDropDown();
        if (opening && Util.isLeanback()) post(this::focusChoice);
    }

    private void focusChoice() {
        if (isPopupShowing() && getAdapter().getCount() > 0) setListSelection(Math.max(0, checked));
    }

    private final class OptionAdapter extends ArrayAdapter<String> {

        private final int background;
        private final int text;
        private final int selectedText;

        private OptionAdapter(String[] labels) {
            super(DialogSelect.this.getContext(), R.layout.item_translation_model, labels);
            background = MaterialColors.getColor(DialogSelect.this, com.google.android.material.R.attr.colorSecondaryContainer);
            text = MaterialColors.getColor(DialogSelect.this, com.google.android.material.R.attr.colorOnSurface);
            selectedText = MaterialColors.getColor(DialogSelect.this, com.google.android.material.R.attr.colorOnSecondaryContainer);
        }

        @NonNull
        @Override
        public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
            TextView view = (TextView) super.getView(position, convertView, parent);
            boolean selected = position == checked;
            view.setBackgroundColor(selected ? background : Color.TRANSPARENT);
            view.setTextColor(selected ? selectedText : text);
            return view;
        }
    }
}
