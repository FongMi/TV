package com.fongmi.android.tv.player.subtitle;

import android.net.Uri;
import android.os.Build;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.text.SubtitleContent;
import androidx.media3.exoplayer.text.MatroskaSubtitleFileReader;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Service;
import com.fongmi.android.tv.utils.Notify;
import com.github.catvod.runtime.OcrRuntime;
import com.github.catvod.utils.Path;
import com.github.catvod.utils.RuntimeModule;

import java.io.File;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

public final class SubtitleTranslation {

    private static final String TAG = "TV-SubtitleTranslation";
    private static final String CACHE_VERSION = "1";
    private static final String ASS_CACHE_VERSION = "2";
    private static final String TRACK_ID_PREFIX = "translated:";
    private static final Map<File, Integer> PLAYBACK_FILES = new HashMap<>();
    private static final Map<String, File> EXPORT_FILES = new HashMap<>();

    private final SubtitleFileContent fileContent = new SubtitleFileContent();
    private final SubtitleTranslationServices.Resolver service;
    private final SubtitleTranslationCache cache;
    private final Set<File> publications = new HashSet<>();
    @Nullable private Job active;

    public SubtitleTranslation() {
        this(SubtitleTranslationServices::current, new File(App.get().getNoBackupFilesDir(), "subtitle-translations"));
    }

    SubtitleTranslation(SubtitleTranslationProvider provider, String providerId, File cacheDirectory) {
        this(() -> new SubtitleTranslationServices.Selection(provider, providerId), cacheDirectory);
    }

    SubtitleTranslation(SubtitleTranslationServices.Resolver service, File cacheDirectory) {
        this.service = service;
        this.cache = new SubtitleTranslationCache(cacheDirectory);
    }

    public record Progress(int completed, int total) {
    }

    public record Source(Uri uri, @Nullable EmbeddedSource embedded) {
    }

    public record EmbeddedSource(int trackNumber, String mimeType) {

        public boolean isBitmap() {
            return MimeTypes.APPLICATION_PGS.equals(mimeType) || MimeTypes.APPLICATION_DVBSUBS.equals(mimeType);
        }
    }

    public enum PublishResult {
        ALREADY_PRESENT, REJECTED, PENDING
    }

    public static boolean isTranslated(@Nullable String id) {
        return id != null && id.startsWith(TRACK_ID_PREFIX);
    }

    public static boolean supports(MediaItem.SubtitleConfiguration source) {
        return source.id != null && !isTranslated(source.id) && SubtitleFileContent.supports(source.uri) && isTextFile(source.mimeType);
    }

    private static boolean isTextFile(@Nullable String mimeType) {
        return MimeTypes.APPLICATION_SUBRIP.equals(mimeType) || MimeTypes.TEXT_VTT.equals(mimeType) || MimeTypes.TEXT_SSA.equals(mimeType) || MimeTypes.APPLICATION_TTML.equals(mimeType);
    }

    @Nullable
    public Progress getProgress() {
        return active == null ? null : active.progress;
    }

    @Nullable
    public Service getService() {
        return active == null ? null : active.service.provider().service();
    }

    public boolean start(MediaItem item, MediaItem.SubtitleConfiguration source, String language, String label, BooleanSupplier isCurrent, Function<MediaItem.SubtitleConfiguration, PublishResult> publish) {
        boolean ass = MimeTypes.TEXT_SSA.equals(source.mimeType);
        return start(language, label, ass, isCurrent, publish, job -> readExternal(job, item, source, language, ass));
    }

    public boolean startEmbedded(Uri uri, EmbeddedSource source, @Nullable OcrRuntime.Model model, String language, String label, BooleanSupplier isCurrent, Function<MediaItem.SubtitleConfiguration, PublishResult> publish) {
        boolean ass = MimeTypes.TEXT_SSA.equals(source.mimeType());
        return start(language, label, ass, isCurrent, publish, job -> readEmbedded(job, uri, source, model, language, ass));
    }

