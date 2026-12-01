package com.github.catvod.runtime;

import java.io.IOException;

public interface SileroRuntime extends RuntimePlugin {

    int SAMPLE_RATE = 16_000;
    int FRAME_SAMPLES = 512;

    Session open() throws IOException;

    interface Session {
        float score(float[] samples) throws IOException;
    }
}
