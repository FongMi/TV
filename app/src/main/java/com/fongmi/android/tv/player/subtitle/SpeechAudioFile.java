package com.fongmi.android.tv.player.subtitle;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.muxer.BufferInfo;
import androidx.media3.muxer.FileOutputStreamSeekableMuxerOutput;
import androidx.media3.muxer.MuxerException;
import androidx.media3.muxer.WavMuxer;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;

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

        void write(File file, long startMs, long endMs) throws IOException {
            int stride = channels * Short.BYTES;
            int start = Math.toIntExact(startMs * sampleRate / 1000 * stride);
            int end = (int) Math.min(data.limit(), endMs * sampleRate / 1000 * stride);
            if (start < 0 || start >= end) throw new IOException("Missing samples for speech segment");
            ByteBuffer samples = data.duplicate();
            samples.limit(end);
            samples.position(start);
            SpeechAudioFile.write(file, samples.slice(), sampleRate, channels);
        }
    }
}
