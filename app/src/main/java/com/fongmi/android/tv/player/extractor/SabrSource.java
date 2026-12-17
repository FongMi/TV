package com.fongmi.android.tv.player.extractor;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Format;

import com.github.catvod.runtime.NewPipeRuntime.Audio;
import com.github.catvod.runtime.NewPipeRuntime.Factory;
import com.github.catvod.runtime.NewPipeRuntime.VerificationException;
import com.github.catvod.runtime.NewPipeRuntime.Video;

import java.util.List;

public record SabrSource(String videoId, long durationSeconds, List<Audio> audios, List<Video> videos, Factory factory) {

    public static final long TOKEN_MINT_TIMEOUT_MS = 30_000L;

    public SabrSource(String videoId, Audio audio, Video video, Factory factory) {
        this(videoId, List.of(audio), List.of(video), factory);
    }

    public SabrSource(String videoId, List<Audio> audios, List<Video> videos, Factory factory) {
        this(videoId, C.TIME_UNSET, audios, videos, factory);
    }

    public SabrSource {
        audios = List.copyOf(audios);
        videos = List.copyOf(videos);
    }

    public Audio audio() {
        return audios.get(0);
    }

    public Video video() {
        return videos.get(0);
    }

    @Nullable
    public static VerificationException verificationError(@Nullable Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) if (cause instanceof VerificationException verification) return verification;
        return null;
    }

    public String audioUrl(int index) {
        String url = trackUrl(audios.get(index).track().id());
        return index == 0 ? url : url + "/audio/" + index;
    }

    public String videoUrl(int index) {
        String url = trackUrl(videos.get(index).track().id());
        return index == 0 ? url : url + "/video/" + index;
    }

    public Format audioFormat(int index) {
        return withDefaultSelection(YouTube.buildAudioFormat(audios.get(index)), index);
    }

    public Format videoFormat(int index) {
        return withDefaultSelection(YouTube.buildVideoFormat(videos.get(index)), index);
    }

    private Format withDefaultSelection(Format format, int index) {
        return index == 0 ? format.buildUpon().setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build() : format;
    }

    private String trackUrl(int itag) {
        return "sabr://youtube/" + videoId + "/" + itag;
    }

    @Override
    public String toString() {
        return "SABR " + videoId;
    }
}
