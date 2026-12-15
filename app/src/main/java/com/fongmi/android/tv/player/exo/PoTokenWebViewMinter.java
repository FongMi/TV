package com.fongmi.android.tv.player.exo;

import android.annotation.SuppressLint;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Base64;
import android.util.Log;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.player.extractor.SabrSource;
import com.github.catvod.runtime.NewPipeRuntime;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.TimeZone;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.Call;
import okhttp3.HttpUrl;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

final class PoTokenWebViewMinter implements NewPipeRuntime.PoTokenProvider {

    // BgUtils 4.0.3 的 USER_AGENT；首頁、interpreter、WebView、GenerateIT 全程同一 UA
    // （PipePipe 文件：任一步驟 UA 不同，attestation 會持續被要求）。
    private static final String USER_AGENT =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko)";
    // BotGuard request key（公開常數，BgUtils/SmartTube PoTokenWebView4 皆用此值放 GenerateIT body；
    // 不是 ytcfg 的 INNERTUBE_API_KEY）。
    private static final String REQUEST_KEY = "O43z0dpjhgX20SCx4KAo";
    // WAA 公開 API key，放 GenerateIT 的 x-goog-api-key header（BgUtils getHeaders）。
    private static final String GOOG_API_KEY = "AIzaSyDyT5W0Jh49F30Pqqtyfdf7pDLFKLJoAnw";
    private static final String YOUTUBE_HOME = "https://www.youtube.com";
    private static final String BRIDGE_NAME = "PoTokenBridge";
    private static final int WEBVIEW_TIMEOUT_SECONDS = 20;
    private static final int LOCK_WAIT_SECONDS = 3;
    private static final int MAX_PAGE_BYTES = 8 * 1024 * 1024;
    private static final int MIN_TOKEN_BYTES = 16;
    private static final int MAX_TOKEN_CHARS = 8192;
    private static final int FETCH_TIMEOUT_SECONDS = 15;
    private static final Semaphore MINT_LOCK = new Semaphore(1);

    private final Call.Factory calls;

    PoTokenWebViewMinter(Call.Factory calls) {
        this.calls = calls;
    }

    @Override
    public byte[] poToken(String videoId) throws IOException {
        int offsetMinutes = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000;
        long startedAt = SystemClock.elapsedRealtime();
        try {
            byte[] token = mintExclusively(videoId, startedAt + SabrSource.TOKEN_MINT_TIMEOUT_MS);
            Log.i("TV-Playback", "event=poTokenMint result=success bytes=" + token.length + mintTiming(startedAt, offsetMinutes));
            return token;
        } catch (IOException | RuntimeException e) {
            Log.w("TV-Playback", "event=poTokenMint result=failure" + mintTiming(startedAt, offsetMinutes) + " error=" + e.getMessage());
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            Log.w("TV-Playback", "event=poTokenMint result=failure" + mintTiming(startedAt, offsetMinutes) + " error=interrupted");
            throw new IOException("PO token: interrupted", e);
        }
    }

    private String mintTiming(long startedAt, int offsetMinutes) {
        return " elapsedMs=" + (SystemClock.elapsedRealtime() - startedAt) + " timezoneOffsetMinutes=" + offsetMinutes;
    }

    private byte[] mintExclusively(String videoId, long deadline) throws IOException, InterruptedException {
        if (Looper.myLooper() == Looper.getMainLooper()) throw new IOException("PO token: mint on main thread");
        if (!MINT_LOCK.tryAcquire(LOCK_WAIT_SECONDS, TimeUnit.SECONDS)) throw new IOException("PO token: mint busy");
        try {
            return mint(videoId, deadline);
        } finally {
            MINT_LOCK.release();
        }
    }

    private byte[] mint(String videoId, long deadline) throws IOException, InterruptedException {
        String page = fetch(YOUTUBE_HOME, deadline);
        String ytcfg = extractYtcfg(page);
        JSONObject challenge = extractChallenge(page);
        String program = challenge.optString("program");
        String globalName = challenge.optString("globalName");
        if (program.isEmpty() || globalName.isEmpty()) throw new IOException("PO token: incomplete bgChallenge");
        String interpreter = readInterpreter(challenge, deadline);
        return mintInWebView(buildHtml(ytcfg, interpreter, program, globalName, videoId), deadline);
    }

    private String readInterpreter(JSONObject challenge, long deadline) throws IOException {
        JSONObject resource = challenge.optJSONObject("interpreterUrl");
        String interpreterUrl = resource == null ? "" : resource.optString("privateDoNotAccessOrElseTrustedResourceUrlWrappedValue");
        if (!interpreterUrl.isEmpty()) {
            String url = interpreterUrl.startsWith("//") ? "https:" + interpreterUrl : interpreterUrl.replaceFirst("^http://", "https://");
            if (!isAllowedHost(url)) throw new IOException("PO token: interpreter host not allowed");
            return fetch(url, deadline);
        }
        JSONObject inline = challenge.optJSONObject("interpreterJavascript");
        String interpreter = inline == null ? "" : inline.optString("privateDoNotAccessOrElseSafeScriptWrappedValue");
        if (interpreter.isEmpty()) throw new IOException("PO token: incomplete bgChallenge");
        return interpreter;
    }

    /** 找含 EVENT_ID 的 ytcfg.set({...})，回傳其 JSON 物件文字。 */
    static String extractYtcfg(String page) throws IOException {
        int from = 0;
        while (true) {
            int start = page.indexOf("ytcfg.set(", from);
            if (start < 0) throw new IOException("PO token: ytcfg not found");
            int brace = page.indexOf('{', start);
            String json = brace < 0 ? null : extractJsonObject(page, brace);
            JSONObject config = parseObject(json);
            if (config != null && config.opt("EVENT_ID") instanceof String eventId && !eventId.isEmpty()) return json;
            from = start + 1;
        }
    }

    /**
     * 找 window.ytAtN(...) 內的 bgChallenge。
     *
     * 真實首頁形狀（2026-12-16 實抓驗證）是 loose JSON：
     * {@code window.ytAtN({'R': '\x7b\x22bgChallenge\x22:...'})}，R 是單引號
     * JS 字串、內容為 hex 跳脫的 JSON 文字，解開後 bgChallenge 在根層。
     * BgUtils 以 parseLooseJSON 處理此形狀。另相容舊假設形狀
     * {@code {"R":{"bgChallenge":{...}}}} 與 R 為 JSON 字串的形狀。
     */
    static JSONObject extractChallenge(String page) throws IOException {
        int from = 0;
        while (true) {
            int start = page.indexOf("window.ytAtN(", from);
            if (start < 0) throw new IOException("PO token: bgChallenge not found");
            JSONObject challenge = challengeFromYtAtN(page, start);
            if (challenge != null) return challenge;
            from = start + 1;
        }
    }

    private static JSONObject challengeFromYtAtN(String page, int start) {
        // 形狀 B：{'R': '<JS 字串>'} 或 {"R": "<JSON 字串>"}
        int rKey = page.indexOf("'R':", start);
        int rKeyDouble = page.indexOf("\"R\":", start);
        if (rKey < 0 || (rKeyDouble >= 0 && rKeyDouble < rKey)) rKey = rKeyDouble;
        if (rKey >= 0 && rKey - start < 64) {
            int quote = rKey + 4;
            while (quote < page.length() && Character.isWhitespace(page.charAt(quote))) quote++;
            if (quote < page.length()
                    && (page.charAt(quote) == '\'' || page.charAt(quote) == '"')) {
                String decoded = decodeJsString(page, quote);
                JSONObject challenge = challengeFromJsonText(decoded);
                if (challenge != null) return challenge;
            }
        }
        // 形狀 A：{"R":{"bgChallenge":{...}}}
        int brace = page.indexOf('{', start);
        String json = brace < 0 ? null : extractJsonObject(page, brace);
        JSONObject root = parseObject(json);
        if (root == null) return null;
        JSONObject r = root.optJSONObject("R");
        return (r == null ? root : r).optJSONObject("bgChallenge");
    }

    private static JSONObject challengeFromJsonText(String text) {
        JSONObject root = parseObject(text);
        if (root == null) return null;
        JSONObject challenge = root.optJSONObject("bgChallenge");
        if (challenge != null) return challenge;
        JSONObject r = root.optJSONObject("R");
        return r == null ? null : r.optJSONObject("bgChallenge");
    }

    private static JSONObject parseObject(String text) {
        if (text == null) return null;
        try {
            return new JSONObject(text);
        } catch (JSONException e) {
            return null;
        }
    }

    /** 解開 JS 字串字面值（單/雙引號，含 hex/unicode 跳脫與一般跳脫），失敗回 null。 */
    static String decodeJsString(String text, int quoteStart) {
        char quote = text.charAt(quoteStart);
        StringBuilder out = new StringBuilder();
        for (int i = quoteStart + 1; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == quote) return out.toString();
            if (c != '\\') {
                out.append(c);
                continue;
            }
            if (++i >= text.length()) return null;
            char esc = text.charAt(i);
            switch (esc) {
                case 'x' -> {
                    if (i + 2 >= text.length()) return null;
                    try {
                        out.append((char) Integer.parseInt(text.substring(i + 1, i + 3), 16));
                    } catch (NumberFormatException e) {
                        return null;
                    }
                    i += 2;
                }
                case 'u' -> {
                    if (i + 4 >= text.length()) return null;
                    try {
                        out.append((char) Integer.parseInt(text.substring(i + 1, i + 5), 16));
                    } catch (NumberFormatException e) {
                        return null;
                    }
                    i += 4;
                }
                case 'n' -> out.append('\n');
                case 'r' -> out.append('\r');
                case 't' -> out.append('\t');
                case 'b' -> out.append('\b');
                case 'f' -> out.append('\f');
                default -> out.append(esc);
            }
        }
        return null;
    }

    /** 從 start 的 '{' 起做括號配平（處理字串與跳脫），回傳完整 JSON 物件文字或 null。 */
    static String extractJsonObject(String text, int start) {
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = start; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inString) {
                if (escaped) escaped = false;
                else if (c == '\\') escaped = true;
                else if (c == '"') inString = false;
            } else if (c == '"') {
                inString = true;
            } else if (c == '{') {
                depth++;
            } else if (c == '}' && --depth == 0) {
                return text.substring(start, i + 1);
            }
        }
        return null;
    }

    private byte[] mintInWebView(String html, long deadline) throws IOException, InterruptedException {
        MintBridge bridge = new MintBridge();
        Handler main = new Handler(Looper.getMainLooper());
        AtomicReference<WebView> holder = new AtomicReference<>();
        long now = SystemClock.elapsedRealtime();
        long webDeadline = Math.min(deadline, now + WEBVIEW_TIMEOUT_SECONDS * 1000L);
        if (webDeadline <= now) throw new IOException("PO token: mint timeout stage=webview");
        Runnable load = () -> loadWebView(holder, bridge, html, webDeadline);
        if (!main.post(load)) throw new IOException("PO token: WebView unavailable");
        try {
            return bridge.awaitToken(webDeadline - SystemClock.elapsedRealtime());
        } finally {
            main.removeCallbacks(load);
            main.post(() -> destroyWebView(holder.get()));
        }
    }

    private void loadWebView(AtomicReference<WebView> holder, MintBridge bridge, String html, long deadline) {
        if (SystemClock.elapsedRealtime() >= deadline) {
            bridge.onError("mint timeout stage=webview");
            return;
        }
        try {
            WebView view = new WebView(App.get());
            holder.set(view);
            configureWebView(view, bridge);
            view.loadDataWithBaseURL(YOUTUBE_HOME, html, "text/html", "UTF-8", null);
        } catch (RuntimeException e) {
            bridge.onError("WebView unavailable: " + e.getMessage());
        }
    }

    private void destroyWebView(WebView view) {
        if (view == null) return;
        view.stopLoading();
        view.removeJavascriptInterface(BRIDGE_NAME);
        view.destroy();
    }

    /** token 可能是 base64url 或標準 base64，統一正規化後解碼並檢查長度。 */
    static byte[] decodeToken(String token) throws IOException {
        if (token == null || token.isEmpty()) throw new IOException("PO token: empty token");
        if (token.length() > MAX_TOKEN_CHARS) throw new IOException("PO token: token too large");
        String normalized = token.replace('-', '+').replace('_', '/');
        int padding = (4 - normalized.length() % 4) % 4;
        normalized += "===".substring(0, padding);
        byte[] decoded;
        try {
            decoded = Base64.decode(normalized, Base64.NO_WRAP);
        } catch (IllegalArgumentException e) {
            throw new IOException("PO token: invalid base64", e);
        }
        if (decoded.length < MIN_TOKEN_BYTES) throw new IOException("PO token: token too short");
        return decoded;
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void configureWebView(WebView view, MintBridge bridge) {
        WebSettings settings = view.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setUserAgentString(USER_AGENT);
        view.setWebViewClient(new WebViewClient() {
            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) bridge.onError("WebView load failed: " + error.getDescription());
            }
        });
        view.addJavascriptInterface(bridge, BRIDGE_NAME);
    }

    private static final class MintBridge {

        private final CountDownLatch finished = new CountDownLatch(1);
        private final AtomicBoolean complete = new AtomicBoolean();
        private String token;
        private String error;

        @JavascriptInterface
        public void onToken(String token) {
            if (token == null || token.isEmpty()) onError("empty token");
            else if (token.length() > MAX_TOKEN_CHARS) onError("token too large");
            else finish(token, null);
        }

        @JavascriptInterface
        public void onError(String message) {
            finish(null, message == null ? "unknown" : message.substring(0, Math.min(message.length(), 512)));
        }

        private void finish(String token, String error) {
            if (!complete.compareAndSet(false, true)) return;
            this.token = token;
            this.error = error;
            finished.countDown();
        }

        private byte[] awaitToken(long waitMs) throws IOException, InterruptedException {
            if (!finished.await(waitMs, TimeUnit.MILLISECONDS)) throw new IOException("PO token: mint timeout stage=webview");
            if (error != null) throw new IOException("PO token: " + error);
            return decodeToken(token);
        }
    }

    private String buildHtml(String ytcfg, String interpreter, String program,
                             String globalName, String videoId) {
        // BotGuard snapshot / GenerateIT / mint 形狀依 BgUtils 4.x 文件；
        // identifier 使用 videoId（content-bound）。
        // ytcfg 與 interpreter 內的 </script 需跳脫，避免提前結束 script 區塊。
        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\"></head><body><script>"
                + "window.yt={config_:" + escapeScript(ytcfg) + "};"
                + "</script><script>" + escapeScript(interpreter) + "</script><script>"
                + "(async()=>{let stage='vm';try{"
                + "const b64ToU8=(s)=>{s=s.replace(/-/g,'+').replace(/_/g,'/');"
                + "while(s.length%4)s+='=';const b=atob(s);const u=new Uint8Array(b.length);"
                + "for(let i=0;i<b.length;i++)u[i]=b.charCodeAt(i);return u;};"
                + "const u8ToB64url=(u)=>{let b='';for(let i=0;i<u.length;i++)b+=String.fromCharCode(u[i]);"
                + "return btoa(b).replace(/\\+/g,'-').replace(/\\//g,'_').replace(/=+$/,'');};"
                + "const webPoSignalOutput=[];"
                + "const vm=window[" + JSONObject.quote(globalName) + "];"
                + "if(!vm||typeof vm.a!=='function')throw new Error('BotGuard vm not found');"
                + "const asyncSnapshotFunction=await new Promise((resolve,reject)=>{"
                + "const timer=setTimeout(()=>reject(new Error('BotGuard snapshot unavailable')),10000);"
                + "const ready=(snapshot)=>{clearTimeout(timer);"
                + "if(typeof snapshot==='function')resolve(snapshot);"
                + "else reject(new Error('BotGuard snapshot unavailable'));};"
                + "const noop=()=>{};"
                + "try{vm.a(" + JSONObject.quote(program)
                + ",ready,true,undefined,noop,[[],[]],undefined,false,[noop,noop,noop,noop,noop]);}"
                + "catch(e){clearTimeout(timer);reject(e);}});"
                // snapshot(callback, [contentBinding, signedTimestamp, webPoSignalOutput, skipPrivacyBuffer])
                + "stage='snapshot';"
                + "const botguardResponse=await new Promise((resolve,reject)=>{"
                + "asyncSnapshotFunction((r)=>r?resolve(r):reject(new Error('BotGuard snapshot empty')),"
                + "[undefined,undefined,webPoSignalOutput,undefined]);});"
                + "stage='generateIT';"
                + "const itResponse=await fetch('https://www.youtube.com/api/jnn/v1/GenerateIT',{method:'POST',"
                + "headers:{'Content-Type':'application/json+protobuf','x-goog-api-key':" + JSONObject.quote(GOOG_API_KEY)
                + ",'x-user-agent':'grpc-web-javascript/0.1'},"
                + "body:JSON.stringify([" + JSONObject.quote(REQUEST_KEY) + ",botguardResponse])});"
                + "if(!itResponse.ok)throw new Error('GenerateIT HTTP '+itResponse.status);"
                + "const integrityTokenData=await itResponse.json();"
                + "if(!integrityTokenData||!integrityTokenData[0])throw new Error('GenerateIT empty integrity token');"
                + "stage='minter';"
                + "const getMinter=webPoSignalOutput[0];"
                + "if(typeof getMinter!=='function')throw new Error('BotGuard minter unavailable');"
                // getMinter 吃 integrity token bytes；mintCallback 吃 identifier bytes、回 Uint8Array。
                + "const mintCallback=await getMinter(b64ToU8(integrityTokenData[0]));"
                + "if(typeof mintCallback!=='function')throw new Error('BotGuard mint callback unavailable');"
                + "const tokenBytes=await mintCallback(new TextEncoder().encode(" + JSONObject.quote(videoId) + "));"
                + "if(!(tokenBytes instanceof Uint8Array)||!tokenBytes.length)throw new Error('BotGuard mint empty');"
                + "PoTokenBridge.onToken(u8ToB64url(tokenBytes));"
                + "}catch(e){PoTokenBridge.onError('stage='+stage+' '+String(e&&e.message||e));}})();"
                + "</script></body></html>";
    }

    static String escapeScript(String js) {
        // HTML parser 對 </script 不分大小寫，跳脫也要不分大小寫。
        return js.replaceAll("(?i)</script", "<\\\\/script");
    }

    static boolean isAllowedHost(String url) {
        HttpUrl parsed = HttpUrl.parse(url);
        if (parsed == null || !parsed.isHttps()) return false;
        String host = parsed.host();
        return matchesDomain(host, "youtube.com") || matchesDomain(host, "gstatic.com") || matchesDomain(host, "google.com");
    }

    private static boolean matchesDomain(String host, String domain) {
        return host.equals(domain) || host.endsWith("." + domain);
    }

    private String fetch(String url, long deadline) throws IOException {
        Request request = new Request.Builder().url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept-Language", "en-US,en;q=0.7")
                .build();
        Call call = calls.newCall(request);
        long remainingMs = deadline - SystemClock.elapsedRealtime();
        if (remainingMs <= 0) throw new IOException("PO token: mint timeout stage=fetch");
        call.timeout().timeout(Math.min(FETCH_TIMEOUT_SECONDS * 1000L, remainingMs),
                TimeUnit.MILLISECONDS);
        try (Response response = call.execute()) {
            if (!isAllowedHost(response.request().url().toString())) throw new IOException("PO token: fetch redirected to disallowed host");
            if (!response.isSuccessful()) throw new IOException("PO token: fetch HTTP " + response.code());
            ResponseBody body = response.body();
            if (body == null) throw new IOException("PO token: empty fetch body");
            return readBody(body.byteStream());
        }
    }

    private String readBody(InputStream input) throws IOException {
        byte[] buffer = new byte[8192];
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (output.size() + count > MAX_PAGE_BYTES) throw new IOException("PO token: fetch body too large");
            output.write(buffer, 0, count);
        }
        return new String(output.toByteArray(), StandardCharsets.UTF_8);
    }
}