    private boolean start(String language, String label, boolean ass, BooleanSupplier isCurrent, Function<MediaItem.SubtitleConfiguration, PublishResult> publish, SourceReader source) {
        SubtitleTranslationServices.Selection selection;
        try {
            selection = service.resolve();
        } catch (IOException e) {
            Notify.show(SubtitleTranslationServices.errorMessage(e));
            return false;
        }
        cancel();
        Job job = new Job(isCurrent, selection);
        job.thread = new Thread(() -> translate(job, language, label, ass, publish, source), "SubtitleTranslation");
        active = job;
        job.thread.start();
        return true;
    }

    public void cancelIfStale() {
        if (active != null && !active.isCurrent.getAsBoolean()) cancel();
    }

    public void cancel() {
        Job job = active;
        if (job == null) return;
        active = null;
        job.cancellation.cancel();
        job.thread.interrupt();
    }

    private void translate(Job job, String language, String label, boolean ass, Function<MediaItem.SubtitleConfiguration, PublishResult> publish, SourceReader source) {
        File output = null;
        try {
            Input input = source.read(job);
            job.cancellation.check();
            String key = SubtitleTranslationCache.hash(ass ? ASS_CACHE_VERSION : CACHE_VERSION, job.service.cacheId(), language, input.key());
            String suffix = ass ? ".ass" : ".vtt";
            output = File.createTempFile("subtitle-translation-", suffix, App.get().getCacheDir());
            String digest = prepareTranslation(job, input, output, key, suffix);
            postPublication(job, output, label, ass, SubtitleTranslationCache.hash(key, digest), suffix, publish);
            output = null;
        } catch (IOException | RuntimeException e) {
            App.post(() -> fail(job, e));
        } finally {
            if (output != null) output.delete();
        }
    }

