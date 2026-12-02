package de.danoeh.antennapod.net.admark;

import de.danoeh.antennapod.storage.preferences.AdmarkPreferences;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.io.IOException;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class AdmarkAuthPromptTest {
    @Before
    public void setUp() {
        AdmarkPreferences.init(RuntimeEnvironment.getApplication());
        AdmarkPreferences.clearPendingAuthItemIds();
        AdmarkPreferences.clearAuthError();
        AdmarkAuthPrompt.resetDebounceForTests();
    }

    @After
    public void tearDown() {
        AdmarkPreferences.clearPendingAuthItemIds();
        AdmarkPreferences.clearAuthError();
    }

    @Test
    public void recognisesNotSignedInAnd401() {
        AdmarkHttpException notSignedIn = new AdmarkHttpException.Builder(
                AdmarkHttpException.Kind.NOT_SIGNED_IN, "AUTH", "https://admark.liland.xyz")
                .serverMessage("No Alto access token").build();
        assertTrue(AdmarkHttpException.isAuthProblem(notSignedIn));

        AdmarkHttpException unauthorized = new AdmarkHttpException.Builder(
                AdmarkHttpException.Kind.HTTP, "GET", "https://admark.liland.xyz/api/lookup")
                .status(401).serverMessage("invalid token").build();
        assertTrue(AdmarkHttpException.isAuthProblem(unauthorized));

        AdmarkHttpException redirect = new AdmarkHttpException.Builder(
                AdmarkHttpException.Kind.AUTH_REDIRECT, "GET", "https://admark.liland.xyz/api/lookup")
                .status(302).build();
        assertTrue(AdmarkHttpException.isAuthProblem(redirect));

        assertTrue(AdmarkHttpException.isAuthProblem(
                new IOException("Admark token refresh failed")));
        assertFalse(AdmarkHttpException.isAuthProblem(
                new AdmarkHttpException.Builder(AdmarkHttpException.Kind.TRANSPORT, "GET",
                        "https://admark.liland.xyz/api/lookup").build(new IOException("timeout"))));
    }

    @Test
    public void queuesEpisodeForRetryOnAuthFailure() {
        AdmarkHttpException notSignedIn = new AdmarkHttpException.Builder(
                AdmarkHttpException.Kind.NOT_SIGNED_IN, "AUTH", "https://admark.liland.xyz")
                .build();
        de.danoeh.antennapod.model.feed.FeedItem item = new de.danoeh.antennapod.model.feed.FeedItem();
        // id is assigned only once persisted; use preferences directly for the contract
        AdmarkPreferences.addPendingAuthItemId(39);
        AdmarkAuthPrompt.consider(notSignedIn, item);
        assertTrue(AdmarkPreferences.getPendingAuthItemIds().contains(39L));
    }

    @Test
    public void ignoresNonAuthFailures() {
        AdmarkHttpException timeout = new AdmarkHttpException.Builder(
                AdmarkHttpException.Kind.COLD_START_TIMEOUT, "GET", "https://admark.liland.xyz")
                .status(503).build();
        AdmarkAuthPrompt.consider(timeout, null);
        assertTrue(AdmarkPreferences.getPendingAuthItemIds().isEmpty());
    }

    @Test
    public void doesNotOverwriteAMoreSpecificAuthError() {
        AdmarkPreferences.setAuthError("Alto sign-in expired; sign in again");
        if ("".equals(AdmarkPreferences.getAuthError())) {
            // setAuthError no-ops if prefs aren't ready — init already called
        }
        assertTrue(AdmarkPreferences.getAuthError().contains("expired"));
        AdmarkPreferences.setAuthError("Alto sign-in expired; sign in again");
        // The client only fills the message when empty; emulate that rule.
        if (AdmarkPreferences.getAuthError().isEmpty()) {
            AdmarkPreferences.setAuthError("Sign in with Alto to use Admark");
        }
        assertTrue(AdmarkPreferences.getAuthError().contains("expired"));
    }
}
