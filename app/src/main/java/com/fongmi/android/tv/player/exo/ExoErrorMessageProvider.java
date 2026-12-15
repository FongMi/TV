package com.fongmi.android.tv.player.exo;

import androidx.media3.common.PlaybackException;
import androidx.media3.common.util.StuckPlayerException;
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.player.extractor.SabrSource;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.UrlUtil;

import java.nio.charset.StandardCharsets;

public class ExoErrorMessageProvider {

    public String get(PlaybackException e) {
        var verification = SabrSource.verificationError(e);
        if (verification != null) return ResUtil.getString(verification.isRequired() ? R.string.error_youtube_verification : R.string.error_youtube_pending);
        return switch (e.errorCode) {
            case PlaybackException.ERROR_CODE_TIMEOUT -> timeout(e);
            case PlaybackException.ERROR_CODE_UNSPECIFIED -> "Unspecified";
            case PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK -> "Failed Runtime Check";
            case PlaybackException.ERROR_CODE_IO_UNSPECIFIED -> "IO Unspecified";
            case PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> httpError(e);
            case PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE -> "Invalid HTTP Content Type";
            case PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> "Network Connection Failed";
            case PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "Network Connection Timeout";
            case PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE -> "Read Position Out Of Range";
            case PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED -> "Manifest Malformed";
            case PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED -> "Container Malformed";
            case PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED -> "Manifest Unsupported";
            case PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> "Container Unsupported";
            case PlaybackException.ERROR_CODE_DECODER_INIT_FAILED -> "Decoder Init Failed";
            case PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED -> "Decoder Query Failed";
            case PlaybackException.ERROR_CODE_DECODING_FAILED -> "Decoding Failed";
            case PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> "Decoding Format Unsupported";
            case PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED -> "Decoding Resources Reclaimed";
            case PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES -> "Decoding Format Exceeds Capabilities";
            case PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED -> "Audio Track Init Failed";
            case PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED -> "Audio Track Write Failed";
            case PlaybackException.ERROR_CODE_DRM_UNSPECIFIED -> "DRM Unspecified";
            case PlaybackException.ERROR_CODE_DRM_SYSTEM_ERROR -> "DRM System Error";
            case PlaybackException.ERROR_CODE_DRM_CONTENT_ERROR -> "DRM Content Error";
            case PlaybackException.ERROR_CODE_DRM_DEVICE_REVOKED -> "DRM Device Revoked";
            case PlaybackException.ERROR_CODE_DRM_LICENSE_EXPIRED -> "DRM License Expired";
            case PlaybackException.ERROR_CODE_DRM_PROVISIONING_FAILED -> "DRM Provisioning Failed";
            case PlaybackException.ERROR_CODE_DRM_DISALLOWED_OPERATION -> "DRM Disallowed Operation";
            case PlaybackException.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED -> "DRM License Acquisition Failed";
            default -> e.getErrorCodeName();
        };
    }

    private String timeout(PlaybackException error) {
        if (error.getCause() instanceof StuckPlayerException stuck && stuck.stuckType == StuckPlayerException.STUCK_BUFFERING_NO_PROGRESS) return ResUtil.getString(R.string.error_play_timeout);
        return "Timeout";
    }

    private String httpError(PlaybackException e) {
        for (Throwable cause = e.getCause(); cause != null; cause = cause.getCause()) {
            if (!(cause instanceof InvalidResponseCodeException error)) continue;
            String message = "HTTP " + error.responseCode;
            String detail = proxyMessage(error);
            return detail.isEmpty() ? message : message + ": " + detail;
        }
        return "Bad HTTP Status";
    }

    private String proxyMessage(InvalidResponseCodeException error) {
        if (!error.dataSpec.uri.toString().startsWith(UrlUtil.getProxyPrefix())) return "";
        boolean marked = error.headerFields.entrySet().stream().anyMatch(entry -> "X-TV-Proxy-Error".equalsIgnoreCase(entry.getKey()) && entry.getValue().contains("1"));
        boolean plain = error.headerFields.entrySet().stream().anyMatch(entry -> "Content-Type".equalsIgnoreCase(entry.getKey()) && entry.getValue().stream().anyMatch(value -> "text/plain".equalsIgnoreCase(value.split(";", 2)[0].trim())));
        if (!marked || !plain) return "";
        String message = new String(error.responseBody, 0, Math.min(error.responseBody.length, 1024), StandardCharsets.UTF_8).replaceAll("https?://\\S+", "[URL]").replaceAll("\\s+", " ").trim();
        return message.substring(0, Math.min(message.length(), 240));
    }
}
