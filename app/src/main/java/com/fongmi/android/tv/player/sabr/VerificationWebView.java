package com.fongmi.android.tv.player.sabr;

import android.annotation.SuppressLint;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.webkit.WebMessageCompat;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import com.fongmi.android.tv.App;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

final class VerificationWebView {

    private static final String BRIDGE = "PoTokenBridge";
    private static final int TIMEOUT_MS = 20_000;
    private static final String TOKEN = "token:";
    private static final String ERROR = "error:";
    private static final int MAX_MESSAGE_LENGTH = 8192 + TOKEN.length();
    private static final int MAX_ERROR_LENGTH = 512 + ERROR.length();

    private final Handler main = new Handler(Looper.getMainLooper());
    private final CountDownLatch finished = new CountDownLatch(1);
    private final String origin;
    private final String userAgent;
    @Nullable private WebView view;
    @Nullable private String token;
    @Nullable private String error;

    VerificationWebView(String origin, String userAgent) {
        this.origin = origin;
        this.userAgent = userAgent;
    }

    String await(String html, long deadline) throws IOException, InterruptedException {
        long webDeadline = Math.min(deadline, SystemClock.elapsedRealtime() + TIMEOUT_MS);
        Runnable start = () -> load(html, webDeadline);
        if (webDeadline <= SystemClock.elapsedRealtime()) throw timeout();
        if (!main.post(start)) throw new IOException("PO token: WebView unavailable");
        try {
            if (!finished.await(webDeadline - SystemClock.elapsedRealtime(), TimeUnit.MILLISECONDS) || SystemClock.elapsedRealtime() >= webDeadline) throw timeout();
            if (error != null) throw new IOException("PO token: " + error);
            return token;
        } finally {
            complete(null, "verification canceled");
            main.removeCallbacks(start);
            main.post(this::destroy);
        }
    }

    private void load(String html, long deadline) {
        if (finished.getCount() == 0 || SystemClock.elapsedRealtime() >= deadline) return;
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                view = new WebView(App.get());
                configure(view);
                WebViewCompat.addWebMessageListener(view, BRIDGE, Set.of(origin),
                        (webView, message, source, isMainFrame, reply) -> {
                            if (message.getType() == WebMessageCompat.TYPE_STRING) onMessage(source, isMainFrame, message.getData());
                        });
                if (finished.getCount() != 0) view.loadDataWithBaseURL(origin, html, "text/html", "UTF-8", null);
            } else {
                complete(null, "WebView message listener unavailable");
            }
        } catch (RuntimeException e) {
            complete(null, "WebView unavailable: " + e.getMessage());
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void configure(WebView view) {
        WebSettings settings = view.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowContentAccess(false);
        settings.setAllowFileAccess(false);
        settings.setUserAgentString(userAgent);
        view.setWebViewClient(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? new OreoClient() : new Client());
    }

    void onMessage(Uri source, boolean isMainFrame, @Nullable String message) {
        if (!isMainFrame || !origin.equals(source.toString()) || message == null) return;
        if (message.length() > MAX_MESSAGE_LENGTH) complete(null, "verification message too large");
        else if (message.startsWith(TOKEN)) complete(message.substring(TOKEN.length()), null);
        else if (message.startsWith(ERROR)) complete(null, message.substring(ERROR.length(), Math.min(message.length(), MAX_ERROR_LENGTH)));
    }

    private synchronized void complete(@Nullable String token, @Nullable String error) {
        if (finished.getCount() == 0) return;
        this.token = token;
        this.error = error;
        finished.countDown();
    }

    private void destroy() {
        WebView current = view;
        view = null;
        if (current != null) current.destroy();
    }

    private static IOException timeout() {
        return new IOException("PO token: mint timeout stage=webview");
    }

    private class Client extends WebViewClient {

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            return request.isForMainFrame();
        }

        @Override
        public void onReceivedError(@NonNull WebView view, @NonNull WebResourceRequest request, @NonNull WebResourceError error) {
            if (request.isForMainFrame()) complete(null, "WebView load failed: " + error.getDescription());
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private final class OreoClient extends Client {

        @Override
        public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            complete(null, "WebView renderer exited");
            destroy();
            return true;
        }
    }
}
