package com.fongmi.android.tv.bean;

import android.util.Base64;

import androidx.annotation.NonNull;

import com.fongmi.android.tv.App;
import com.github.catvod.utils.Util;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.annotations.SerializedName;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public class ClearKey {

    private static final String DATA_URI = "data:application/json;base64,";
    private static final Pattern HEX_KEY = Pattern.compile("[0-9a-fA-F]{32}");
    private static final int BASE64_FLAGS = Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP;

    @SerializedName("keys")
    private List<Keys> keys;
    @SerializedName("type")
    private String type;

    public static ClearKey objectFrom(String str) throws Exception {
        ClearKey item = App.gson().fromJson(str, ClearKey.class);
        if (item.keys == null) throw new Exception();
        return item;
    }

    public static ClearKey get(String line) {
        ClearKey item = new ClearKey();
        item.keys = new ArrayList<>();
        item.type = "temporary";
        line = line.trim();
        if (line.startsWith(DATA_URI)) line = new String(Base64.decode(line.substring(DATA_URI.length()), Base64.DEFAULT), StandardCharsets.UTF_8).trim();
        if (line.startsWith("{") || line.startsWith("[")) item.addJsonKeys(JsonParser.parseString(line));
        else item.addKeys(line);
        if (item.keys.isEmpty()) throw new IllegalArgumentException("Missing ClearKey pairs");
        return item;
    }

    private void addKeys(String line) {
        for (String pair : line.replace("\"", "").split("[,;]")) {
            String[] values = pair.split(":", 2);
            if (values.length != 2) throw new IllegalArgumentException("Invalid ClearKey pair");
            addHexPair(values[0], values[1]);
        }
    }

    private void addJsonKeys(JsonElement json) {
        if (json.isJsonArray()) {
            for (JsonElement entry : json.getAsJsonArray()) addJsonPair(entry.getAsJsonObject());
        } else {
            JsonObject object = json.getAsJsonObject();
            if (object.has("keys")) addJsonKeys(object.get("keys"));
            else if (object.has("kid")) addJsonPair(object);
            else object.keySet().forEach(kid -> addHexPair(kid, getString(object, kid)));
        }
    }

    private void addJsonPair(JsonObject entry) {
        String kid = getString(entry, "kid");
        if (entry.has("key")) {
            addHexPair(kid, getString(entry, "key"));
        } else {
            if (entry.has("kty") && !getString(entry, "kty").equals("oct")) throw new IllegalArgumentException("Invalid ClearKey JWK type");
            keys.add(new Keys(readJwkValue(kid), readJwkValue(getString(entry, "k"))));
        }
    }

    private static String getString(JsonObject entry, String name) {
        JsonElement value = entry.get(name);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) throw new IllegalArgumentException("Invalid ClearKey field");
        return value.getAsString();
    }

    private void addHexPair(String kid, String key) {
        keys.add(new Keys(readHexValue(kid), readHexValue(key)));
    }

    private static String readHexValue(String value) {
        value = value.trim().replace("-", "");
        if (value.startsWith("0x") || value.startsWith("0X")) value = value.substring(2);
        if (!HEX_KEY.matcher(value).matches()) throw new IllegalArgumentException("Invalid hexadecimal ClearKey value");
        return Base64.encodeToString(Util.hex2byte(value), BASE64_FLAGS);
    }

    private static String readJwkValue(String value) {
        byte[] bytes = Base64.decode(value, Base64.URL_SAFE);
        if (bytes.length != 16) throw new IllegalArgumentException("Invalid ClearKey JWK value");
        return Base64.encodeToString(bytes, BASE64_FLAGS);
    }

    @NonNull
    @Override
    public String toString() {
        return App.gson().toJson(this);
    }

    public static class Keys {

        @SerializedName("kty")
        private String kty;
        @SerializedName("k")
        private String k;
        @SerializedName("kid")
        private String kid;

        public Keys(String kid, String k) {
            this.kty = "oct";
            this.kid = kid;
            this.k = k;
        }
    }
}
