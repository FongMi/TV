package com.github.catvod.runtime;

import com.github.catvod.utils.RuntimeModule;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

import okhttp3.Call;

public interface NewPipeRuntime extends RuntimePlugin {

    static NewPipeRuntime get() throws IOException {
        RuntimeModule module = RuntimeModule.NEWPIPE;
        return module.entry(NewPipeRuntime.class, module.requireRevision());
    }

    Media extract(String url) throws Exception;

    List<Item> playlist(String url) throws Exception;

    record Item(String name, String url) {}

    record Subtitle(String label, String url, String language, String mimeType) {}

    record Media(String id, String title, String author, String description, String thumbnail, long duration, String live, Progressive progressive, List<Video> videos, List<Audio> audios, List<Sabr> streams, List<Subtitle> subtitles) {}

    record Progressive(String url, int height) {}

    record Track(int id, String url, String mimeType, String codec, Integer bitrate, int initStart, int initEnd, int indexStart, int indexEnd) {}

    record Video(Track track, Integer width, Integer height, Integer framerate, boolean hdr, String transfer) {}

    record Audio(Track track, Locale locale, Integer sampleRate, boolean original) {}

    record Sabr(List<Audio> audios, List<Video> videos, Factory factory) {}

    interface Factory {

        Session open(Call.Factory calls, Audio audio, Video video) throws IOException;
    }

    interface Session {

        boolean load(long positionMs, boolean initialized, Receiver receiver) throws IOException;
    }

    record Segment(int id, int sequence, byte[] data) {}

    interface Receiver {

        boolean store(List<Segment> segments, int delayMs) throws IOException;
    }

    final class VerificationException extends IOException {

        private final boolean required;

        public VerificationException(boolean required, Throwable cause) {
            super(required ? "YouTube requires playback verification" : "YouTube playback verification is still pending", cause);
            this.required = required;
        }

        public boolean isRequired() {
            return required;
        }
    }
}
