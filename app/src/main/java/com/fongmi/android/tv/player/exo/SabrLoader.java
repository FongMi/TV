package com.fongmi.android.tv.player.exo;

import android.net.Uri;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.ParserException;
import androidx.media3.common.PlaybackException;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSourceException;
import androidx.media3.datasource.IndexedDataSource;
import androidx.media3.datasource.IndexedDataSource.Chunk;
import androidx.media3.datasource.SchemeDataSource;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;

import com.fongmi.android.tv.player.extractor.SabrSource;
import com.github.catvod.runtime.NewPipeRuntime;
import com.github.catvod.runtime.NewPipeRuntime.Segment;
import com.github.catvod.runtime.NewPipeRuntime.Session;
import com.github.catvod.runtime.NewPipeRuntime.VerificationException;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import okhttp3.Call;
import okhttp3.Request;

public final class SabrLoader {

    static final DefaultLoadErrorHandlingPolicy LOAD_POLICY = new DefaultLoadErrorHandlingPolicy() {
        @Override
        public long getRetryDelayMsFor(@NonNull LoadErrorInfo info) {
            if (SabrSource.verificationError(info.exception) != null) return C.TIME_UNSET;
            return super.getRetryDelayMsFor(info);
        }
    };

    private static final int CACHE_BYTES = 16 * 1024 * 1024;
    private static final int MAX_LOAD_ATTEMPTS = 6;

    private final Map<Key, byte[]> segments = new LinkedHashMap<>();
    private final Map<String, Track> tracks = new LinkedHashMap<>();
    private final SabrSource source;
    private final Call.Factory calls;
    private final CallCancellation cancellation;
    private final PoTokenWebViewMinter tokenMinter;
    private Track activeAudio;
    private Track activeVideo;
    private volatile DataSourceException verificationError;
    private PlaybackSession playbackSession;
    private int cachedBytes;
    private long resumeAt;

    public SabrLoader(SabrSource source, Call.Factory calls) {
        this.source = source;
        this.cancellation = new CallCancellation(calls);
        this.calls = cancellation::newCall;
        this.tokenMinter = new PoTokenWebViewMinter(this.calls);
        for (int i = 0; i < source.audios().size(); i++) tracks.put(source.audioUrl(i), new Track(source.audios().get(i).track(), true, i));
        for (int i = 0; i < source.videos().size(); i++) tracks.put(source.videoUrl(i), new Track(source.videos().get(i).track(), false, i));
        activeAudio = tracks.get(source.audioUrl(0));
        activeVideo = tracks.get(source.videoUrl(0));
    }

    private void checkVerification() throws DataSourceException {
        if (verificationError != null) throw verificationError;
    }

    DataSource.Factory wrap(DataSource.Factory upstream) {
        return SchemeDataSource.factory("sabr", this::createDataSource, upstream);
    }

    public DataSource createDataSource() {
        return new IndexedDataSource(this::openReader, true);
    }

    public void cancel() {
        cancellation.cancel();
    }

    private IndexedDataSource.Reader openReader(Uri uri) throws IOException {
        Track track = open(uri);
        return new IndexedDataSource.Reader() {
            @Override
            public long getLength() {
                return track.length();
            }

            @Override
            public Chunk getChunk(long position) throws IOException {
                return chunk(track, position);
            }

            @Override
            public void checkReadable() throws IOException {
                checkVerification();
            }
        };
    }

    private synchronized Track open(Uri uri) throws IOException {
        Track track = track(uri);
        checkVerification();
        if (track.header == null) load(track, 0);
        return track;
    }

    private Track track(Uri uri) throws IOException {
        Track track = tracks.get(uri.toString());
        if (track == null) throw new IOException("Unknown SABR track");
        return track;
    }

    private synchronized Chunk chunk(Track track, long position) throws IOException {
        checkVerification();
        if (position < track.header.data.length) return new Chunk(0, track.header.data);
        int sequence = track.header.index.sequence(position);
        Key key = new Key(track, sequence);
        if (!segments.containsKey(key)) load(track, sequence);
        byte[] data = segments.remove(key);
        if (track.header.index.size(sequence) != data.length) {
            cachedBytes -= data.length;
            throw ParserException.createForMalformedContainer("SABR segment size differs from index", null);
        }
        segments.put(key, data);
        if (track.audio) activeAudio = track;
        else activeVideo = track;
        return new Chunk(track.header.index.offset(sequence), data);
    }

    private void load(Track track, int sequence) throws IOException {
        cancellation.begin();
        try {
            loadSegment(track, sequence);
        } finally {
            cancellation.end();
        }
    }

    private void loadSegment(Track track, int sequence) throws IOException {
        Key target = new Key(track, sequence);
        long position = sequence == 0 ? 0 : track.header.index.time(sequence);
        try {
            PlaybackSession playback = session(track);
            for (int i = 0; i < MAX_LOAD_ATTEMPTS; i++) {
                awaitPlayback();
                boolean canContinue = playback.session.load(position, playback.initialized, (items, delayMs) -> store(playback, items, delayMs));
                if (isCached(target)) return;
                if (!canContinue) break;
            }
            if (playback.session.isVerificationPending()) throw new VerificationException(false, null);
        } catch (VerificationException e) {
            if (isCached(target)) return;
            verificationError = new DataSourceException(e, e.isRequired() ? PlaybackException.ERROR_CODE_IO_NO_PERMISSION : PlaybackException.ERROR_CODE_TIMEOUT);
            throw verificationError;
        }
        throw new IOException("Missing SABR segment " + track.format.id() + "/" + sequence);
    }

