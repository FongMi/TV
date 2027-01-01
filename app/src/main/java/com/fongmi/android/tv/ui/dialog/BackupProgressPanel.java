package com.fongmi.android.tv.ui.dialog;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.view.animation.LinearInterpolator;

import androidx.activity.ComponentDialog;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.StringRes;
import androidx.core.view.OneShotPreDrawListener;
import androidx.fragment.app.DialogFragment;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.ViewBackupProgressBinding;
import com.fongmi.android.tv.db.BackupProgress;
import com.google.android.material.color.MaterialColors;

final class BackupProgressPanel {

    private static final long LOG_CHARACTER_DELAY = 24;

    private final ViewBackupProgressBinding binding;
    private final int errorColor;
    private final SpannableStringBuilder log = new SpannableStringBuilder();
    private final OnBackPressedCallback pageBack = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            back();
        }
    };
    private View options;
    private View previousFocus;
    private Runnable onBack;
    private ValueAnimator logAnimator;
    private @StringRes int title;
    private int skipped;
    private int operation;

    BackupProgressPanel(ViewBackupProgressBinding binding) {
        this.binding = binding;
        errorColor = MaterialColors.getColor(binding.log, androidx.appcompat.R.attr.colorError);
        binding.progressBack.setOnClickListener(view -> back());
        getView().addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View view) {
            }

            @Override
            public void onViewDetachedFromWindow(View view) {
                finishLogAnimation();
            }
        });
    }

    void bindOptions(DialogFragment host, View options, View focus, Runnable onBack) {
        if (this.options == null) {
            host.setCancelable(true);
            if (host.requireDialog() instanceof ComponentDialog dialog) {
                var owner = host.getView() == null ? host : host.getViewLifecycleOwner();
                dialog.getOnBackPressedDispatcher().addCallback(owner, pageBack);
            }
        }
        this.options = options;
        this.onBack = () -> {
            options.setVisibility(View.VISIBLE);
            if (previousFocus == null || !previousFocus.requestFocusFromTouch()) focus.requestFocusFromTouch();
            onBack.run();
        };
    }

    void setOnBack(Runnable onBack) {
        this.onBack = onBack;
    }

    void hideTitle() {
        binding.title.setVisibility(View.GONE);
        View view = getView();
        view.setPaddingRelative(view.getPaddingStart(), 0, view.getPaddingEnd(), view.getPaddingBottom());
    }

    View getView() {
        return binding.getRoot();
    }

    View focusView() {
        return binding.progressBack.isEnabled() ? binding.progressBack : binding.logScroll;
    }

    @StringRes int title() {
        return title;
    }

    boolean isShowing() {
        return getView().getVisibility() == View.VISIBLE;
    }

    boolean isRunning() {
        return isShowing() && !binding.progressBack.isEnabled();
    }

    void back() {
        if (!binding.progressBack.isEnabled() || onBack == null) return;
        getView().setVisibility(View.GONE);
        pageBack.setEnabled(false);
        onBack.run();
    }

    BackupProgress start(@StringRes int title) {
        int current = ++operation;
        cancelLogAnimation();
        log.clear();
        log.clearSpans();
        skipped = 0;
        this.title = title;
        binding.title.setText(title);
        binding.log.setText(null);
        binding.logScroll.scrollTo(0, 0);
        showRunning();
        if (options != null && options.getVisibility() == View.VISIBLE) {
            previousFocus = options.findFocus();
            options.setVisibility(View.GONE);
        }
        getView().setVisibility(View.VISIBLE);
        pageBack.setEnabled(true);
        if (options != null) binding.logScroll.requestFocusFromTouch();
        return (message, issue) -> App.post(() -> {
            if (current == operation && isRunning()) append(message, issue);
        });
    }

    void append(String message, boolean issue) {
        if (issue) skipped++;
        addLog(message, issue);
        animateLog();
    }

    private void addLog(String message, boolean issue) {
        if (log.length() != 0) log.append('\n');
        int start = log.length();
        log.append(message);
        if (issue && start < log.length()) log.setSpan(new ForegroundColorSpan(errorColor), start, log.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private void animateLog() {
        int start = binding.log.length();
        int end = log.length();
        if (logAnimator != null || start == end) return;
        int characters = Character.codePointCount(log, start, end);
        logAnimator = ValueAnimator.ofFloat(0f, 1f);
        logAnimator.setDuration(characters * LOG_CHARACTER_DELAY);
        logAnimator.setInterpolator(new LinearInterpolator());
        logAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            private int shown;

            @Override
            public void onAnimationUpdate(@NonNull ValueAnimator animation) {
                long elapsed = Math.round(animation.getAnimatedFraction() * (double) animation.getDuration());
                int count = (int) (elapsed / LOG_CHARACTER_DELAY);
                if (count <= shown) return;
                revealLog(Character.offsetByCodePoints(log, binding.log.length(), count - shown));
                shown = count;
            }
        });
        logAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(@NonNull Animator animation) {
                logAnimator = null;
                animateLog();
            }
        });
        logAnimator.start();
    }

    private void revealLog(int end) {
        int start = binding.log.length();
        if (end <= start) return;
        boolean follow = !binding.logScroll.canScrollVertically(1);
        binding.log.append(log, start, end);
        Spannable displayed = (Spannable) binding.log.getText();
        for (ForegroundColorSpan span : log.getSpans(start, end, ForegroundColorSpan.class)) {
            displayed.setSpan(span, log.getSpanStart(span), Math.min(end, log.getSpanEnd(span)), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        if (follow) binding.logScroll.post(logScrollAction());
    }

    private Runnable logScrollAction() {
        int current = operation;
        return () -> {
            if (current == operation) binding.logScroll.scrollTo(0, binding.log.getHeight());
        };
    }

    private void finishLogAnimation() {
        cancelLogAnimation();
        revealLog(log.length());
    }

    private void cancelLogAnimation() {
        if (logAnimator == null) return;
        logAnimator.removeAllListeners();
        logAnimator.removeAllUpdateListeners();
        logAnimator.cancel();
        logAnimator = null;
    }

    void complete(@StringRes int success) {
        int message = skipped == 0 ? success : R.string.backup_progress_completed;
        finishWithLog(getView().getContext().getString(message), false);
    }

    void fail(String reason) {
        finishWithLog(reason, true);
    }

    private void finishWithLog(String message, boolean issue) {
        addLog(message, issue);
        finish();
        OneShotPreDrawListener.add(binding.logScroll, logScrollAction());
    }

    void finish() {
        finishLogAnimation();
        binding.progressBack.setText(R.string.backup_progress_back);
        DialogActions.setActionEnabled(binding.progressBack, true);
        if (getView().isShown()) binding.progressBack.requestFocusFromTouch();
    }

    void retrySkippedItem() {
        skipped = Math.max(0, skipped - 1);
        showRunning();
    }

    private void showRunning() {
        binding.progressBack.setText(R.string.backup_progress_running);
        DialogActions.setActionEnabled(binding.progressBack, false);
    }
}
