package de.danoeh.antennapod.ui.preferences.screen.whatsnew;

import android.app.ActivityManager;
import android.app.Dialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.text.util.Linkify;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentActivity;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import de.danoeh.antennapod.ui.common.IntentUtils;
import de.danoeh.antennapod.ui.preferences.R;

import java.util.ArrayList;
import java.util.List;

public class WhatsNewDialogFragment extends DialogFragment {
    public static final String TAG = "WhatsNewDialog";
    private static final String ARG_HISTORY = "history";
    private List<String> shownIds = new ArrayList<>();
    private boolean historyMode;

    public static void showIfNeeded(FragmentActivity activity) {
        if (ActivityManager.isRunningInTestHarness()
                || new WhatsNewSeenStore(activity).isSuppressed()
                || activity.getSupportFragmentManager().findFragmentByTag(TAG) != null) {
            return;
        }
        List<WhatsNewEntry> unseen = WhatsNewCatalog.unseen(
                WhatsNewCatalog.load(activity), new WhatsNewSeenStore(activity).getSeenIds());
        if (unseen.isEmpty()) {
            return;
        }
        newInstance(false).show(activity.getSupportFragmentManager(), TAG);
    }

    public static void showHistory(FragmentActivity activity) {
        WhatsNewDialogFragment existing =
                (WhatsNewDialogFragment) activity.getSupportFragmentManager().findFragmentByTag(TAG);
        if (existing != null) {
            existing.dismiss();
        }
        newInstance(true).show(activity.getSupportFragmentManager(), TAG);
    }

    private static WhatsNewDialogFragment newInstance(boolean history) {
        WhatsNewDialogFragment fragment = new WhatsNewDialogFragment();
        Bundle arguments = new Bundle();
        arguments.putBoolean(ARG_HISTORY, history);
        fragment.setArguments(arguments);
        return fragment;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        historyMode = getArguments() != null && getArguments().getBoolean(ARG_HISTORY, false);
        List<WhatsNewEntry> catalog = WhatsNewCatalog.load(requireContext());
        WhatsNewSeenStore store = new WhatsNewSeenStore(requireContext());
        List<WhatsNewEntry> entries = historyMode
                ? catalog
                : WhatsNewCatalog.unseen(catalog, store.getSeenIds());

        View view = getLayoutInflater().inflate(R.layout.whats_new_dialog, null);
        TextView subtitle = view.findViewById(R.id.whats_new_subtitle);
        subtitle.setText(historyMode ? R.string.whats_new_history_subtitle : R.string.whats_new_subtitle);
        LinearLayout container = view.findViewById(R.id.whats_new_entries);
        if (entries.isEmpty()) {
            TextView empty = new TextView(requireContext());
            empty.setText(R.string.whats_new_empty);
            empty.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
            container.addView(empty);
        } else {
            LayoutInflater inflater = getLayoutInflater();
            for (WhatsNewEntry entry : entries) {
                container.addView(bindEntry(inflater, container, entry));
            }
        }

        int scrollMaxHeight = (int) (requireContext().getResources().getDisplayMetrics().heightPixels * 0.55f);
        View scroll = view.findViewById(R.id.whats_new_scroll);
        scroll.post(() -> {
            if (scroll.getHeight() > scrollMaxHeight) {
                scroll.getLayoutParams().height = scrollMaxHeight;
                scroll.requestLayout();
            }
        });

        shownIds = new ArrayList<>();
        for (WhatsNewEntry entry : entries) {
            shownIds.add(entry.id);
        }
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.whats_new_title)
                .setView(view);
        if (historyMode) {
            builder.setPositiveButton(R.string.close_label, (dialog, which) -> dismiss());
        } else {
            builder.setPositiveButton(R.string.whats_new_got_it, (dialog, which) -> dismiss());
        }
        return builder.create();
    }

    @Override
    public void onDismiss(@NonNull DialogInterface dialog) {
        super.onDismiss(dialog);
        if (!historyMode && getContext() != null && !shownIds.isEmpty()) {
            new WhatsNewSeenStore(requireContext()).markSeen(shownIds);
        }
    }

    private View bindEntry(LayoutInflater inflater, LinearLayout container, WhatsNewEntry entry) {
        View row = inflater.inflate(R.layout.whats_new_entry, container, false);
        TextView title = row.findViewById(R.id.whats_new_entry_title);
        TextView description = row.findViewById(R.id.whats_new_entry_description);
        TextView attribution = row.findViewById(R.id.whats_new_entry_attribution);
        TextView urlView = row.findViewById(R.id.whats_new_entry_url);

        title.setText(entry.title);
        if (entry.description == null || entry.description.isEmpty()) {
            description.setVisibility(View.GONE);
        } else {
            description.setText(entry.description);
        }

        String attributionText = "";
        if (entry.mergedAt != null && !entry.mergedAt.isEmpty()) {
            attributionText = WhatsNewDateFormat.formatMergedAt(entry.mergedAt);
        }
        if (entry.author != null && !entry.author.isEmpty()) {
            if (attributionText.isEmpty()) {
                attributionText = entry.author;
            } else {
                attributionText = attributionText + " — " + entry.author;
            }
        }
        if (attributionText.isEmpty()) {
            attribution.setVisibility(View.GONE);
        } else {
            attribution.setText(attributionText);
        }

        if (entry.url == null || entry.url.isEmpty()) {
            urlView.setVisibility(View.GONE);
        } else {
            urlView.setText(entry.url);
            urlView.setAutoLinkMask(Linkify.WEB_URLS);
            urlView.setFocusable(true);
            urlView.setOnClickListener(v -> IntentUtils.openInBrowser(requireContext(), entry.url));
        }
        return row;
    }
}
