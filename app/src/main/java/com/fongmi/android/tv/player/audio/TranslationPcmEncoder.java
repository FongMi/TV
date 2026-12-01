package com.fongmi.android.tv.player.audio;

import androidx.media3.common.C;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.audio.AudioProcessor.AudioFormat;
import androidx.media3.common.audio.ChannelMixingAudioProcessor;
import androidx.media3.common.audio.ChannelMixingMatrix;
import androidx.media3.common.audio.SonicAudioProcessor;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

final class TranslationPcmEncoder {

    private static final byte[] EMPTY_PCM = new byte[0];

    private final ChannelMixingAudioProcessor mixer;
    private final SonicAudioProcessor resampler;

    TranslationPcmEncoder(AudioFormat source, int targetSampleRate) {
        mixer = source.channelCount == 1 ? null : createMixer(source);
        resampler = source.sampleRate == targetSampleRate ? null : createResampler(source.sampleRate, targetSampleRate);
    }

    private static ChannelMixingAudioProcessor createMixer(AudioFormat source) {
        float[] coefficients = new float[source.channelCount];
        Arrays.fill(coefficients, 1f / source.channelCount);
        ChannelMixingAudioProcessor processor = new ChannelMixingAudioProcessor();
        processor.putChannelMixingMatrix(new ChannelMixingMatrix(source.channelCount, 1, coefficients));
        configure(processor, source);
        return processor;
    }

    private static SonicAudioProcessor createResampler(int sampleRate, int targetSampleRate) {
        SonicAudioProcessor processor = new SonicAudioProcessor();
        processor.setOutputSampleRateHz(targetSampleRate);
        configure(processor, new AudioFormat(sampleRate, 1, C.ENCODING_PCM_16BIT));
        return processor;
    }

    private static void configure(AudioProcessor processor, AudioFormat format) {
        try {
            processor.configure(format);
        } catch (AudioProcessor.UnhandledAudioFormatException error) {
            throw new IllegalArgumentException(error);
        }
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT);
    }

    byte[] encode(byte[] pcm) {
        if (mixer == null && resampler == null) return pcm;
        ByteBuffer samples = ByteBuffer.wrap(pcm).order(ByteOrder.nativeOrder());
        if (mixer != null) {
            mixer.queueInput(samples);
            samples = mixer.getOutput();
        }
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
}
