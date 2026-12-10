package com.fongmi.silero;

import android.content.pm.PackageManager;

import com.github.catvod.runtime.SileroRuntime;
import com.github.catvod.utils.Path;
import com.github.catvod.utils.RuntimeModule;

import java.io.IOException;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.LongBuffer;
import java.util.Map;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

public final class RuntimeEntry implements SileroRuntime {

    private static final String MODEL_ASSET = "speech/silero.onnx";
    private OrtSession model;

    @Override
    public synchronized Session open() throws IOException {
        OrtEnvironment environment = OrtEnvironment.getEnvironment();
        if (model == null) model = loadModel(environment);
        return new Detector(environment, model);
    }

    @Override
    public void check() throws IOException {
        float score = open().score(new float[FRAME_SAMPLES]);
        if (!Float.isFinite(score) || score < 0 || score >= 0.5f) throw new IOException("Invalid speech probability for silence");
    }

    private OrtSession loadModel(OrtEnvironment environment) throws IOException {
        try (OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
            byte[] data = Path.readToByte(RuntimeModule.SILERO.getPackageContext().getAssets().open(MODEL_ASSET));
            options.setIntraOpNumThreads(1);
            options.setInterOpNumThreads(1);
            return environment.createSession(data, options);
        } catch (OrtException | PackageManager.NameNotFoundException error) {
            throw new IOException("Speech model loading failed", error);
        }
    }

    private static final class Detector implements Session {

        private static final int CONTEXT_SAMPLES = 64;
        private static final int STATE_SAMPLES = 128;
        private static final long[] INPUT_SHAPE = {1, CONTEXT_SAMPLES + FRAME_SAMPLES};
        private static final long[] STATE_SHAPE = {2, 1, STATE_SAMPLES};
        private static final long[] RATE_SHAPE = {};
        private static final long[] SCORE_SHAPE = {1, 1};

        private final OrtEnvironment environment;
        private final OrtSession model;
        private final FloatBuffer input = directFloats(CONTEXT_SAMPLES + FRAME_SAMPLES);
        private final LongBuffer sampleRate = directBuffer(Long.BYTES).asLongBuffer();
        private final FloatBuffer probability = directFloats(1);
        private FloatBuffer state = directFloats(2 * STATE_SAMPLES);
        private FloatBuffer nextState = directFloats(2 * STATE_SAMPLES);

        Detector(OrtEnvironment environment, OrtSession model) {
            this.environment = environment;
            this.model = model;
            sampleRate.put(0, SAMPLE_RATE);
        }

        @Override
        public float score(float[] samples) throws IOException {
            if (samples.length != FRAME_SAMPLES) throw new IllegalArgumentException("Invalid speech frame size");
            writeFrame(samples);
            try (OnnxTensor audio = OnnxTensor.createTensor(environment, input, INPUT_SHAPE);
                 OnnxTensor memories = OnnxTensor.createTensor(environment, state, STATE_SHAPE);
                 OnnxTensor rate = OnnxTensor.createTensor(environment, sampleRate, RATE_SHAPE);
                 OnnxTensor score = OnnxTensor.createTensor(environment, probability, SCORE_SHAPE);
                 OnnxTensor updated = OnnxTensor.createTensor(environment, nextState, STATE_SHAPE);
                 OrtSession.Result values = model.run(Map.of("input", audio, "state", memories, "sr", rate), Map.of("output", score, "stateN", updated))) {
                advanceFrame(samples);
                return probability.get(0);
            } catch (OrtException error) {
                throw new IOException("Speech boundary detection failed", error);
            }
        }

        private void writeFrame(float[] samples) {
            FloatBuffer frame = input.duplicate();
            ((Buffer) frame).position(CONTEXT_SAMPLES);
            frame.put(samples);
        }

        private void advanceFrame(float[] samples) {
            FloatBuffer previous = state;
            state = nextState;
            nextState = previous;
            input.duplicate().put(samples, samples.length - CONTEXT_SAMPLES, CONTEXT_SAMPLES);
        }

        private static FloatBuffer directFloats(int count) {
            return directBuffer(count * Float.BYTES).asFloatBuffer();
        }

        private static ByteBuffer directBuffer(int bytes) {
            return ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
        }
    }
}
