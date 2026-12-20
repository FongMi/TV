package com.fongmi.android.tv.server.process;

import static fi.iki.elonen.NanoHTTPD.newFixedLengthResponse;

import android.graphics.Bitmap;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.server.AppScreenshot;
import com.fongmi.android.tv.server.impl.Process;
import com.github.catvod.crawler.SpiderDebug;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

import fi.iki.elonen.NanoHTTPD.IHTTPSession;
import fi.iki.elonen.NanoHTTPD.Method;
import fi.iki.elonen.NanoHTTPD.Response;
import fi.iki.elonen.NanoHTTPD.Response.Status;
import okhttp3.HttpUrl;

public class Screenshot implements Process {

    private static final String PATH = "/remote/screenshot";

    private final AtomicBoolean capturing = new AtomicBoolean();

    @Override
    public boolean isRequest(IHTTPSession session, String url) {
        return PATH.equals(url);
    }

    @Override
    public Response doResponse(IHTTPSession request, String url, Map<String, String> files) {
        if (request.getMethod() != Method.POST) {
            Response response = error(Status.METHOD_NOT_ALLOWED, "POST required");
            response.addHeader("Allow", "POST");
            return response;
        }
        Map<String, String> headers = request.getHeaders();
        if (!isSameOrigin(headers)) return error(Status.FORBIDDEN, "Same origin required");
        String type = headers.get("content-type");
        if (type == null || !type.split(";", 2)[0].trim().equalsIgnoreCase("application/json")) return error(Status.UNSUPPORTED_MEDIA_TYPE, "application/json required");
        if (!capturing.compareAndSet(false, true)) return error(Status.SERVICE_UNAVAILABLE, "Screenshot capture busy");
        return capture();
    }

    private Response capture() {
        CompletableFuture<Bitmap> result = new CompletableFuture<>();
        CompletableFuture<Void> finished = new CompletableFuture<>();
        try {
            App.post(() -> AppScreenshot.capture(result, () -> finished.complete(null)));
            return encode(result.get(3, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return error(Status.SERVICE_UNAVAILABLE, "Request interrupted");
        } catch (TimeoutException e) {
            return error(Status.SERVICE_UNAVAILABLE, "Screenshot capture timed out");
        } catch (ExecutionException e) {
            return captureFailed(e.getCause());
        } finally {
            release(result, finished);
        }
    }

    private void release(CompletableFuture<Bitmap> result, CompletableFuture<Void> finished) {
        try {
            if (!result.cancel(false) && !result.isCompletedExceptionally()) result.join().recycle();
        } finally {
            finished.thenRun(() -> capturing.set(false));
        }
    }

    private Response captureFailed(Throwable error) {
        if (error instanceof SecurityException) return error(Status.FORBIDDEN, error.getMessage());
        if (error instanceof IllegalStateException) return error(Status.CONFLICT, error.getMessage());
        if (error instanceof IOException) return error(Status.SERVICE_UNAVAILABLE, error.getMessage());
        SpiderDebug.log(error);
        return error(Status.INTERNAL_ERROR, "Screenshot capture failed");
    }

    private Response encode(Bitmap bitmap) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) return error(Status.INTERNAL_ERROR, "Screenshot encoding failed");
        byte[] data = output.toByteArray();
        Response response = newFixedLengthResponse(Status.OK, "image/png", new ByteArrayInputStream(data), data.length);
        response.addHeader("Cache-Control", "no-store");
        return response;
    }

    private boolean isSameOrigin(Map<String, String> headers) {
        String origin = headers.get("origin");
        if (origin == null) return true;
        HttpUrl source = HttpUrl.parse(origin);
        String host = headers.get("host");
        HttpUrl target = host == null ? null : HttpUrl.parse("http://" + host);
        return source != null && source.equals(target);
    }

    private Response error(Status status, String text) {
        Response response = newFixedLengthResponse(status, "text/plain; charset=utf-8", text);
        response.addHeader("Cache-Control", "no-store");
        return response;
    }
}