    private void awaitPlayback() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        long delay = resumeAt - SystemClock.elapsedRealtime();
        if (delay <= 0) return;
        try {
            Thread.sleep(delay);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException();
        }
    }

    private PlaybackSession session(Track track) throws IOException {
        Track audio = track.audio ? track : activeAudio;
        Track video = track.audio ? activeVideo : track;
        if (playbackSession != null && playbackSession.audio == audio && playbackSession.video == video) return playbackSession;
        try {
            Session session = source.factory().open(calls, source.audios().get(audio.index), source.videos().get(video.index), tokenMinter);
            return playbackSession = new PlaybackSession(audio, video, session);
        } catch (IllegalArgumentException e) {
            throw ParserException.createForMalformedContainer("Invalid SABR configuration", e);
        }
    }

    private boolean isCached(Key key) {
        if (key.sequence != 0) return segments.containsKey(key);
        return key.track.header != null;
    }

    private boolean store(PlaybackSession playback, List<Segment> items, int delayMs) throws IOException {
        long resume = SystemClock.elapsedRealtime() + delayMs;
        Map<Key, byte[]> batch = new LinkedHashMap<>();
        boolean progress = false;
        int received = 0;
        for (Segment segment : items) {
            byte[] bytes = segment.data();
            received += bytes.length;
            Key key = new Key(playback.track(segment.id()), segment.sequence());
            if (!isCached(key)) progress = true;
            byte[] previous = batch.put(key, bytes);
            if (previous != null && !Arrays.equals(previous, bytes)) throw ParserException.createForMalformedContainer("Conflicting SABR segments", null);
        }
        prepareTracks(playback, batch);
        cache(batch, Math.max(CACHE_BYTES, received));
        if (!items.isEmpty()) playback.initialized = playback.audio.header != null || playback.video.header != null;
        resumeAt = resume;
        return progress;
    }

    private void prepareTracks(PlaybackSession playback, Map<Key, byte[]> batch) throws IOException {
        Track audio = playback.audio;
        Track video = playback.video;
        Header audioHeader = audio.prepare(batch.remove(new Key(audio, 0)));
        Header videoHeader = video.prepare(batch.remove(new Key(video, 0)));
        for (Map.Entry<Key, byte[]> entry : batch.entrySet()) {
            Key key = entry.getKey();
            Header header = key.track == audio ? audioHeader : videoHeader;
            if (header != null) validateSegment(header, key, entry.getValue());
        }
        audio.header = audioHeader;
        video.header = videoHeader;
    }

    private void validateSegment(Header header, Key key, byte[] data) throws ParserException {
        long size = header.index.size(key.sequence);
        if (size != data.length) throw ParserException.createForMalformedContainer("SABR segment size differs from index", null);
        byte[] cached = segments.get(key);
        if (cached != null && cached.length == size && !Arrays.equals(cached, data)) throw ParserException.createForMalformedContainer("Conflicting SABR segments", null);
    }

    private void cache(Map<Key, byte[]> batch, int limit) {
        for (Map.Entry<Key, byte[]> entry : batch.entrySet()) {
            byte[] previous = segments.remove(entry.getKey());
            segments.put(entry.getKey(), entry.getValue());
            cachedBytes += entry.getValue().length - (previous == null ? 0 : previous.length);
        }
        while (cachedBytes > limit) cachedBytes -= segments.remove(segments.keySet().iterator().next()).length;
    }

    private static final class CallCancellation {

        private final Call.Factory factory;
        @Nullable private Thread thread;
        @Nullable private Call call;
        private boolean canceled;

        private CallCancellation(Call.Factory factory) {
            this.factory = factory;
        }

        synchronized void begin() throws InterruptedIOException {
            if (canceled) throw new InterruptedIOException();
            thread = Thread.currentThread();
        }

        synchronized Call newCall(Request request) {
            Call next = factory.newCall(request);
            if (canceled) next.cancel();
            else call = next;
            return next;
        }

        synchronized void end() {
            if (canceled) Thread.interrupted();
            thread = null;
            call = null;
        }

        synchronized void cancel() {
            canceled = true;
            if (thread != null) thread.interrupt();
            if (call != null) call.cancel();
        }
    }

    private static final class Track {

        private final NewPipeRuntime.Track format;
        private final boolean audio;
        private final int index;
        private Header header;

        private Track(NewPipeRuntime.Track format, boolean audio, int index) {
            this.format = format;
            this.audio = audio;
            this.index = index;
        }

        @Nullable
        private Header prepare(@Nullable byte[] bytes) throws IOException {
            if (bytes == null) return header;
            if (header == null) return new Header(bytes, SabrIndex.parse(format, bytes));
            if (!Arrays.equals(header.data, bytes)) throw ParserException.createForMalformedContainer("SABR track initialization changed", null);
            return header;
        }

        private long length() {
            return header.index.length();
        }
    }

    private static final class PlaybackSession {

        private final Track audio;
        private final Track video;
        private final Session session;
        private boolean initialized;

        private PlaybackSession(Track audio, Track video, Session session) {
            this.audio = audio;
            this.video = video;
            this.session = session;
        }

        private Track track(int itag) throws ParserException {
            if (itag == audio.format.id()) return audio;
            if (itag == video.format.id()) return video;
            throw ParserException.createForMalformedContainer("Unexpected SABR track " + itag, null);
        }
    }

    private record Header(byte[] data, SabrIndex index) {}

    private record Key(Track track, int sequence) {}
}
