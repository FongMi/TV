/*
 * Copyright (C) 2026 The Android Open Source Project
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

import androidx.media3.common.util.UnstableApi;

import androidx.media3.common.util.Util;

import android.util.Base64;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Parses explicitly supplied local ClearKeys without making a license request. */
@UnstableApi
public final class LocalClearKeyLicense {

  /** Returns lowercase hexadecimal KID-to-key pairs, or an empty map for other DRM sources. */
  public static Map<String, String> parse(@Nullable MediaItem.DrmConfiguration configuration) {
    if (configuration == null
        || !C.CLEARKEY_UUID.equals(configuration.scheme)
        || configuration.licenseUri == null
        || configuration.getKeySetId() != null) {
      return Collections.emptyMap();
    }
    return parse(configuration.licenseUri.toString());
  }

  /** Returns lowercase hexadecimal KID-to-key pairs from an inline ClearKey JSON response. */
  public static Map<String, String> parse(String response) {
    String license = response.trim();
    if (!license.startsWith("{")) {
      return Collections.emptyMap();
    }
    try {
      JSONArray entries = new JSONObject(license).getJSONArray("keys");
      Map<String, String> keys = new LinkedHashMap<>();
      for (int i = 0; i < entries.length(); i++) {
        JSONObject entry = entries.getJSONObject(i);
        if (!"oct".equals(entry.getString("kty"))) {
          return Collections.emptyMap();
        }
        byte[] kid = Base64.decode(entry.getString("kid"), Base64.URL_SAFE);
        byte[] key = Base64.decode(entry.getString("k"), Base64.URL_SAFE);
        if (kid.length != 16 || key.length != 16) {
          return Collections.emptyMap();
        }
        String keyHex = Util.toHexString(key);
        String previous = keys.put(Util.toHexString(kid), keyHex);
        if (previous != null && !previous.equals(keyHex)) {
          return Collections.emptyMap();
        }
      }
      return keys.isEmpty() ? Collections.emptyMap() : Collections.unmodifiableMap(keys);
    } catch (JSONException | IllegalArgumentException e) {
      return Collections.emptyMap();
    }
  }

  private LocalClearKeyLicense() {}
}
