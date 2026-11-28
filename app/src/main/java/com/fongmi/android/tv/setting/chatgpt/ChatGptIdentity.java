package com.fongmi.android.tv.setting.chatgpt;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.Signature;
import java.security.spec.RSAPublicKeySpec;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import okio.ByteString;

record ChatGptIdentity(String subject, String email) {

    static ChatGptIdentity verify(String token, JsonObject jwks, String audience, String nonce, long now) throws IOException {
        try {
            String[] parts = parts(token);
            verifySignature(parts, jwks);
            return readClaims(decodeJson(parts[1]), audience, nonce, TimeUnit.MILLISECONDS.toSeconds(now));
        } catch (RuntimeException | GeneralSecurityException e) {
            throw new IOException("Invalid ChatGPT ID token");
        }
    }

    private static ChatGptIdentity readClaims(JsonObject claims, String audience, String nonce, long seconds) throws GeneralSecurityException {
        if (!ChatGptSignIn.ISSUER.equals(field(claims, "iss")) || !matchesAudience(claims, audience) || !nonce.equals(field(claims, "nonce"))) throw new GeneralSecurityException();
        if (claims.get("exp").getAsLong() <= seconds || claims.get("iat").getAsLong() > seconds + 60 || claims.has("nbf") && claims.get("nbf").getAsLong() > seconds + 60) throw new GeneralSecurityException();
        String subject = field(claims, "sub");
        if (subject.isBlank()) throw new GeneralSecurityException();
        String email = field(claims, "email");
        return new ChatGptIdentity(subject, email.isBlank() ? field(claims, "name") : email);
    }

    private static String[] parts(String token) {
        String[] parts = token.split("\\.", -1);
        if (parts.length != 3) throw new IllegalArgumentException();
        return parts;
    }

    private static JsonObject decodeJson(String part) {
        return JsonParser.parseString(new String(decode(part), StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static byte[] decode(String value) {
        if (!value.matches("[A-Za-z0-9_-]+")) throw new IllegalArgumentException();
        return Objects.requireNonNull(ByteString.decodeBase64(value)).toByteArray();
    }

    private static JsonObject findKey(JsonObject jwks, String keyId) throws GeneralSecurityException {
        if (keyId.isEmpty()) throw new GeneralSecurityException();
        for (JsonElement element : jwks.getAsJsonArray("keys")) {
            JsonObject key = element.getAsJsonObject();
            if (keyId.equals(field(key, "kid")) && "RSA".equals(field(key, "kty")) && (!key.has("use") || "sig".equals(field(key, "use")))) return key;
        }
        throw new GeneralSecurityException();
    }

    private static void verifySignature(String[] parts, JsonObject jwks) throws GeneralSecurityException {
        JsonObject header = decodeJson(parts[0]);
        if (!"RS256".equals(field(header, "alg"))) throw new GeneralSecurityException();
        JsonObject key = findKey(jwks, field(header, "kid"));
        BigInteger modulus = new BigInteger(1, decode(field(key, "n")));
        BigInteger exponent = new BigInteger(1, decode(field(key, "e")));
        Signature signature = Signature.getInstance("SHA256withRSA");
        signature.initVerify(KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(modulus, exponent)));
        signature.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
        if (!signature.verify(decode(parts[2]))) throw new GeneralSecurityException();
    }

    private static boolean matchesAudience(JsonObject claims, String expected) {
        String authorizedParty = field(claims, "azp");
        if (!authorizedParty.isEmpty() && !expected.equals(authorizedParty)) return false;
        JsonElement audience = claims.get("aud");
        if (audience == null) return false;
        if (audience.isJsonPrimitive()) return expected.equals(audience.getAsString());
        var values = audience.getAsJsonArray();
        if (values.size() > 1 && !expected.equals(authorizedParty)) return false;
        for (JsonElement value : values) if (expected.equals(value.getAsString())) return true;
        return false;
    }

    static String field(JsonObject object, String name) {
        JsonElement field = object.get(name);
        return field != null && field.isJsonPrimitive() && field.getAsJsonPrimitive().isString() ? field.getAsString() : "";
    }
}
