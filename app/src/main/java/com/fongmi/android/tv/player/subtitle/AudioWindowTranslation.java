package com.fongmi.android.tv.player.subtitle;

import androidx.annotation.Nullable;
import androidx.media3.common.util.Util;

import com.fongmi.android.tv.setting.AudioTranslationSetting;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Config;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Service;
import com.github.catvod.net.OkHttp;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import okhttp3.Call;
import okhttp3.Dispatcher;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.ResponseBody;
import okio.BufferedSink;

final class AudioWindowTranslation {

    private static final String TRANSCRIPTIONS = "https://api.openai.com/v1/audio/transcriptions";
    private static final int SPEECH_REQUESTS_IN_FLIGHT = 2;
    private static final long TRANSCRIPTION_PADDING_MS = 96;
    private static final String CLOUDFLARE_TRANSCRIPTIONS = "run/@cf/openai/whisper-large-v3-turbo";
    private static final Set<String> OPENAI_LOCALE_HINTS = Set.of("zh-cn", "zh-tw", "zh-hk");
    private static final Set<String> WHISPER_LANGUAGES = Set.of(
            "af", "am", "ar", "as", "az", "ba", "be", "bg", "bn", "bo", "br", "bs", "ca", "cs", "cy", "da", "de", "el", "en", "es",
            "et", "eu", "fa", "fi", "fo", "fr", "gl", "gu", "ha", "haw", "he", "hi", "hr", "ht", "hu", "hy", "id", "is", "it", "ja",
            "jw", "ka", "kk", "km", "kn", "ko", "la", "lb", "ln", "lo", "lt", "lv", "mg", "mi", "mk", "ml", "mn", "mr", "ms", "mt",
            "my", "ne", "nl", "nn", "no", "oc", "pa", "pl", "ps", "pt", "ro", "ru", "sa", "sd", "si", "sk", "sl", "sn", "so", "sq",
            "sr", "su", "sv", "sw", "ta", "te", "tg", "th", "tk", "tl", "tr", "tt", "uk", "ur", "uz", "vi", "yi", "yo", "yue", "zh");
    private static final MediaType AUDIO_MP4 = MediaType.get("audio/mp4");
    private static final MediaType AUDIO_WAV = MediaType.get("audio/wav");
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");
    private static final double ASR_NO_SPEECH_PROBABILITY = 0.6;
    private static final double ASR_MIN_LOG_PROBABILITY = -1.0;
    private static final OkHttpClient HTTP = OkHttp.noRedirectBuilder().dispatcher(new Dispatcher()).callTimeout(15, TimeUnit.SECONDS).retryOnConnectionFailure(false).build();

    record Caption(long startMs, long endMs, String text) {
    }

    private final Config config;
    private final HttpUrl endpoint;
    private final Call.Factory calls;
    private final String sourceLanguage;
    private final String transcriptionLanguage;
    private final List<String> vocabulary;
    private final Semaphore speechRequests = new Semaphore(SPEECH_REQUESTS_IN_FLIGHT, true);
    @Nullable private final CustomSubtitleTranslation customTranslation;
    final AudioTranslationRateLimit rateLimit;

    AudioWindowTranslation(Config config, @Nullable Call.Factory calls) {
        this(config, calls, "");
    }

    AudioWindowTranslation(Config config, @Nullable Call.Factory calls, String sourceLanguage) {
        this.config = config.withResolvedModel();
        endpoint = Objects.requireNonNull(config.getUrl());
        this.calls = calls == null ? HTTP : calls;
        this.sourceLanguage = sourceLanguage;
        transcriptionLanguage = transcriptionLanguage(service(), sourceLanguage);
        vocabulary = service() == Service.GEMINI ? AudioTranslationSetting.getGeminiVocabulary() : List.of();
        rateLimit = new AudioTranslationRateLimit(SubtitleTranslationCache.hash(service().name(), endpoint.toString(), this.config.key()));
        customTranslation = service() == Service.CUSTOM ? new CustomSubtitleTranslation(this.calls, this.config, sourceLanguage, rateLimit) : null;
    }

    Service service() {
        return config.service();
    }

