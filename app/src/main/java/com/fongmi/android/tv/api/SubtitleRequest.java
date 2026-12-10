package com.fongmi.android.tv.api;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.impl.ApiCallback;
import com.fongmi.android.tv.utils.ResUtil;

import java.io.IOException;

import okhttp3.Request;
import okhttp3.Response;

record SubtitleRequest<T>(Request request, ApiCallback.Parser<T> parser) {

    static String read(Response response) throws IOException {
        checkResponse(response);
        String text = response.body().string();
        if (text.isEmpty()) throw new IOException(ResUtil.getString(R.string.error_empty));
        return text;
    }

    static void checkResponse(Response response) throws IOException {
        if (!response.isSuccessful()) throw httpError(response);
    }

    static IOException httpError(Response response) {
        return new IOException("HTTP " + response.code() + " " + response.message());
    }
}
