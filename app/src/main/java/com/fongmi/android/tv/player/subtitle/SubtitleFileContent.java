package com.fongmi.android.tv.player.subtitle;

import android.net.Uri;

import androidx.annotation.Nullable;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.text.SubtitleContent;
import androidx.media3.exoplayer.text.DefaultSubtitleContentLoader;
import androidx.media3.mpvplayer.MpvSubtitleContentLoader;

import com.fongmi.android.tv.player.exo.ExoMediaSourceFactory;
import com.github.catvod.utils.UriUtil;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.Set;

public final class SubtitleFileContent implements MpvSubtitleContentLoader {

    private static final Set<String> SUPPORTED_SCHEMES = Set.of("file", "content", "http", "https", "proxy");

    @Override
    public SubtitleContent load(MediaItem item, Uri uri, Format format) throws IOException {
        return load(item, uri, format, null);
    }

    SubtitleContent load(MediaItem item, Uri uri, Format format, @Nullable TranslationCancellation cancellation) throws IOException {
        if (cancellation != null) cancellation.check();
        else if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        if (!supports(uri)) return SubtitleContent.UNSUPPORTED;
        return createLoader(item, cancellation).load(item, uri, format);
    }

    byte[] read(MediaItem item, Uri uri, TranslationCancellation cancellation) throws IOException {
        if (!supports(uri)) throw new IOException("Unsupported subtitle URI");
        return createLoader(item, cancellation).readFile(uri);
    }

    static boolean supports(Uri uri) {
        return SUPPORTED_SCHEMES.contains(UriUtil.scheme(uri));
    }

    private static DefaultSubtitleContentLoader createLoader(MediaItem item, @Nullable TranslationCancellation cancellation) {
        if (cancellation == null) return new DefaultSubtitleContentLoader(ExoMediaSourceFactory.createDataSourceFactoryForMediaItem(item));
        return new DefaultSubtitleContentLoader(ExoMediaSourceFactory.createDataSourceFactoryForMediaItem(item, cancellation::track), cancellation::isCancelled);
    }
}
