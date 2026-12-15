/*
 * Copyright (C) 2016 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.fongmi.android.tv.player.media;

import static androidx.media3.common.util.Assertions.checkArgument;

import android.graphics.Bitmap;
import androidx.annotation.Nullable;
import androidx.media3.common.util.BitmapLoader;
import androidx.media3.common.util.UnstableApi;
import com.google.common.io.ByteStreams;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;
import com.google.common.util.concurrent.SettableFuture;
import java.io.IOException;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.Response;
import okhttp3.ResponseBody;

/** Loads a bitmap from a caller-configured HTTP request with a bounded encoded size. */
@UnstableApi
public final class OkHttpBitmapLoader {
  private final BitmapLoader decoder;
  private final int maximumInputSize;

  /** Creates a loader using the specified decoder and maximum encoded size in bytes. */
  public OkHttpBitmapLoader(BitmapLoader decoder, int maximumInputSize) {
    checkArgument(maximumInputSize > 0);
    this.decoder = decoder;
    this.maximumInputSize = maximumInputSize;
  }

  /** Enqueues the call. Cancelling the returned future cancels any in-flight request or decode. */
  public ListenableFuture<Bitmap> loadBitmap(Call call) {
    SettableFuture<byte[]> bytes = SettableFuture.create();
    bytes.addListener(
        () -> {
          if (bytes.isCancelled()) {
            call.cancel();
          }
        },
        MoreExecutors.directExecutor());
    call.enqueue(
        new Callback() {
          @Override
          public void onFailure(Call call, IOException error) {
            bytes.setException(error);
          }

          @Override
          public void onResponse(Call call, Response response) {
            byte[] data;
            try (Response ignored = response) {
              if (bytes.isCancelled()) {
                return;
              }
              data = readBytes(response);
            } catch (IOException error) {
              bytes.setException(error);
              return;
            }
            bytes.set(data);
          }
        });
    return Futures.transformAsync(bytes, decoder::decodeBitmap, MoreExecutors.directExecutor());
  }

  private byte[] readBytes(Response response) throws IOException {
    if (!response.isSuccessful()) {
      throw new IOException("HTTP " + response.code() + " " + response.message());
    }
    @Nullable ResponseBody body = response.body();
    if (body == null) {
      throw new IOException("Empty artwork");
    }
    if (body.contentLength() > maximumInputSize) {
      throw new IOException("Artwork size limit exceeded");
    }
    byte[] data =
        ByteStreams.toByteArray(ByteStreams.limit(body.byteStream(), (long) maximumInputSize + 1));
    if (data.length == 0) {
      throw new IOException("Empty artwork");
    }
    if (data.length > maximumInputSize) {
      throw new IOException("Artwork size limit exceeded");
    }
    return data;
  }
}
