package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.text.Layout;
import android.text.TextUtils;
import android.util.AttributeSet;

import com.google.android.material.textview.MaterialTextView;

public final class TrackSummaryView extends MaterialTextView {

    private String video = "";
    private String audio = "";

    public TrackSummaryView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public void setFormats(String video, String audio) {
        this.video = video;
        this.audio = audio;
        setVisibility(video.isEmpty() && audio.isEmpty() ? GONE : VISIBLE);
        requestLayout();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        String summary = buildSummary(widthSpec);
        if (!TextUtils.equals(getText(), summary)) setText(summary);
        super.onMeasure(widthSpec, heightSpec);
    }

    private String buildSummary(int widthSpec) {
        if (video.isEmpty()) return audio;
        if (audio.isEmpty()) return video;
        String summary = video + "  |  " + audio;
        if (summary.indexOf('\n') >= 0) return video + "\n" + audio;
        if (MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED) return summary;
        int width = MeasureSpec.getSize(widthSpec) - getCompoundPaddingLeft() - getCompoundPaddingRight();
        return Layout.getDesiredWidth(summary, getPaint()) <= width ? summary : video + "\n" + audio;
    }
}
