package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.fongmi.android.tv.utils.KeyUtil;

public class CustomLeftRightLayout extends LinearLayout {

    private RightListener rightListener;

    public CustomLeftRightLayout(@NonNull Context context) {
        super(context);
    }

    public CustomLeftRightLayout(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    public void setRightListener(RightListener rightListener) {
        this.rightListener = rightListener;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (rightListener == null || !KeyUtil.isActionDown(event) || !KeyUtil.isRightKey(event)) return super.dispatchKeyEvent(event);
        rightListener.onRight();
        return true;
    }

    public interface RightListener {

        void onRight();
    }
}
