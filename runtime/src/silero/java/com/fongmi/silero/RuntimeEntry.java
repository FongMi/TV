package com.fongmi.silero;

import android.content.pm.PackageManager;

import com.github.catvod.runtime.SileroRuntime;
import com.github.catvod.utils.Path;
import com.github.catvod.utils.RuntimeModule;

import java.io.IOException;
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

        private final OrtEnvironment environment;
        private final OrtSession model;
        private final float[] input = new float[CONTEXT_SAMPLES + FRAME_SAMPLES];
        private final float[] state = new float[2 * STATE_SAMPLES];

        Detector(OrtEnvironment environment, OrtSession model) {
            this.environment = environment;
            this.model = model;
        }

        @Override
        public float score(float[] samples) throws IOException {
            if (samples.length != FRAME_SAMPLES) throw new IllegalArgumentException("Invalid speech frame size");
            System.arraycopy(samples, 0, input, CONTEXT_SAMPLES, samples.length);
            try (OnnxTensor audio = OnnxTensor.createTensor(environment, FloatBuffer.wrap(input), new long[]{1, input.length});
                 OnnxTensor memories = OnnxTensor.createTensor(environment, FloatBuffer.wrap(state), new long[]{2, 1, STATE_SAMPLES});
                 OnnxTensor sampleRate = OnnxTensor.createTensor(environment, LongBuffer.wrap(new long[]{SAMPLE_RATE}), new long[0]);
                 OrtSession.Result values = model.run(Map.of("input", audio, "state", memories, "sr", sampleRate))) {
                updateState((float[][][]) values.get(1).getValue(), samples);
                return ((float[][]) values.get(0).getValue())[0][0];
            } catch (OrtException error) {
                throw new IOException("Speech boundary detection failed", error);
            }
        }

        private void updateState(float[][][] updated, float[] samples) {
            System.arraycopy(updated[0][0], 0, state, 0, STATE_SAMPLES);
            System.arraycopy(updated[1][0], 0, state, STATE_SAMPLES, STATE_SAMPLES);
            System.arraycopy(samples, samples.length - CONTEXT_SAMPLES, input, 0, CONTEXT_SAMPLES);
        }
    }
}
