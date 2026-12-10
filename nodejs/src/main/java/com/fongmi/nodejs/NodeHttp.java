package com.fongmi.nodejs;

import com.github.catvod.net.OkHttp;

import java.net.Proxy;

import okhttp3.ConnectionPool;
import okhttp3.Dispatcher;
import okhttp3.Dns;
import okhttp3.OkHttpClient;

final class NodeHttp {

    private NodeHttp() {
    }

    static OkHttpClient.Builder loopbackBuilder() {
        OkHttpClient.Builder builder = OkHttp.client().newBuilder().dispatcher(new Dispatcher()).connectionPool(new ConnectionPool())
                .proxy(Proxy.NO_PROXY).dns(Dns.SYSTEM).followRedirects(false).followSslRedirects(false);
        builder.interceptors().clear();
        builder.networkInterceptors().clear();
        return builder;
    }
}
