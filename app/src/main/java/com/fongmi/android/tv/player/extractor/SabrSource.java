package com.fongmi.android.tv.player.extractor;

import androidx.annotation.Nullable;

import com.github.catvod.runtime.NewPipeRuntime.Audio;
import com.github.catvod.runtime.NewPipeRuntime.Factory;
import com.github.catvod.runtime.NewPipeRuntime.VerificationException;
import com.github.catvod.runtime.NewPipeRuntime.Video;

public record SabrSource(String videoId, Audio audio, Video video, Factory factory) {

    public static final long TOKEN_MINT_TIMEOUT_MS = 30_000L;

    @Nullable
    public static VerificationException verificationError(@Nullable Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) if (cause instanceof VerificationException verification) return verification;
        return null;
    }

    public String trackUrl(int itag) {
        return "sabr://youtube/" + videoId + "/" + itag;
    }

    @Override
    public String toString() {
        return "SABR " + videoId;
    }
}