    private static String transcriptionLanguage(Service service, String sourceLanguage) {
        if (sourceLanguage.isEmpty() || service != Service.OPENAI && service != Service.CLOUDFLARE) return "";
        String locale = sourceLanguage.toLowerCase(Locale.ROOT);
        if (service == Service.OPENAI && OPENAI_LOCALE_HINTS.contains(locale)) return locale;
        String tag = Util.normalizeLanguageCode(sourceLanguage);
        int separator = tag.indexOf('-');
        String code = separator == -1 ? tag : tag.substring(0, separator);
        if (service == Service.CLOUDFLARE) {
            String whisperCode = code.equals("jv") ? "jw" : code;
            return WHISPER_LANGUAGES.contains(whisperCode) ? whisperCode : "";
        }
        return code.equals("yue") || code.equals("cmn") || Arrays.asList(Locale.getISOLanguages()).contains(code) ? code : "";
    }

    static boolean requiresSpeechSegments(Service service) {
        return service == Service.OPENAI;
    }

    List<Caption> translate(File audio, long startMs, long endMs, String language, List<String> context, TranslationCancellation cancellation) throws IOException {
        List<Caption> source = transcribe(audio, startMs, endMs, cancellation, false, null);
        return translate(source, language, context, cancellation);
    }

    List<Caption> translate(List<Caption> source, String language, List<String> context, TranslationCancellation cancellation) throws IOException {
        if (source.isEmpty()) return List.of();
        if (customTranslation != null) return translateCustom(customTranslation, source, language, context, cancellation);
        String translated = SubtitleTranslationServices.translateTimed(calls, config, endpoint, makeDialogue(source, context), language, source.size(), cancellation, rateLimit);
        return readCaptions(source, new JsonReader(new StringReader(translated)), null);
    }

    private static List<Caption> translateCustom(CustomSubtitleTranslation provider, List<Caption> source, String language, List<String> context, TranslationCancellation cancellation) throws IOException {
        List<String> texts = provider.translateSegments(source.stream().map(Caption::text).toList(), language, context, cancellation);
        List<Caption> translated = new ArrayList<>(source.size());
        for (int index = 0; index < source.size(); index++) translated.add(translatedCaption(source.get(index), texts.get(index)));
        return translated;
    }

    List<Caption> translateOpening(List<Caption> source, String language, List<String> context, TranslationCancellation cancellation,
                                   Consumer<Caption> progress) throws IOException {
        if (source.isEmpty() || !supportsOpeningStream()) return translate(source, language, context, cancellation);
        cancellation.check();
        Request request = SubtitleTranslationApi.timedRequest(config, endpoint, makeDialogue(source, context), language, source.size(), true);
        return SubtitleTranslationServices.readResponse(calls, service(), request, cancellation, rateLimit, body -> readOpeningCaptions(body, source, progress));
    }

    private List<Caption> readOpeningCaptions(ResponseBody body, List<Caption> source, Consumer<Caption> progress) throws IOException {
        try (var stream = new SubtitleTranslationStream(body.source(), service())) {
            return readCaptions(source, new JsonReader(stream), progress);
        } catch (SubtitleTranslationProvider.RateLimitedException error) {
            rateLimit.record(error.retryDelayMs);
            throw error;
        }
    }

    private boolean supportsOpeningStream() {
        return switch (service()) {
            case OPENAI -> Config.isOfficialOpenAi(endpoint);
            case GEMINI -> Config.isOfficialGemini(endpoint);
            case CLOUDFLARE -> true;
            default -> false;
        };
    }

    private static List<Caption> readCaptions(List<Caption> source, JsonReader reply, @Nullable Consumer<Caption> progress) throws IOException {
        BiConsumer<Integer, String> onCaption = progress == null ? null : (index, text) -> progress.accept(withText(source.get(index), text));
        List<String> texts = NumberedSubtitleTranslations.read(reply, source.size(), onCaption);
        List<Caption> translated = new ArrayList<>(source.size());
        for (int index = 0; index < source.size(); index++) translated.add(withText(source.get(index), texts.get(index)));
        return translated;
    }

    private static String makeDialogue(List<Caption> source, List<String> context) {
        JsonArray previous = new JsonArray();
        for (String line : context) previous.add(line);
        JsonObject dialogue = new JsonObject();
        dialogue.add("previous_dialogue", previous);
        dialogue.add("segments", NumberedSubtitleTranslations.segments(source.stream().map(Caption::text).toList()));
        return dialogue.toString();
    }

