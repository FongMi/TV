package com.fongmi.android.tv.ui.custom;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.text.Layout;
import android.util.AttributeSet;
import android.view.animation.Animation;
import android.view.animation.LinearInterpolator;
import android.view.animation.TranslateAnimation;
import android.widget.TextView;
import android.widget.ViewAnimator;

import androidx.core.view.OneShotPreDrawListener;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.db.dao.KeepDao;
import com.fongmi.android.tv.setting.Setting;

import java.util.List;

public class KeepClockView extends ViewAnimator {

    private static final int FLIP_DURATION = 240;
    private static final int DISPLAY_DURATION = 3000;
    private static final int MARQUEE_DELAY = 1000;
    private static final int MARQUEE_SPEED = 60;
    private static final int MAX_MARQUEE_DURATION = 12000;

    private final Runnable advance = this::advance;
    private final Runnable showNotice = this::showNotice;
    private final Runnable finish = this::finish;
    private List<KeepDao.Notice> notices = List.of();
    private int position;
    private OneShotPreDrawListener pendingLayout;
    private ValueAnimator marquee;
    private Runnable onFinish;

    public KeepClockView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setAnimateFirstView(false);
        setInAnimation(slide(1, 0, FLIP_DURATION));
        setOutAnimation(slide(0, -1, FLIP_DURATION));
    }

    private Animation slide(float from, float to, int duration) {
        Animation animation = new TranslateAnimation(Animation.RELATIVE_TO_SELF, 0, Animation.RELATIVE_TO_SELF, 0, Animation.RELATIVE_TO_SELF, from, Animation.RELATIVE_TO_SELF, to);
        animation.setDuration(duration);
        return animation;
    }

    @Override
    protected void onMeasure(int width, int height) {
        if (MeasureSpec.getMode(width) == MeasureSpec.AT_MOST) width = MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(width) * 2 / 3, MeasureSpec.AT_MOST);
        super.onMeasure(width, height);
    }

    public boolean isPlaying() {
        return !notices.isEmpty();
    }

    public void play(List<KeepDao.Notice> notices, Runnable onFinish) {
        if (isPlaying() || notices.isEmpty()) return;
        this.notices = notices;
        this.onFinish = onFinish;
        position = 0;
        showNotice();
    }

    private void advance() {
        if (position == notices.size()) {
            setDisplayedChild(0);
            App.post(finish, FLIP_DURATION);
            return;
        }
        Animation out = slide(0, -1, FLIP_DURATION / 2);
        out.setFillAfter(true);
        getCurrentView().startAnimation(out);
        App.post(showNotice, FLIP_DURATION / 2);
    }

    private void showNotice() {
        KeepDao.Notice notice = notices.get(position++);
        TextView text = (TextView) getChildAt(1);
        text.setScrollX(0);
        text.setText(getContext().getString(R.string.keep_clock_notice, notice.name(), episodeLabel(notice)));
        if (getDisplayedChild() == 0) setDisplayedChild(1);
        else text.startAnimation(slide(1, 0, FLIP_DURATION / 2));
        pendingLayout = OneShotPreDrawListener.add(text, () -> holdNotice(text, notice.time()));
    }

    private void holdNotice(TextView text, long time) {
        pendingLayout = null;
        if (position == notices.size() || time != notices.get(position).time()) Setting.putKeepNotice(time);
        Layout layout = text.getLayout();
        int width = text.getWidth() - text.getTotalPaddingLeft() - text.getTotalPaddingRight();
        if (width <= 0 || layout == null || layout.getLineWidth(0) <= width) {
            App.post(advance, DISPLAY_DURATION);
            return;
        }
        int left = (int) Math.floor(layout.getLineLeft(0));
        int right = (int) Math.ceil(layout.getLineRight(0)) - width;
        boolean rtl = layout.getParagraphDirection(0) == Layout.DIR_RIGHT_TO_LEFT;
        startMarquee(text, rtl ? right : left, rtl ? left : right);
    }

    private void startMarquee(TextView text, int from, int to) {
        float speed = MARQUEE_SPEED * getResources().getDisplayMetrics().density;
        int duration = Math.min(Math.round(Math.abs(to - from) * 1000f / speed), MAX_MARQUEE_DURATION);
        text.setScrollX(from);
        marquee = ValueAnimator.ofInt(from, to);
        marquee.setDuration(duration);
        marquee.setStartDelay(MARQUEE_DELAY);
        marquee.setInterpolator(new LinearInterpolator());
        marquee.addUpdateListener(animation -> text.setScrollX((int) animation.getAnimatedValue()));
        marquee.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                marquee = null;
                App.post(advance, DISPLAY_DURATION - MARQUEE_DELAY);
            }
        });
        marquee.start();
    }

    private String episodeLabel(KeepDao.Notice notice) {
        var episode = notice.episode();
        if (episode.season() < 0 && episode.part() <= 1) return getContext().getString(R.string.keep_clock_episode, episode.number());
        return episode.label();
    }

    private void finish() {
        clearNotice();
        notices = List.of();
        App.post(onFinish, DISPLAY_DURATION);
        onFinish = null;
    }

    private void clearNotice() {
        TextView text = (TextView) getChildAt(1);
        text.setScrollX(0);
        text.setText(null);
    }

    private void cancelMarquee() {
        if (pendingLayout != null) {
            pendingLayout.removeListener();
            pendingLayout = null;
        }
        if (marquee != null) {
            marquee.removeAllListeners();
            marquee.cancel();
            marquee = null;
        }
    }

    public void reset() {
        if (!isPlaying()) return;
        App.removeCallbacks(advance, showNotice, finish);
        cancelMarquee();
        clearNotice();
        notices = List.of();
        onFinish = null;
        for (int i = 0; i < getChildCount(); i++) getChildAt(i).clearAnimation();
        Animation in = getInAnimation();
        Animation out = getOutAnimation();
        setInAnimation(null);
        setOutAnimation(null);
        setDisplayedChild(0);
        setInAnimation(in);
        setOutAnimation(out);
    }
}