    private void postPublication(Job job, File output, String label, boolean ass, String trackKey, String suffix, Function<MediaItem.SubtitleConfiguration, PublishResult> publish) {
        File published = new File(output.getParentFile(), "subtitle-translation-" + trackKey + suffix);
        String mime = ass ? MimeTypes.TEXT_SSA : MimeTypes.TEXT_VTT;
        MediaItem.SubtitleConfiguration track = new MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(published)).setId(TRACK_ID_PREFIX + trackKey).setLabel(label).setMimeType(mime).build();
        App.post(() -> finish(job, output, published, track, publish));
    }

    private String prepareTranslation(Job job, Input input, File output, String key, String suffix) throws IOException {
        boolean restored = cache.restore(key, suffix, output);
        if (!restored) writeFile(input, output);
        input.checkSource();
        job.cancellation.check();
        String digest = SubtitleTranslationCache.hash(output);
        if (!restored && job.service.canCache()) cache.remember(key, suffix, output, job.cancellation);
        job.cancellation.check();
        return digest;
    }

    private static void writeFile(Input input, File output) throws IOException {
        try (Writer writer = Files.newBufferedWriter(output.toPath(), StandardCharsets.UTF_8)) {
            input.writer().write(writer);
        }
    }

    private Input readExternal(Job job, MediaItem item, MediaItem.SubtitleConfiguration source, String language, boolean ass) throws IOException {
        if (ass) {
            byte[] script = fileContent.read(item, source.uri, job.cancellation);
            return new Input("ass:" + SubtitleTranslationCache.hash(script), writer -> translateAss(job, script, language, writer), null);
        }
        Format format = new Format.Builder().setSampleMimeType(source.mimeType).build();
        SubtitleContent content = fileContent.load(item, source.uri, format, job.cancellation);
        if (content.state != SubtitleContent.State.COMPLETE || content.entries.isEmpty()) throw new IOException("No complete subtitle source");
        return new Input("text:" + SubtitleTranslationCache.hash(content, job.cancellation), writer -> translateText(job, content, language, writer), null);
    }

    private Input readEmbedded(Job job, Uri uri, EmbeddedSource source, @Nullable OcrRuntime.Model model, String language, boolean ass) throws IOException {
        EmbeddedFile file = EmbeddedFile.read(new File(Objects.requireNonNull(uri.getPath())));
        String timeline = switch (source.mimeType()) {
            case MimeTypes.APPLICATION_DVBSUBS -> "dvb-display-set-v1";
            case MimeTypes.APPLICATION_PGS -> "pgs-display-set-v1";
            default -> "text-block-v1";
        };
        String key = SubtitleTranslationCache.hash(uri.toString(), Long.toString(file.size()), file.modified().toString(), file.identity(), Integer.toString(source.trackNumber()), source.mimeType(), timeline);
        String revision = model == null ? "" : RuntimeModule.OCR.requireRevision();
        if (model != null) key = SubtitleTranslationCache.hash(key, model.name(), revision);
        return new Input("embedded:" + key, writer -> translateEmbedded(job, uri, source, model, revision, language, ass, writer), file);
    }

    private void translateEmbedded(Job job, Uri uri, EmbeddedSource source, @Nullable OcrRuntime.Model model, String revision, String language, boolean ass, Writer writer) throws IOException {
        job.cancellation.check();
        if (ass) {
            byte[] script = MatroskaSubtitleFileReader.readAss(uri, source.trackNumber());
            translateAss(job, script, language, writer);
        } else {
            SubtitleContent content = model == null
                    ? MatroskaSubtitleFileReader.readText(uri, source.trackNumber(), source.mimeType())
                    : BitmapSubtitleOcr.load(uri, source, model, revision, job.cancellation, count -> job.onProgress(count, -1));
            translateText(job, content, language, writer);
        }
    }

    private void translateAss(Job job, byte[] script, String language, Writer writer) throws IOException {
        AssSubtitleTranslation.write(script, writer, language, job.service.provider(), job.cancellation, job::onProgress);
    }

    private void translateText(Job job, SubtitleContent content, String language, Writer writer) throws IOException {
        TranslatedSubtitleWriter.write(content, writer, language, job.service.provider(), job.cancellation, job::onProgress);
    }

    private void finish(Job job, File temporary, File file, MediaItem.SubtitleConfiguration track, Function<MediaItem.SubtitleConfiguration, PublishResult> publish) {
        try {
            cancelIfStale();
            if (active != job) return;
            boolean retained = retainPublication(temporary, file);
            active = null;
            publish(track, file, retained, publish);
        } catch (IOException e) {
            fail(job, e);
        } finally {
            temporary.delete();
        }
    }

    private void publish(MediaItem.SubtitleConfiguration track, File file, boolean retained, Function<MediaItem.SubtitleConfiguration, PublishResult> publish) {
        PublishResult result = PublishResult.REJECTED;
        try {
            result = publish.apply(track);
        } finally {
            if (retained && result == PublishResult.REJECTED) releasePlaybackPublication(file);
        }
        if (result == PublishResult.ALREADY_PRESENT) Notify.show(R.string.content_translation_exists);
        if (result == PublishResult.REJECTED) onPlaybackPublicationCompleted(false);
    }

    public void onPlaybackPublicationCompleted(boolean added) {
        Notify.show(added ? R.string.content_translation_ready : R.string.content_translation_failed);
    }

    private boolean retainPublication(File temporary, File file) throws IOException {
        synchronized (PLAYBACK_FILES) {
            if (!file.isFile()) Path.move(temporary, file);
            if (!publications.add(file)) return false;
            PLAYBACK_FILES.merge(file, 1, Integer::sum);
            return true;
        }
    }

    public void releasePlaybackPublication(Uri uri) {
        String path = uri.getPath();
        if (path != null) releasePlaybackPublication(new File(path));
    }

    private void releasePlaybackPublication(File file) {
        synchronized (PLAYBACK_FILES) {
            if (publications.remove(file)) releasePublication(file);
        }
    }

    public void retainPublications(List<MediaItem.SubtitleConfiguration> tracks) {
        Set<Uri> retained = new HashSet<>();
        for (MediaItem.SubtitleConfiguration track : tracks) retained.add(track.uri);
        synchronized (PLAYBACK_FILES) {
            var iterator = publications.iterator();
            while (iterator.hasNext()) {
                File file = iterator.next();
                if (retained.contains(Uri.fromFile(file))) continue;
                iterator.remove();
                releasePublication(file);
            }
        }
    }

    private static void releasePublication(File file) {
        int remaining = PLAYBACK_FILES.get(file) - 1;
        if (remaining > 0) {
            PLAYBACK_FILES.put(file, remaining);
        } else {
            PLAYBACK_FILES.remove(file);
            deleteUnowned(file);
        }
    }

    public static void retainExport(String id, File file) {
        synchronized (PLAYBACK_FILES) {
            EXPORT_FILES.put(id, file);
        }
    }

    public static void releaseExport(String id) {
        synchronized (PLAYBACK_FILES) {
            File file = EXPORT_FILES.remove(id);
            if (file != null) deleteUnowned(file);
        }
    }

    private static void deleteUnowned(File file) {
        if (!PLAYBACK_FILES.containsKey(file) && !EXPORT_FILES.containsValue(file)) file.delete();
    }

    private void fail(Job job, Exception error) {
        cancelIfStale();
        if (active != job) return;
        active = null;
        Log.w(TAG, "Subtitle translation failed: " + error.getClass().getSimpleName());
        if (error instanceof RuntimeModule.RestartRequiredException) Notify.show(R.string.module_restart);
        else if (RuntimeModule.MissingException.find(error) != null) Notify.show(Notify.getError(error));
        else Notify.show(SubtitleTranslationServices.errorMessage(error));
    }

    private record Input(String key, TranslationWriter writer, @Nullable EmbeddedFile file) {

        void checkSource() throws IOException {
            if (file != null && !file.equals(EmbeddedFile.read(file.path()))) throw new IOException("Matroska source changed during translation");
        }
    }

    private record EmbeddedFile(File path, long size, FileTime modified, String identity) {

        static EmbeddedFile read(File file) throws IOException {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return readStat(file);
            BasicFileAttributes attributes = Files.readAttributes(file.toPath(), BasicFileAttributes.class);
            if (!attributes.isRegularFile()) throw new IOException("Missing Matroska source");
            return new EmbeddedFile(file, attributes.size(), attributes.lastModifiedTime(), Objects.toString(attributes.fileKey(), ""));
        }

        private static EmbeddedFile readStat(File file) throws IOException {
            try {
                StructStat stat = Os.stat(file.getAbsolutePath());
                if (!OsConstants.S_ISREG(stat.st_mode)) throw new IOException("Missing Matroska source");
                return new EmbeddedFile(file, stat.st_size, FileTime.fromMillis(file.lastModified()), stat.st_dev + ":" + stat.st_ino);
            } catch (ErrnoException e) {
                throw new IOException("Unable to read " + file, e);
            }
        }
    }

    private interface SourceReader {

        Input read(Job job) throws IOException;
    }

    private interface TranslationWriter {

        void write(Writer writer) throws IOException;
    }

    private static final class Job {

        private final TranslationCancellation cancellation = new TranslationCancellation();
        private final BooleanSupplier isCurrent;
        private final SubtitleTranslationServices.Selection service;
        private volatile Progress progress = new Progress(0, 0);
        private Thread thread;

        Job(BooleanSupplier isCurrent, SubtitleTranslationServices.Selection service) {
            this.isCurrent = isCurrent;
            this.service = service;
        }

        void onProgress(int completed, int total) {
            progress = new Progress(completed, total);
        }
    }
}