    private static Caption translatedCaption(Caption source, String text) throws IOException {
        String stripped = text.strip();
        if (stripped.isEmpty()) throw new IOException("Missing timed caption translation");
        return withText(source, stripped);
    }

    private static Caption withText(Caption source, String text) {
        return new Caption(source.startMs(), source.endMs(), text);
    }

    List<Caption> transcribe(File audio, long startMs, long endMs, TranslationCancellation cancellation,
                             boolean opening, @Nullable Runnable uploaded) throws IOException {
        if (requiresSpeechSegments(service())) throw new IOException("Missing speech boundaries");
        return transcribeClip(audio, startMs, endMs, null, cancellation, opening, uploaded);
    }

    List<Caption> transcribe(SpeechAudioWindows.Window window, File directory, TranslationCancellation cancellation,
                             boolean opening, @Nullable Runnable uploaded) throws IOException {
        cancellation.check();
        var pcm = Objects.requireNonNull(window.audio());
        var alignment = Objects.requireNonNull(window.alignment());
        if (requiresSpeechSegments(service())) {
            long startMs = opening ? window.clipStartMs() : window.startMs();
            long endMs = Math.min(window.endMs(), window.clipEndMs());
            var segments = alignment.speechSegments().stream().filter(span -> span.endMs() > window.startMs() && span.startMs() < endMs)
                    .map(span -> new SpeechAudioAlignment.Span(Math.max(startMs, span.startMs()), Math.min(endMs, span.endMs()))).toList();
            return transcribeSpeech(pcm.sliceFrom(startMs - window.clipStartMs()), directory, segments, startMs, endMs, cancellation, uploaded);
        }
        File audio = File.createTempFile("audio-transcription-", ".wav", directory);
        try {
            if (service() == Service.CLOUDFLARE) pcm.writeMonoIfStereo(audio);
            else pcm.write(audio);
            return transcribeClip(audio, window.clipStartMs(), window.clipEndMs(), alignment, cancellation, opening, uploaded);
        } finally {
            audio.delete();
        }
    }

    List<Caption> transcribeSample(File audio, long durationMs, TranslationCancellation cancellation) throws IOException {
        return transcribeClip(audio, 0, durationMs, null, cancellation, false, null);
    }

    private List<Caption> transcribeSpeech(SpeechAudioFile.Pcm pcm, File directory, List<SpeechAudioAlignment.Span> segments,
                                           long startMs, long endMs, TranslationCancellation cancellation, @Nullable Runnable uploaded) throws IOException {
        if (segments.isEmpty()) return List.of();
        if (segments.size() == 1) return transcribeSpeechClip(pcm, directory, segments, 0, startMs, endMs, cancellation, uploaded);
        ExecutorService workers = Executors.newFixedThreadPool(SPEECH_REQUESTS_IN_FLIGHT);
        var completed = new ExecutorCompletionService<SpeechTranscript>(workers);
        List<List<Caption>> transcripts = new ArrayList<>(Collections.nCopies(segments.size(), List.of()));
        int submitted = 0;
        int received = 0;
        try {
            while (received < segments.size()) {
                cancellation.check();
                while (submitted < segments.size() && submitted - received < SPEECH_REQUESTS_IN_FLIGHT) {
                    int index = submitted++;
                    completed.submit(() -> new SpeechTranscript(index, transcribeSpeechClip(pcm, directory, segments, index, startMs, endMs, cancellation, index == 0 ? uploaded : null)));
                }
                SpeechTranscript transcript = awaitSpeechTranscript(completed);
                transcripts.set(transcript.index(), transcript.captions());
                received++;
            }
        } finally {
            workers.shutdownNow();
            if (received < segments.size()) cancellation.cancelCalls();
        }
        return transcripts.stream().flatMap(List::stream).toList();
    }

    private List<Caption> transcribeSpeechClip(SpeechAudioFile.Pcm pcm, File directory, List<SpeechAudioAlignment.Span> segments, int index,
                                               long startMs, long endMs, TranslationCancellation cancellation, @Nullable Runnable uploaded) throws IOException {
        cancellation.check();
        var segment = segments.get(index);
        File clip = File.createTempFile("audio-transcription-", ".wav", directory);
        try {
            writeSpeechClip(pcm, clip, segments, index, startMs, endMs);
            return requestSpeechTranscript(clip, segment, cancellation, uploaded);
        } finally {
            clip.delete();
        }
    }

