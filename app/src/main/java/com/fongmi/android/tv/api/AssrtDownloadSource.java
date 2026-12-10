package com.fongmi.android.tv.api;

import androidx.annotation.NonNull;

import com.fongmi.android.tv.bean.SubtitleSearchItem;
import com.google.common.primitives.Ints;

import java.io.IOException;
import java.util.List;
import java.util.Set;

import okhttp3.HttpUrl;
import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.Response;
import okio.ByteString;

final class AssrtDownloadSource implements Interceptor {

    private static final Set<String> FILE_HOSTS = Set.of("file0.assrt.net", "file1.assrt.net");
    private static final ByteString ZIP_SIGNATURE = ByteString.decodeHex("504b0304");

    private final boolean zip;

    AssrtDownloadSource(boolean zip) {
        this.zip = zip;
    }

    static HttpUrl fileUrl(SubtitleSearchItem file) {
        return downloadUrl(HttpUrl.parse(file.getUrl()));
    }

    static HttpUrl downloadUrl(HttpUrl url) {
        if (url == null || url.port() != HttpUrl.defaultPort(url.scheme()) || !url.username().isEmpty() || !url.password().isEmpty() || subtitleId(url) == 0) return null;
        if (isWebsite(url)) return url.isHttps() && isPackage(url) ? url : null;
        if (!FILE_HOSTS.contains(url.host()) || (!isPackage(url) && !isArchiveMember(url))) return null;
        return url.newBuilder().scheme("https").port(443).build();
    }

    static int subtitleId(HttpUrl url) {
        if (url.pathSize() < 2) return 0;
        Integer id = Ints.tryParse(url.pathSegments().get(1));
        return id != null && id > 0 ? id : 0;
    }

    static boolean isWebsite(HttpUrl url) {
        return AssrtMirrorSource.HOSTS.stream().anyMatch(host -> host.host().equals(url.host()));
    }

    static boolean isPackage(HttpUrl url) {
        return url.pathSize() == 3 && url.pathSegments().get(0).equals("download") && !filename(url).isEmpty();
    }

    private static boolean isArchiveMember(HttpUrl url) {
        return url.pathSize() == 5 && url.pathSegments().get(0).equals("onthefly") && !filename(url).isEmpty();
    }

    static String filename(HttpUrl url) {
        return url.pathSegments().get(url.pathSize() - 1);
    }

    static boolean matchesPackage(SubtitleSearchItem file, HttpUrl original) {
        HttpUrl url = fileUrl(file);
        return url != null && !isWebsite(url) && url.pathSegments().equals(original.pathSegments());
    }

    static boolean isZipPackage(SubtitleSearchItem file) {
        HttpUrl url = fileUrl(file);
        return url != null && isPackage(url) && file.isZip();
    }

    static List<HttpUrl> websites(HttpUrl url) {
        return AssrtMirrorSource.HOSTS.stream().filter(host -> !host.host().equals(url.host())).map(host -> host.newBuilder().encodedPath(url.encodedPath()).build()).toList();
    }

    @NonNull
    @Override
    public Response intercept(@NonNull Chain chain) throws IOException {
        Request request = chain.request();
        Response response = chain.proceed(request);
        if (isWebsite(request.url()) && response.isRedirect()) response = followFileRedirect(chain, request, response);
        return validateFile(response);
    }

    private Response followFileRedirect(Chain chain, Request request, Response response) throws IOException {
        HttpUrl target;
        try (response) {
            String location = response.header("Location");
            target = location == null ? null : downloadUrl(request.url().resolve(location));
            if (target == null || isWebsite(target) || !target.pathSegments().equals(request.url().pathSegments())) throw new IOException("Invalid ASSRT download redirect");
        }
        return chain.proceed(request.newBuilder().url(target).build());
    }

    private Response validateFile(Response response) throws IOException {
        try {
            if (response.code() != 200) throw SubtitleRequest.httpError(response);
            MediaType type = response.body().contentType();
            if (type != null && (type.subtype().equals("html") || type.subtype().equals("xhtml+xml"))) throw new IOException("Invalid ASSRT subtitle response");
            if (zip && !response.peekBody(ZIP_SIGNATURE.size()).source().rangeEquals(0, ZIP_SIGNATURE)) throw new IOException("Invalid ASSRT ZIP response");
            return response;
        } catch (IOException | RuntimeException e) {
            response.close();
            throw e;
        }
    }
}
