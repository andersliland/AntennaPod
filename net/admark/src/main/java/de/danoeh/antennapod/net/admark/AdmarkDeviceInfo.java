package de.danoeh.antennapod.net.admark;

import android.content.Context;
import android.os.Build;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Base64;

import androidx.annotation.Nullable;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

import de.danoeh.antennapod.storage.preferences.AdmarkPreferences;
import net.openid.appauth.AuthState;
import net.openid.appauth.AuthorizationResponse;
import okhttp3.HttpUrl;
import okhttp3.Interceptor;
import okhttp3.Request;

/** Device details sent only to AdMark, shown under connected devices in its settings. */
final class AdmarkDeviceInfo {
    static final String HEADER = "X-Admark-Device";

    private AdmarkDeviceInfo() {
    }

    static Interceptor interceptor(HttpUrl original) {
        return chain -> {
            Request request = chain.request();
            Request.Builder builder = request.newBuilder().removeHeader(HEADER);
            HttpUrl url = request.url();
            if (url.host().equals(original.host()) && url.scheme().equals(original.scheme())
                    && url.port() == original.port()) {
                String value = header();
                if (value != null) {
                    builder.header(HEADER, value);
                }
            }
            return chain.proceed(builder.build());
        };
    }

    @Nullable
    static String header() {
        try {
            Context context = AdmarkPreferences.getContext();
            if (context == null) {
                return null;
            }
            AuthState state = AdmarkAuth.load(context);
            String grant = grant(state);
            if (grant == null) {
                return null;
            }
            String version = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0).versionName;
            String friendly = null;
            try {
                friendly = Settings.Global.getString(context.getContentResolver(), "device_name");
            } catch (RuntimeException ignored) {
                // Some devices restrict access to this setting.
            }
            JSONObject data = new JSONObject();
            data.put("grant", grant);
            put(data, "manufacturer", Build.MANUFACTURER);
            put(data, "model", Build.MODEL);
            put(data, "androidVersion", Build.VERSION.RELEASE);
            put(data, "appVersion", version);
            put(data, "friendlyName", friendly);
            return Base64.encodeToString(data.toString().getBytes(StandardCharsets.UTF_8),
                    Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        } catch (Exception ignored) {
            // Device metadata must never prevent the actual request.
            return null;
        }
    }

    @Nullable
    static String grant(AuthState state) throws Exception {
        AuthorizationResponse authorization = state.getLastAuthorizationResponse();
        String nonce = null;
        if (authorization != null) {
            nonce = authorization.request.nonce;
        }
        if (TextUtils.isEmpty(nonce)) {
            nonce = nonceFromToken(state.getIdToken());
        }
        if (TextUtils.isEmpty(nonce)) {
            nonce = nonceFromToken(state.getAccessToken());
        }
        if (TextUtils.isEmpty(nonce)) {
            return null;
        }
        byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(nonce.getBytes(StandardCharsets.UTF_8));
        StringBuilder out = new StringBuilder();
        for (byte b : digest) {
            out.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        }
        return out.toString();
    }

    @Nullable
    private static String nonceFromToken(@Nullable String token) {
        if (token == null) {
            return null;
        }
        try {
            String[] parts = token.split("\\.");
            if (parts.length < 2) {
                return null;
            }
            byte[] payload = Base64.decode(parts[1], Base64.URL_SAFE | Base64.NO_WRAP);
            String nonce = new JSONObject(new String(payload, StandardCharsets.UTF_8))
                    .optString("nonce", "");
            return nonce.isEmpty() ? null : nonce;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static void put(JSONObject data, String key, @Nullable String value) throws Exception {
        if (value != null) {
            String clean = value.trim();
            if (!clean.isEmpty()) {
                data.put(key, clean.length() > 120 ? clean.substring(0, 120) : clean);
            }
        }
    }
}
