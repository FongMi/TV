package com.fongmi.newpipe;

import androidx.annotation.NonNull;

import com.github.catvod.net.OkHttp;

import org.schabi.newpipe.extractor.downloader.AsyncJsonDownloader;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Request;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException;
import org.schabi.newpipe.extractor.localization.Localization;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.RequestBody;

final class NewPipeImpl extends Downloader implements AsyncJsonDownloader {

    private static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0";

    @Override
    public Response execute(@NonNull Request request) throws IOException, ReCaptchaException {
        return readResponse(request.url(), newCall(request).execute());
    }

    @Override
    public PendingResponse enqueueJsonPost(String url, Map<String, List<String>> headers, byte[] data, Localization localization) {
        Request request = Request.newBuilder().post(url, data).headers(headers).setHeader("Content-Type", "application/json").localization(localization).build();
        Call call = newCall(request);
        AsyncResponse pending = new AsyncResponse(url, call);
        call.enqueue(pending);
        return pending;
    }

    private Call newCall(Request request) {
        okhttp3.Request.Builder builder = new okhttp3.Request.Builder().url(request.url()).method(request.httpMethod(), body(request)).header("User-Agent", USER_AGENT);
        for (Map.Entry<String, List<String>> entry : request.headers().entrySet()) {
            builder.removeHeader(entry.getKey());
            for (String value : entry.getValue()) builder.addHeader(entry.getKey(), value);
        }
        return OkHttp.client().newCall(builder.build());
    }

    private static Response readResponse(String url, okhttp3.Response response) throws IOException, ReCaptchaException {
        try (response) {
            if (response.code() == 429) throw new ReCaptchaException("reCaptcha Challenge requested", url);
            return new Response(response.code(), response.message(), response.headers().toMultimap(), response.body().string(), response.request().url().toString());
        }
    }

    private static RequestBody body(Request request) {
        byte[] data = request.dataToSend();
        return data == null ? null : RequestBody.create(data);
    }

    private static final class AsyncResponse implements Callback, PendingResponse {

        private final String url;
        private final Call call;
        private final CompletableFuture<Response> result = new CompletableFuture<>();

        private AsyncResponse(String url, Call call) {
            this.url = url;
            this.call = call;
        }

        @Override
        public void onResponse(@NonNull Call call, @NonNull okhttp3.Response response) {
            try {
                result.complete(readResponse(url, response));
            } catch (IOException | ReCaptchaException | RuntimeException e) {
                result.completeExceptionally(e);
            }
        }

        @Override
        public void onFailure(@NonNull Call call, @NonNull IOException e) {
            result.completeExceptionally(e);
        }

        @Override
        public Response await() throws IOException, ReCaptchaException {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("NewPipe request interrupted");
            try {
                return result.get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("NewPipe request interrupted", e);
            } catch (ExecutionException e) {
                Throwable cause = e.getCause();
                if (cause instanceof IOException error) throw error;
                if (cause instanceof ReCaptchaException error) throw error;
                if (cause instanceof RuntimeException error) throw error;
                throw new IOException("NewPipe request failed", cause);
            }
        }

        @Override
        public void close() {
            if (result.cancel(false)) call.cancel();
        }
    }
}
