package com.github.catvod.runtime;

import android.graphics.Bitmap;

import com.github.catvod.utils.RuntimeModule;

import java.io.Closeable;
import java.io.IOException;

public interface OcrRuntime extends RuntimePlugin {

    enum Model {
        LATIN, CHINESE, JAPANESE, KOREAN;

        public boolean isAvailable() throws IOException {
            return RuntimeModule.OCR.isInstalled() && (this != KOREAN || RuntimeModule.OCR.supportsKoreanOcr());
        }
    }

    interface Session extends Closeable {

        String recognize(Bitmap bitmap) throws IOException;
    }

    Session open(Model model);
}