    private List<Caption> requestSpeechTranscript(File clip, SpeechAudioAlignment.Span segment, TranslationCancellation cancellation, @Nullable Runnable uploaded) throws IOException {
        try {
            speechRequests.acquire();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException();
        }
        try {
            return transcribeClip(clip, segment.startMs(), segment.endMs(), null, cancellation, false, uploaded);
        } finally {
            speechRequests.release();
        }
    }

    private static SpeechTranscript awaitSpeechTranscript(ExecutorCompletionService<SpeechTranscript> completed) throws IOException {
        try {
            return completed.take().get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException();
        } catch (ExecutionException e) {
            Throwable error = e.getCause();
            if (error instanceof IOException io) throw io;
            if (error instanceof RuntimeException runtime) throw runtime;
            if (error instanceof Error fatal) throw fatal;
            throw new IOException(error);
        }
    }

    private record SpeechTranscript(int index, List<Caption> captions) {
    }

    private static void writeSpeechClip(SpeechAudioFile.Pcm pcm, File clip, List<SpeechAudioAlignment.Span> segments, int index, long startMs, long endMs) throws IOException {
        var segment = segments.get(index);
        long from = Math.max(startMs, segment.startMs() - TRANSCRIPTION_PADDING_MS);
        long to = Math.min(endMs, segment.endMs() + TRANSCRIPTION_PADDING_MS);
        if (index > 0) from = Math.max(from, segments.get(index - 1).endMs());
        if (index + 1 < segments.size()) to = Math.min(to, segments.get(index + 1).startMs());
        pcm.write(clip, from - startMs, to - startMs);
    }

    private List<Caption> transcribeClip(File audio, long startMs, long endMs, @Nullable SpeechAudioAlignment alignment, TranslationCancellation cancellation,
                                        boolean opening, @Nullable Runnable uploaded) throws IOException {
        cancellation.check();
        Request request = makeTranscriptionRequest(audio, opening, alignment != null);
        if (uploaded != null) request = request.newBuilder().post(new TranscriptionBody(Objects.requireNonNull(request.body()), uploaded)).build();
        return SubtitleTranslationServices.readResponse(calls, service(), request, cancellation, rateLimit, body -> readTranscription(body.string(), startMs, endMs, alignment));
    }

    private List<Caption> readTranscription(String response, long startMs, long endMs, @Nullable SpeechAudioAlignment alignment) throws IOException {
        try {
            JsonObject transcript = JsonParser.parseString(response).getAsJsonObject();
            if (service() == Service.CUSTOM) return readCustomCaptions(transcript.getAsJsonArray("segments"), startMs, endMs, alignment);
            if (service() == Service.GEMINI) return alignGeminiCaptions(transcript, startMs, endMs, alignment);
            if (service() == Service.OPENAI) return readOpenAiCaption(transcript, startMs, endMs);
            if (service() == Service.CLOUDFLARE) transcript = cloudflareTranscript(transcript);
            return parseTranscript(transcript, startMs, endMs, alignment);
        } catch (RuntimeException malformed) {
            throw new IOException("Invalid audio transcription response", malformed);
        }
    }

