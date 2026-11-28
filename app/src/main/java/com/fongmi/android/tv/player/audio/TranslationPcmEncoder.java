package com.fongmi.android.tv.player.audio;

import androidx.media3.common.C;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.audio.AudioProcessor.AudioFormat;
import androidx.media3.common.audio.SonicAudioProcessor;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

final class TranslationPcmEncoder {

    private static final byte[] EMPTY_PCM = new byte[0];

    private final SonicAudioProcessor resampler;
    private final int channelCount;
    private ByteBuffer mono = AudioProcessor.EMPTY_BUFFER;

    TranslationPcmEncoder(AudioFormat source, int targetSampleRate) {
        channelCount = source.channelCount;
        resampler = source.sampleRate == targetSampleRate ? null : createResampler(source.sampleRate, targetSampleRate);
    }

    private static SonicAudioProcessor createResampler(int sampleRate, int targetSampleRate) {
        SonicAudioProcessor sonic = new SonicAudioProcessor();
        sonic.setOutputSampleRateHz(targetSampleRate);
        try {
            sonic.configure(new AudioFormat(sampleRate, 1, C.ENCODING_PCM_16BIT));
        } catch (AudioProcessor.UnhandledAudioFormatException e) {
            throw new IllegalArgumentException(e);
        }
        sonic.flush(AudioProcessor.StreamMetadata.DEFAULT);
        return sonic;
    }

    byte[] encode(byte[] pcm) {
        if (channelCount == 1 && resampler == null) return pcm;
        ByteBuffer input = ByteBuffer.wrap(pcm).order(ByteOrder.nativeOrder());
        ByteBuffer samples = channelCount == 1 ? input : downmix(input);
        if (resampler == null) return copySamples(samples);
        resampler.queueInput(samples);
        return copySamples(resampler.getOutput());
    }

    byte[] finish() {
        if (resampler == null) return EMPTY_PCM;
        resampler.queueEndOfStream();
        return copySamples(resampler.getOutput());
    }

    private static byte[] copySamples(ByteBuffer samples) {
        if (!samples.hasRemaining()) return EMPTY_PCM;
        byte[] output = new byte[samples.remaining()];
        samples.get(output);
        return output;
    }

    private ByteBuffer downmix(ByteBuffer source) {
        int size = source.remaining() / channelCount;
        if (mono.capacity() < size) mono = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder());
        mono.clear();
        while (source.hasRemaining()) mono.putShort(averageFrame(source));
        mono.flip();
        return mono;
    }

    private short averageFrame(ByteBuffer source) {
        int sum = 0;
        for (int channel = 0; channel < channelCount; channel++) sum += source.getShort();
        return (short) (sum / channelCount);
    }
}
