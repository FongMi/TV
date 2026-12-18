package com.fongmi.android.tv.server.process;

import static fi.iki.elonen.NanoHTTPD.newFixedLengthResponse;

import android.app.Activity;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.server.ScreenshotSession;
import com.fongmi.android.tv.server.impl.Process;
import com.github.catvod.crawler.SpiderDebug;
import com.google.gson.JsonObject;

import java.io.ByteArrayInputStream;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

import fi.iki.elonen.NanoHTTPD.IHTTPSession;
import fi.iki.elonen.NanoHTTPD.Method;
import fi.iki.elonen.NanoHTTPD.Response;
import fi.iki.elonen.NanoHTTPD.Response.Status;
import okhttp3.HttpUrl;

public class Screenshot implements Process {

    private static final String CAPTURE_PATH = "/remote/screenshot";
    private static final String STATUS_PATH = CAPTURE_PATH + "/status";

    private ScreenshotSession session;
    private boolean closed;

    @Override
    public boolean isRequest(IHTTPSession session, String url) {
        return url.equals(CAPTURE_PATH) || url.equals(STATUS_PATH);
    }

    @Override
    public Response doResponse(IHTTPSession request, String url, Map<String, String> files) {
        Method method = request.getMethod();
        boolean status = url.equals(STATUS_PATH);
        if (!accepts(method, status)) return response(Status.METHOD_NOT_ALLOWED, "GET, POST or DELETE required");
        Map<String, String> headers = request.getHeaders();
        if (!isSameOrigin(headers)) return response(Status.FORBIDDEN, "Same origin required");
        if (method == Method.POST) return requestConsent(headers.get("content-type"));
        ScreenshotSession current;
        synchronized (this) {
            if (closed) return response(Status.GONE, "Screenshot server stopped");
            current = session;
        }
        if (current == null || !current.code().equals(headers.get("x-screenshot-code"))) return response(Status.FORBIDDEN, "Screenshot code required");
        if (method == Method.GET && !status) return capture(current);
        if (method == Method.DELETE) current.stop();
        return response(Status.OK, current.status().toString());
    }

    private boolean accepts(Method method, boolean status) {
        return method == Method.GET || !status && (method == Method.POST || method == Method.DELETE);
    }

    private Response requestConsent(String type) {
        if (type == null || !type.split(";", 2)[0].trim().equalsIgnoreCase("application/json")) return response(Status.UNSUPPORTED_MEDIA_TYPE, "application/json required");
        AtomicReference<ScreenshotSession> requested = new AtomicReference<>();
        FutureTask<Response> task = new FutureTask<>(() -> startSession(requested));
        boolean completed = false;
        App.post(task);
        try {
            Response response = task.get(2, TimeUnit.SECONDS);
            completed = true;
            return response;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return response(Status.SERVICE_UNAVAILABLE, "Request interrupted");
        } catch (TimeoutException e) {
            return response(Status.SERVICE_UNAVAILABLE, "Screenshot authorization busy");
        } catch (ExecutionException e) {
            SpiderDebug.log(e.getCause());
            return response(Status.INTERNAL_ERROR, "Screenshot authorization failed");
        } finally {
            task.cancel(false);
            App.removeCallbacks(task);
            if (!completed) App.post(() -> stopRequestedSession(requested));
        }
    }

    private void stopRequestedSession(AtomicReference<ScreenshotSession> requested) {
        ScreenshotSession session = requested.get();
        if (session != null) session.stop();
    }

    private synchronized Response startSession(AtomicReference<ScreenshotSession> requested) {
        if (closed) return response(Status.GONE, "Screenshot server stopped");
        Activity activity = App.activity();
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return response(Status.CONFLICT, "Open TV before requesting screenshot permission");
        try {
            session = ScreenshotSession.request(activity);
            requested.set(session);
        } catch (IllegalStateException e) {
            return response(Status.CONFLICT, e.getMessage());
        }
        JsonObject body = session.status();
        body.addProperty("code", session.code());
        return response(Status.ACCEPTED, body.toString());
    }

    private Response capture(ScreenshotSession session) {
        try {
            byte[] png = session.capture();
            if (png == null) return response(Status.SERVICE_UNAVAILABLE, "Screenshot frame not ready");
            Response response = newFixedLengthResponse(Status.OK, "image/png", new ByteArrayInputStream(png), png.length);
            response.addHeader("Cache-Control", "no-store");
            return response;
        } catch (IllegalStateException e) {
            return response(Status.CONFLICT, e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return response(Status.SERVICE_UNAVAILABLE, "Request interrupted");
        } catch (TimeoutException e) {
            return response(Status.SERVICE_UNAVAILABLE, "Screenshot capture busy");
        } catch (ExecutionException e) {
            SpiderDebug.log(e.getCause());
            return response(Status.INTERNAL_ERROR, "Screenshot capture failed");
        }
    }

    private boolean isSameOrigin(Map<String, String> headers) {
        String origin = headers.get("origin");
        if (origin == null) return true;
        HttpUrl source = HttpUrl.parse(origin);
        String host = headers.get("host");
        HttpUrl target = host == null ? null : HttpUrl.parse("http://" + host);
        return source != null && target != null && source.equals(target);
    }

    private Response response(Status status, String text) {
        Response response = newFixedLengthResponse(status, status == Status.OK || status == Status.ACCEPTED ? "application/json; charset=utf-8" : "text/plain; charset=utf-8", text);
        response.addHeader("Cache-Control", "no-store");
        return response;
    }

    public synchronized void close() {
        closed = true;
        if (session != null) session.stop();
    }
}