    private static List<Caption> readOpenAiCaption(JsonObject transcript, long startMs, long endMs) throws IOException {
        JsonElement value = transcript.get("text");
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) throw new IOException("Missing OpenAI transcription text");
        String text = value.getAsString().strip().replaceAll("\\s+", " ");
        return text.isEmpty() ? List.of() : List.of(new Caption(startMs, endMs, text));
    }

    private static List<Caption> alignGeminiCaptions(JsonObject response, long startMs, long endMs, @Nullable SpeechAudioAlignment alignment) throws IOException {
        List<Caption> captions = GeminiAudioTranscription.read(response, startMs, endMs);
        if (alignment == null) return captions;
        List<Caption> result = new ArrayList<>(captions.size());
        appendCaptions(result, captions, alignment, false);
        return result;
    }

    private Request makeTranscriptionRequest(File audio, boolean opening, boolean hasSpeechAlignment) throws IOException {
        return switch (service()) {
            case CUSTOM -> customTranscriptionRequest(audio);
            case GEMINI -> GeminiAudioTranscription.request(config.key(), audio, vocabulary);
            case CLOUDFLARE -> cloudflareTranscriptionRequest(audio, opening, hasSpeechAlignment);
            case OPENAI -> openAiTranscriptionRequest(audio);
            default -> throw new IOException("Unsupported audio transcription service");
        };
    }

    private Request cloudflareTranscriptionRequest(File audio, boolean opening, boolean hasSpeechAlignment) throws IOException {
        JsonObject body = new JsonObject();
        body.addProperty("audio", Base64.getEncoder().encodeToString(Files.readAllBytes(audio.toPath())));
        body.addProperty("task", "transcribe");
        if (!transcriptionLanguage.isEmpty()) body.addProperty("language", transcriptionLanguage);
        if (opening && !hasSpeechAlignment) body.addProperty("vad_filter", true);
        if (opening) body.addProperty("beam_size", 1);
        return new Request.Builder().url(endpoint.newBuilder().addPathSegments(CLOUDFLARE_TRANSCRIPTIONS).build())
                .header("Authorization", "Bearer " + config.key()).post(RequestBody.create(body.toString(), JSON)).build();
    }

    private Request openAiTranscriptionRequest(File audio) {
        MediaType audioType = audio.getName().endsWith(".wav") ? AUDIO_WAV : AUDIO_MP4;
        MultipartBody.Builder body = new MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("file", audio.getName(), RequestBody.create(audio, audioType))
                .addFormDataPart("model", "gpt-transcribe")
                .addFormDataPart("response_format", "json");
        if (!transcriptionLanguage.isEmpty()) body.addFormDataPart("languages[]", transcriptionLanguage);
        return new Request.Builder().url(TRANSCRIPTIONS).header("Authorization", "Bearer " + config.key()).post(body.build()).build();
    }

    private Request customTranscriptionRequest(File audio) {
        MediaType type = audio.getName().endsWith(".wav") ? AUDIO_WAV : AUDIO_MP4;
        MultipartBody.Builder body = new MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("file", audio.getName(), RequestBody.create(audio, type));
        if (!sourceLanguage.isEmpty() && !sourceLanguage.equals("auto")) body.addFormDataPart("source_language", sourceLanguage);
        return CustomSubtitleTranslation.request(config, "transcribe").post(body.build()).build();
    }

    private static List<Caption> readCustomCaptions(@Nullable JsonArray segments, long startMs, long endMs, @Nullable SpeechAudioAlignment alignment) throws IOException {
        if (segments == null) throw new IOException("Missing custom transcription segments");
        List<Caption> captions = new ArrayList<>(segments.size());
        long previous = 0;
        for (JsonElement value : segments) {
            Caption caption = readCustomCaption(value.getAsJsonObject(), startMs, endMs, previous);
            previous = caption.startMs() - startMs;
            appendCaption(captions, caption, alignment, false);
        }
        return captions;
    }

    private static Caption readCustomCaption(JsonObject segment, long startMs, long endMs, long previous) throws IOException {
        long start = milliseconds(segment, "start_ms");
        long end = milliseconds(segment, "end_ms");
        if (start < previous || end <= start || end > endMs - startMs) throw new IOException("Invalid custom transcription time range");
        return new Caption(startMs + start, startMs + end, CustomSubtitleTranslation.text(segment, "text").strip());
    }

    private static long milliseconds(JsonObject segment, String name) throws IOException {
        JsonElement value = segment.get(name);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) throw new IOException("Invalid " + name);
        return value.getAsBigDecimal().longValueExact();
    }

    private static final class TranscriptionBody extends RequestBody {

        private final RequestBody body;
        private final Runnable uploaded;

        TranscriptionBody(RequestBody body, Runnable uploaded) {
            this.body = body;
            this.uploaded = uploaded;
        }

        @Override
        public MediaType contentType() {
            return body.contentType();
        }

        @Override
        public long contentLength() throws IOException {
            return body.contentLength();
        }

        @Override
        public void writeTo(BufferedSink sink) throws IOException {
            body.writeTo(sink);
            sink.flush();
            uploaded.run();
        }
    }

    private static JsonObject cloudflareTranscript(JsonObject reply) throws IOException {
        JsonElement success = reply.get("success");
        JsonElement result = reply.get("result");
        if (success == null || !success.getAsBoolean() || result == null || !result.isJsonObject()) throw new IOException("Workers AI transcription failed");
        return result.getAsJsonObject();
    }

    private List<Caption> parseTranscript(JsonObject transcript, long startMs, long endMs, @Nullable SpeechAudioAlignment alignment) throws IOException {
        JsonElement segments = transcript.get("segments");
        if (service() == Service.CLOUDFLARE && (segments == null || segments.isJsonNull()) && isSilent(transcript)) return List.of();
        if (segments == null || !segments.isJsonArray()) throw new IOException("Missing timed transcription segments");
        List<Caption> result = new ArrayList<>();
        long durationMs = endMs - startMs;
        List<AudioTranscriptWords.Word> words = readWords(transcript, startMs, durationMs);
        for (JsonElement value : segments.getAsJsonArray()) {
            JsonObject segment = value.getAsJsonObject();
            List<Caption> captions = readSegment(segment, words, startMs, durationMs);
            appendCaptions(result, captions, alignment, isSpeechUncertain(segment));
        }
        return result;
    }

    private static List<Caption> readSegment(JsonObject segment, List<AudioTranscriptWords.Word> words, long startMs, long durationMs) throws IOException {
        Caption caption = readCaption(segment, startMs, durationMs);
        if (caption == null) return List.of();
        List<AudioTranscriptWords.Word> segmentWords = segment.has("words") ? readWords(segment, startMs, durationMs) : words.stream().filter(word -> word.belongsTo(caption)).toList();
        return AudioTranscriptWords.split(caption, segmentWords);
    }

    private static void appendCaptions(List<Caption> result, List<Caption> captions, @Nullable SpeechAudioAlignment alignment, boolean uncertain) {
        for (Caption caption : captions) appendCaption(result, caption, alignment, uncertain);
    }

    private static void appendCaption(List<Caption> result, Caption caption, @Nullable SpeechAudioAlignment alignment, boolean uncertain) {
        Caption aligned = alignment == null ? caption : alignment.align(caption, uncertain);
        if (aligned != null) result.add(aligned);
    }

    private static List<AudioTranscriptWords.Word> readWords(JsonObject source, long startMs, long durationMs) throws IOException {
        JsonElement words = source.get("words");
        if (words == null || words.isJsonNull()) return List.of();
        if (!words.isJsonArray()) throw new IOException("Invalid timed transcription words");
        JsonArray entries = words.getAsJsonArray();
        List<AudioTranscriptWords.Word> result = new ArrayList<>(entries.size());
        for (JsonElement entry : entries) {
            AudioTranscriptWords.Word word = readWord(entry.getAsJsonObject(), startMs, durationMs);
            if (word != null) result.add(word);
        }
        return result;
    }

    @Nullable
    private static AudioTranscriptWords.Word readWord(JsonObject word, long startMs, long durationMs) throws IOException {
        double start = number(word, "start");
        double end = number(word, "end");
        if (!Double.isFinite(start) || !Double.isFinite(end) || start < 0 || end < start) throw new IOException("Invalid transcription word time range");
        long from = Math.round(start * 1_000);
        long to = Math.min(durationMs, Math.round(end * 1_000));
        return from < durationMs && from <= to ? new AudioTranscriptWords.Word(startMs + from, startMs + to, word.get("word").getAsString()) : null;
    }

    private static boolean isSpeechUncertain(JsonObject segment) {
        return number(segment, "no_speech_prob") >= ASR_NO_SPEECH_PROBABILITY || number(segment, "avg_logprob") <= ASR_MIN_LOG_PROBABILITY;
    }

    private static double number(JsonObject object, String name) {
        JsonElement value = object.get(name);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber() ? value.getAsDouble() : Double.NaN;
    }

    private static boolean isSilent(JsonObject transcript) {
        JsonElement text = transcript.get("text");
        return text != null && text.isJsonPrimitive() && text.getAsJsonPrimitive().isString() && text.getAsString().isBlank();
    }

    @Nullable
    private static Caption readCaption(JsonObject segment, long startMs, long durationMs) throws IOException {
        double start = segment.get("start").getAsDouble();
        double end = segment.get("end").getAsDouble();
        if (!Double.isFinite(start) || !Double.isFinite(end) || start < 0 || end <= start) throw new IOException("Invalid transcription time range");
        long from = Math.round(start * 1_000);
        long to = Math.min(durationMs, Math.round(end * 1_000));
        if (from >= to) return null;
        String text = segment.get("text").getAsString().strip().replaceAll("\\s+", " ");
        return text.isEmpty() ? null : new Caption(startMs + from, startMs + to, text);
    }
}
