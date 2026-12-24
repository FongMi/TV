package com.fongmi.android.tv.player.exo;

import android.net.Uri;
import android.util.Base64;

import androidx.media3.common.MediaItem;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.ResolvingDataSource;
import androidx.media3.datasource.okhttp.OkHttpDataSource;
import androidx.media3.exoplayer.drm.DefaultDrmSessionManagerProvider;
import androidx.media3.exoplayer.drm.DrmSessionManager;
import androidx.media3.exoplayer.drm.ExoMediaDrm;
import androidx.media3.exoplayer.drm.HttpMediaDrmCallback;
import androidx.media3.exoplayer.drm.MediaDrmCallback;
import androidx.media3.exoplayer.drm.MediaDrmCallbackException;
import androidx.media3.exoplayer.source.LoadEventInfo;

import com.fongmi.android.tv.bean.Drm;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.StringJoiner;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;

final class DrmLicenseCallback implements MediaDrmCallback {

    private static final Pattern CHALLENGE = Pattern.compile("([RbBD])\\{SSM}");
    private static final OkHttpDataSource.Factory LICENSE_DATA_SOURCE = new OkHttpDataSource.Factory(new OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).build());

    private final String requestTemplate;
    private final String responseFormat;
    private final HttpMediaDrmCallback license;
    private final HttpMediaDrmCallback provisioning;

    DrmLicenseCallback(MediaItem.DrmConfiguration config, Drm drm) {
        requestTemplate = drm.getRequestTemplate();
        responseFormat = drm.getResponseFormat();
        HttpUrl licenseUrl = HttpUrl.get(config.licenseUri.toString());
        if (!licenseUrl.username().isEmpty() || !licenseUrl.password().isEmpty() || licenseUrl.fragment() != null) throw new IllegalArgumentException("Invalid DRM license endpoint");
        license = new HttpMediaDrmCallback(licenseUrl.toString(), true, new ResolvingDataSource.Factory(LICENSE_DATA_SOURCE, spec -> checkOrigin(licenseUrl, spec)));
        config.licenseRequestHeaders.forEach(license::setKeyRequestProperty);
        provisioning = new HttpMediaDrmCallback(null, new DefaultHttpDataSource.Factory());
    }

    static DrmSessionManager createManager(MediaItem item, Drm drm) {
        MediaItem.DrmConfiguration config = item.localConfiguration.drmConfiguration;
        if (config == null) return DrmSessionManager.DRM_UNSUPPORTED;
        return DefaultDrmSessionManagerProvider.createPlaybackManager(config, new DrmLicenseCallback(config, drm));
    }

    private static DataSpec checkOrigin(HttpUrl endpoint, DataSpec spec) throws IOException {
        HttpUrl target = HttpUrl.parse(spec.uri.toString());
        if (target != null && endpoint.scheme().equals(target.scheme()) && endpoint.host().equals(target.host()) && endpoint.port() == target.port() && target.username().isEmpty() && target.password().isEmpty()) return spec;
        throw new IOException("DRM license redirected outside its configured origin");
    }

    @Override
    public Response executeProvisionRequest(UUID uuid, ExoMediaDrm.ProvisionRequest request) throws MediaDrmCallbackException {
        return provisioning.executeProvisionRequest(uuid, request);
    }

    @Override
    public Response executeKeyRequest(UUID uuid, ExoMediaDrm.KeyRequest request) throws MediaDrmCallbackException {
        byte[] body;
        try {
            body = encodeRequest(requestTemplate, request.getData());
        } catch (IllegalArgumentException e) {
            throw invalidExchange("Invalid DRM request template", null);
        }
        Response response = license.executeKeyRequest(uuid, new ExoMediaDrm.KeyRequest(body, request.getLicenseServerUrl(), request.getRequestType()));
        try {
            byte[] data = decodeResponse(responseFormat, response.data);
            if (response.data == data) return response;
            Response.Builder decoded = new Response.Builder(data);
            if (response.loadEventInfo != null) decoded.setLoadEventInfo(response.loadEventInfo);
            return decoded.build();
        } catch (IllegalArgumentException | IllegalStateException | JsonParseException e) {
            throw invalidExchange("Invalid DRM license response", response.loadEventInfo);
        }
    }

    private static MediaDrmCallbackException invalidExchange(String reason, LoadEventInfo load) {
        if (load != null) return new MediaDrmCallbackException(load.dataSpec, load.uri, load.responseHeaders, load.bytesLoaded, new IOException(reason));
        return new MediaDrmCallbackException(new DataSpec(Uri.EMPTY), Uri.EMPTY, Map.of(), 0, new IOException(reason));
    }

    private static byte[] encodeRequest(String template, byte[] challenge) {
        if (template.isEmpty() || template.equals("R{SSM}")) return challenge;
        Matcher matcher = CHALLENGE.matcher(template);
        if (!matcher.find()) throw new IllegalArgumentException("Missing DRM challenge placeholder");
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        int start = 0;
        do {
            append(body, template.substring(start, matcher.start()).getBytes(StandardCharsets.UTF_8));
            append(body, encodeChallenge(matcher.group(1).charAt(0), challenge));
            start = matcher.end();
        } while (matcher.find());
        append(body, template.substring(start).getBytes(StandardCharsets.UTF_8));
        return body.toByteArray();
    }

    private static byte[] encodeChallenge(char type, byte[] challenge) {
        if (type == 'R') return challenge;
        if (type == 'D') {
            StringJoiner numbers = new StringJoiner(",");
            for (byte value : challenge) numbers.add(Integer.toString(value & 0xff));
            return numbers.toString().getBytes(StandardCharsets.UTF_8);
        }
        String base64 = Base64.encodeToString(challenge, Base64.NO_WRAP);
        return (type == 'B' ? Uri.encode(base64) : base64).getBytes(StandardCharsets.UTF_8);
    }

    private static void append(ByteArrayOutputStream stream, byte[] bytes) {
        stream.write(bytes, 0, bytes.length);
    }

    private static byte[] decodeResponse(String format, byte[] data) {
        if (format.isEmpty() || format.equals("R")) return data;
        if (format.equals("B")) return Base64.decode(data, Base64.DEFAULT);
        if (format.startsWith("BJ")) return jsonField(Base64.decode(data, Base64.DEFAULT), format.substring(2));
        if (format.startsWith("JB")) return Base64.decode(jsonField(data, format.substring(2)), Base64.DEFAULT);
        if (format.startsWith("J")) return jsonField(data, format.substring(1));
        throw new IllegalArgumentException("Unsupported DRM response format");
    }

    private static byte[] jsonField(byte[] data, String field) {
        var value = JsonParser.parseString(new String(data, StandardCharsets.UTF_8)).getAsJsonObject().get(field);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) throw new IllegalArgumentException("Missing DRM license field");
        return value.getAsString().getBytes(StandardCharsets.UTF_8);
    }
}
