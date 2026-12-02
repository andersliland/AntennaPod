package de.danoeh.antennapod.ui.preferences.screen;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;
import de.danoeh.antennapod.net.admark.AdmarkAuth;
import de.danoeh.antennapod.storage.preferences.AdmarkPreferences;
import de.danoeh.antennapod.ui.preferences.R;
import net.openid.appauth.AuthorizationRequest;
import net.openid.appauth.AuthorizationService;
import net.openid.appauth.AuthorizationServiceConfiguration;
import net.openid.appauth.ResponseTypeValues;

/**
 * Trampoline that starts the "Sign in with Alto" AppAuth flow and finishes.
 * Opened from Settings, the episode error dialog, a foreground prompt, or
 * the sign-in notification.
 */
public class AdmarkSignInActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AdmarkPreferences.init(getApplicationContext());
        boolean enableAfter = getIntent().getBooleanExtra(AdmarkAuth.EXTRA_ENABLE_AFTER_SIGN_IN, false);
        AuthorizationServiceConfiguration.fetchFromIssuer(Uri.parse(AdmarkAuth.ISSUER),
                (configuration, error) -> {
                    if (isFinishing()) {
                        return;
                    }
                    if (configuration == null || error != null) {
                        Toast.makeText(this, R.string.pref_admark_sign_in_failed, Toast.LENGTH_LONG).show();
                        finish();
                        return;
                    }
                    AuthorizationRequest request = new AuthorizationRequest.Builder(configuration,
                            AdmarkAuth.CLIENT_ID, ResponseTypeValues.CODE, AdmarkAuth.REDIRECT_URI)
                            .setScopes("openid", "email", "profile", "offline_access")
                            .build();
                    Intent callback = new Intent(this, AdmarkAuthCallbackActivity.class);
                    callback.putExtra(AdmarkAuthCallbackActivity.EXTRA_ENABLE_AFTER_SIGN_IN, enableAfter);
                    PendingIntent pending = PendingIntent.getActivity(this, 0, callback,
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
                    AuthorizationService service = new AuthorizationService(this);
                    service.performAuthorizationRequest(request, pending);
                    service.dispose();
                    finish();
                });
    }
}
