package com.fongmi.android.tv.player.subtitle;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.audio.AudioMixingUtil;
import androidx.media3.common.audio.AudioProcessor.AudioFormat;
import androidx.media3.common.audio.ChannelMixingMatrix;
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

    private static final ChannelMixingMatrix STEREO_TO_MONO = ChannelMixingMatrix.createForConstantGain(2, 1);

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
            ByteBuffer stereo = data.duplicate().order(ByteOrder.LITTLE_ENDIAN);
            AudioFormat inputFormat = new AudioFormat(sampleRate, channels, C.ENCODING_PCM_16BIT);
            if (stereo.remaining() % inputFormat.bytesPerFrame != 0) throw new IOException("Incomplete stereo speech samples");
            AudioFormat outputFormat = new AudioFormat(sampleRate, 1, C.ENCODING_PCM_16BIT);
            ByteBuffer mono = ByteBuffer.allocate(stereo.remaining() / 2).order(ByteOrder.LITTLE_ENDIAN);
            AudioMixingUtil.mix(stereo, inputFormat, mono, outputFormat, STEREO_TO_MONO, stereo.remaining() / inputFormat.bytesPerFrame, false, true);
            mono.flip();
            SpeechAudioFile.write(file, mono, sampleRate, 1);
        }

        void write(File file, long startMs, long endMs) throws IOException {
            int start = Math.toIntExact(offset(startMs));
            int end = (int) Math.min(data.limit(), offset(endMs));
            if (start < 0 || start >= end) throw new IOException("Missing samples for speech segment");
            SpeechAudioFile.write(file, slice(start, end), sampleRate, channels);
        }

        Pcm sliceFrom(long startMs) {
            return new Pcm(slice(Math.toIntExact(offset(startMs)), data.limit()), sampleRate, channels);
        }

        private long offset(long timeMs) {
            return timeMs * sampleRate / 1000 * (channels * Short.BYTES);
        }

        private ByteBuffer slice(int start, int end) {
            ByteBuffer samples = data.duplicate();
            samples.limit(end);
            samples.position(start);
            return samples.slice();
        }
    }
}
