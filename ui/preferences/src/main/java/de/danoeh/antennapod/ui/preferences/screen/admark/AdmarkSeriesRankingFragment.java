package de.danoeh.antennapod.ui.preferences.screen.admark;

import android.os.Bundle;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;
import androidx.preference.SwitchPreferenceCompat;

import de.danoeh.antennapod.net.admark.AdmarkIntegration;
import de.danoeh.antennapod.net.admark.AdmarkSeriesRow;
import de.danoeh.antennapod.storage.preferences.AdmarkPreferences;
import de.danoeh.antennapod.ui.preferences.R;
import de.danoeh.antennapod.ui.preferences.screen.AnimatedPreferenceFragment;

import java.util.List;

/** All subscribed podcasts ranked by ad share, with the AdMark toggle inline. */
public class AdmarkSeriesRankingFragment extends AnimatedPreferenceFragment {
    private boolean loaded;

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(requireContext());
        setPreferenceScreen(screen);
        Preference legend = new Preference(requireContext());
        legend.setPersistent(false);
        legend.setSelectable(false);
        legend.setSummary(getString(R.string.admark_series_ranking_legend,
                AdmarkSeriesStatsFormatter.MIN_EPISODES));
        screen.addPreference(legend);
        Preference loading = new Preference(requireContext());
        loading.setKey("loading");
        loading.setPersistent(false);
        loading.setSelectable(false);
        loading.setTitle(R.string.admark_series_stats_loading);
        screen.addPreference(loading);
    }

    @Override
    public void onStart() {
        super.onStart();
        ((AppCompatActivity) requireActivity()).getSupportActionBar()
                .setTitle(R.string.admark_series_ranking_title);
        AdmarkIntegration.loadSeriesRanking(loaded, this::showRows);
    }

    private void showRows(List<AdmarkSeriesRow> rows, boolean statsUnavailable) {
        if (!isAdded()) {
            return;
        }
        loaded = true;
        PreferenceScreen screen = getPreferenceScreen();
        Preference loading = screen.findPreference("loading");
        if (loading != null) {
            screen.removePreference(loading);
        }
        PreferenceCategory old = screen.findPreference("rows");
        if (old != null) {
            screen.removePreference(old);
        }
        PreferenceCategory category = new PreferenceCategory(requireContext());
        category.setKey("rows");
        category.setPersistent(false);
        screen.addPreference(category);
        if (statsUnavailable) {
            Toast.makeText(requireContext(), R.string.admark_series_ranking_unavailable, Toast.LENGTH_LONG).show();
        }
        if (rows.isEmpty()) {
            Preference empty = new Preference(requireContext());
            empty.setPersistent(false);
            empty.setSelectable(false);
            empty.setTitle(R.string.admark_series_ranking_empty);
            category.addPreference(empty);
            return;
        }
        for (AdmarkSeriesRow row : rows) {
            SwitchPreferenceCompat toggle = new SwitchPreferenceCompat(requireContext());
            toggle.setPersistent(false);
            toggle.setIconSpaceReserved(false);
            toggle.setTitle(row.getFeed().getTitle());
            toggle.setSummary(AdmarkSeriesStatsFormatter.full(requireContext(), row.getStats()));
            toggle.setChecked(AdmarkPreferences.isFeedIncluded(row.getFeed().getId()));
            toggle.setOnPreferenceChangeListener((preference, newValue) -> {
                AdmarkIntegration.setFeedIncluded(row.getFeed(), Boolean.TRUE.equals(newValue));
                return true;
            });
            category.addPreference(toggle);
        }
    }
}
