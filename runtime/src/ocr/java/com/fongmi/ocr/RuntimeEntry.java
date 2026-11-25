package com.fongmi.ocr;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.AssetManager;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;

import com.github.catvod.Runtime;
import com.github.catvod.runtime.OcrRuntime;
import com.github.catvod.utils.RuntimeModule;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.common.internal.CommonComponentRegistrar;
import com.google.mlkit.common.sdkinternal.MlKitContext;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.common.internal.VisionCommonRegistrar;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;
import com.google.mlkit.vision.text.internal.TextRegistrar;
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions;
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public final class RuntimeEntry implements OcrRuntime {

    public RuntimeEntry() throws IOException, PackageManager.NameNotFoundException {
        Context context = new ModuleContext(Runtime.context(), RuntimeModule.OCR.getPackageContext());
        MlKitContext.initializeIfNeeded(context, List.of(new CommonComponentRegistrar(), new VisionCommonRegistrar(), new TextRegistrar()));
    }

    @Override
    public Session open(Model model) {
        TextRecognizer recognizer = switch (model) {
            case LATIN -> TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
            case CHINESE -> TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build());
            case JAPANESE -> TextRecognition.getClient(new JapaneseTextRecognizerOptions.Builder().build());
            case KOREAN -> TextRecognition.getClient(new KoreanTextRecognizerOptions.Builder().build());
        };
        return new RecognitionSession(recognizer);
    }

    @Override
    public void check() throws IOException {
        Bitmap sample = Bitmap.createBitmap(256, 96, Bitmap.Config.ARGB_8888);
        try (Session session = open(Model.LATIN)) {
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setColor(Color.WHITE);
            paint.setTextSize(54);
            new Canvas(sample).drawText("TEST", 24, 66, paint);
            if (!"TEST".equals(session.recognize(sample))) throw new IOException("OCR test text did not match");
        } finally {
            sample.recycle();
        }
    }

    private record RecognitionSession(TextRecognizer recognizer) implements Session {

        @Override
        public String recognize(Bitmap bitmap) throws IOException {
            Bitmap image = Bitmap.createBitmap(bitmap.getWidth(), bitmap.getHeight(), Bitmap.Config.ARGB_8888);
            Task<Text> request = process(image, bitmap);
            request.addOnCompleteListener(Runnable::run, ignored -> image.recycle());
            try {
                return Tasks.await(request, 15, TimeUnit.SECONDS).getText().strip();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException();
            } catch (ExecutionException | TimeoutException e) {
                throw new IOException("Text recognition failed", e);
            }
        }

        private Task<Text> process(Bitmap image, Bitmap subtitle) {
            try {
                Canvas canvas = new Canvas(image);
                canvas.drawColor(Color.BLACK);
                canvas.drawBitmap(subtitle, 0, 0, null);
                return recognizer.process(InputImage.fromBitmap(image, 0));
            } catch (RuntimeException | LinkageError e) {
                image.recycle();
                throw e;
            }
        }

        @Override
        public void close() {
            recognizer.close();
        }
    }

    private static final class ModuleContext extends ContextWrapper {

        private final Context module;

        ModuleContext(Context host, Context module) {
            super(host);
            this.module = module;
        }

        @Override
        public Context getApplicationContext() {
            return this;
        }

        @Override
        public AssetManager getAssets() {
            return module.getAssets();
        }

        @Override
        public Resources getResources() {
            return module.getResources();
        }

        @Override
        public String getPackageName() {
            return module.getPackageName();
        }

        @Override
        public ApplicationInfo getApplicationInfo() {
            return module.getApplicationInfo();
        }

        @Override
        public ClassLoader getClassLoader() {
            return RuntimeEntry.class.getClassLoader();
        }
    }
}
