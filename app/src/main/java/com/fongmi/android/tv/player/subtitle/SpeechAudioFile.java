package com.fongmi.android.tv.player.subtitle;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.audio.Pcm16AudioBuffers;
import androidx.media3.muxer.BufferInfo;
import androidx.media3.muxer.FileOutputStreamSeekableMuxerOutput;
import androidx.media3.muxer.MuxerException;
import androidx.media3.muxer.WavMuxer;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

final class SpeechAudioFile {

    private SpeechAudioFile() {
    }

    static void write(File file, ByteBuffer pcm, int sampleRate, int channels) throws IOException {
        Format format = new Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW).setPcmEncoding(C.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate).setChannelCount(channels).build();
        try (WavMuxer output = new WavMuxer(new FileOutputStreamSeekableMuxerOutput(new FileOutputStream(file)))) {
            int track = output.addTrack(format);
            output.writeSampleData(track, pcm, new BufferInfo(0, pcm.remaining(), 0));
        } catch (MuxerException error) {
            throw new IOException(error);
        }
    }

    record Pcm(ByteBuffer data, int sampleRate, int channels) {

        void write(File file) throws IOException {
            SpeechAudioFile.write(file, data.duplicate(), sampleRate, channels);
        }

        void writeMonoIfStereo(File file) throws IOException {
            if (channels != 2) {
                write(file);
                return;
            }
            ByteBuffer mono;
            try {
                mono = Pcm16AudioBuffers.downmixStereo(data.duplicate().order(ByteOrder.LITTLE_ENDIAN), sampleRate);
            } catch (IllegalArgumentException e) {
                throw new IOException("Invalid stereo speech samples", e);
            }
            SpeechAudioFile.write(file, mono, sampleRate, 1);
        }

        void write(File file, long startMs, long endMs) throws IOException {
            if (startMs < 0 || endMs <= startMs) throw new IOException("Missing samples for speech segment");
            ByteBuffer samples = Pcm16AudioBuffers.slice(data, sampleRate, channels, startMs, endMs);
            if (!samples.hasRemaining()) throw new IOException("Missing samples for speech segment");
            SpeechAudioFile.write(file, samples, sampleRate, channels);
        }

        Pcm sliceFrom(long startMs) {
            return new Pcm(Pcm16AudioBuffers.slice(data, sampleRate, channels, startMs, Long.MAX_VALUE), sampleRate, channels);
        }
    }
}
