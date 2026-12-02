package de.danoeh.antennapod.net.admark;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.text.TextUtils;
import android.util.Log;
import androidx.annotation.Nullable;
import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;
import de.danoeh.antennapod.storage.preferences.AdmarkPreferences;
import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import net.openid.appauth.AuthState;
import net.openid.appauth.AuthorizationException;
import net.openid.appauth.AuthorizationService;
import org.json.JSONException;

public final class AdmarkAuth {
    public static final String ISSUER = "https://auth.liland.xyz/application/o/admark-antennapod/";
    public static final String CLIENT_ID = "admark-antennapod";
    public static final Uri REDIRECT_URI = Uri.parse("antennapod-admark://auth/callback");
    /** Same-app intent that opens the "Sign in with Alto" flow. */
    public static final String ACTION_SIGN_IN = "de.danoeh.antennapod.action.ADMARK_SIGN_IN";
    public static final String EXTRA_ENABLE_AFTER_SIGN_IN = "enableAfterSignIn";
    private static final String TAG = "AdmarkAuth";
    private static final String STATE_KEY = "auth_state";
    private static final Object TOKEN_REFRESH_LOCK = new Object();
    // Constructed only with the application context in authService().
    @SuppressLint("StaticFieldLeak")
    private static AuthorizationService authService;

    private AdmarkAuth() {
    }

    private static SharedPreferences preferences(Context context) throws IOException {
        try {
            MasterKey key = new MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build();
            return EncryptedSharedPreferences.create(context, "admark_oauth", key,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM);
        } catch (Exception exception) {
            throw new IOException("Unable to open Admark credentials", exception);
        }
    }

    public static synchronized AuthState load(Context context) throws IOException {
        String json = preferences(context).getString(STATE_KEY, null);
        if (json == null) {
            return new AuthState();
        }
        try {
            return AuthState.jsonDeserialize(json);
        } catch (JSONException exception) {
            throw new IOException("Invalid Admark credentials", exception);
        }
    }

    public static synchronized void save(Context context, AuthState state) throws IOException {
        if (!preferences(context).edit().putString(STATE_KEY, state.jsonSerializeString()).commit()) {
            throw new IOException("Unable to save Admark credentials");
        }
    }

    private static synchronized void saveIfCurrent(Context context, String previousRefreshToken,
                                                    AuthState state) throws IOException {
        if (!Objects.equals(load(context).getRefreshToken(), previousRefreshToken)) {
            throw new IOException("Admark credentials changed during refresh");
        }
        save(context, state);
    }

    public static synchronized void signOut(Context context) throws IOException {
        if (!preferences(context).edit().remove(STATE_KEY).commit()) {
            throw new IOException("Unable to clear Admark credentials");
        }
    }

    public static boolean isSignedIn(Context context) {
        try {
            return isSignedIn(load(context));
        } catch (IOException exception) {
            return false;
        }
    }

    /** Email (or name) of the signed-in account, parsed from the id token. */
    @Nullable
    public static String signedInAccount(Context context) {
        try {
            String idToken = load(context).getIdToken();
            return AdmarkIdToken.displayName(idToken);
        } catch (IOException exception) {
            return null;
        }
    }

    static boolean isSignedIn(AuthState state) {
        return state.isAuthorized() && state.getRefreshToken() != null;
    }

    /**
     * Intent that starts the "Sign in with Alto" activity, or null if none is
     * registered in this build.
     */
    @SuppressLint("QueryPermissionsNeeded")
    @Nullable
    public static Intent signInIntent(Context context, boolean enableAfterSignIn) {
        if (context == null) {
            return null;
        }
        Intent intent = new Intent(ACTION_SIGN_IN);
        intent.setPackage(context.getPackageName());
        intent.putExtra(EXTRA_ENABLE_AFTER_SIGN_IN, enableAfterSignIn);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (intent.resolveActivity(context.getPackageManager()) == null) {
            Log.w(TAG, "No activity handles " + ACTION_SIGN_IN);
            return null;
        }
        return intent;
    }

    /** Launch the "Sign in with Alto" flow. */
    public static void launchSignIn(Context context, boolean enableAfterSignIn) {
        Intent intent = signInIntent(context, enableAfterSignIn);
        if (intent != null) {
            context.startActivity(intent);
        }
    }

    @Nullable
    public static String freshAccessToken() throws IOException {
        synchronized (TOKEN_REFRESH_LOCK) {
            return refreshAccessToken();
        }
    }

    /** Force a token refresh even if AppAuth still considers the access token fresh. */
    @Nullable
    public static String forceRefreshAccessToken() throws IOException {
        synchronized (TOKEN_REFRESH_LOCK) {
            Context context = AdmarkPreferences.getContext();
            if (context == null) {
                throw new IOException("Admark preferences are not initialized");
            }
            AuthState state = load(context);
            state.setNeedsTokenRefresh(true);
            save(context, state);
            return refreshAccessToken();
        }
    }

    @Nullable
    private static String refreshAccessToken() throws IOException {
        Context context = AdmarkPreferences.getContext();
        if (context == null) {
            throw new IOException("Admark preferences are not initialized");
        }
        AuthState state = load(context);
        if (state.getRefreshToken() == null) {
            if (TextUtils.isEmpty(AdmarkPreferences.getAuthError())) {
                AdmarkPreferences.setAuthError("Sign in with Alto to use Admark");
            }
            return null;
        }
        String previousRefreshToken = state.getRefreshToken();
        AuthorizationService service = authService(context);
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> token = new AtomicReference<>();
        AtomicReference<Exception> error = new AtomicReference<>();
        state.performActionWithFreshTokens(service, (accessToken, idToken, exception) -> {
            token.set(accessToken);
            error.set(exception);
            try {
                if (accessToken != null) {
                    AdmarkPreferences.clearAuthError();
                }
                saveIfCurrent(context, previousRefreshToken, state);
            } catch (IOException saveError) {
                error.set(saveError);
            }
            if (exception instanceof AuthorizationException
                    && isRefreshTokenRejected(exception)) {
                // The refresh token was revoked or expired: sign out so the UI
                // offers a fresh sign-in instead of failing on every request.
                try {
                    signOut(context);
                    AdmarkPreferences.setAuthError("Alto sign-in expired; sign in again");
                } catch (IOException ignored) {
                    // best effort; load() failures surface on the next request
                }
            } else if (exception != null) {
                AdmarkPreferences.setAuthError("Alto token refresh failed");
            }
            latch.countDown();
        });
        try {
            if (!latch.await(30, TimeUnit.SECONDS)) {
                throw new IOException("Admark token refresh timed out");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("Admark token refresh interrupted", exception);
        }
        if (error.get() != null) {
            throw new IOException("Admark token refresh failed", error.get());
        }
        return token.get();
    }

    private static boolean isRefreshTokenRejected(AuthorizationException exception) {
        if (!TextUtils.isEmpty(exception.error)) {
            return "invalid_grant".equals(exception.error)
                    || "unauthorized_client".equals(exception.error);
        }
        return exception.code == AuthorizationException.TokenRequestErrors.INVALID_GRANT.code;
    }

    private static AuthorizationService authService(Context context) {
        synchronized (AdmarkAuth.class) {
            if (authService == null) {
                authService = new AuthorizationService(context.getApplicationContext());
            }
            return authService;
        }
    }
}
