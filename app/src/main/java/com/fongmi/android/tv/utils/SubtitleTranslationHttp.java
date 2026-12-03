package com.fongmi.android.tv.utils;

import okhttp3.OkHttpClient;

public final class SubtitleTranslationHttp {

    private static final OkHttpClient CLIENT = new OkHttpClient.Builder().followRedirects(false).build();

    private SubtitleTranslationHttp() {
    }

    public static OkHttpClient.Builder newBuilder() {
        return CLIENT.newBuilder();
    }
}
