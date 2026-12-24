package de.danoeh.antennapod.ui.statistics.admark;

import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.request.RequestOptions;

import de.danoeh.antennapod.net.admark.AdmarkIntegration;
import de.danoeh.antennapod.net.admark.AdmarkSeriesRow;
import de.danoeh.antennapod.net.admark.AdmarkSeriesStats;
import de.danoeh.antennapod.net.admark.AdmarkSkipStats;
import de.danoeh.antennapod.storage.preferences.AdmarkPreferences;
import de.danoeh.antennapod.ui.preferences.screen.admark.AdmarkSeriesStatsFormatter;
import de.danoeh.antennapod.ui.statistics.R;

import java.util.ArrayList;
import java.util.List;

public class AdmarkStatisticsFragment extends Fragment {
    private ProgressBar progressBar;
    private RecyclerView list;
    private TextView emptyLabel;
    private Adapter adapter;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View root = inflater.inflate(R.layout.admark_statistics_fragment, container, false);
        progressBar = root.findViewById(R.id.progressBar);
        list = root.findViewById(R.id.statistics_list);
        emptyLabel = root.findViewById(R.id.emptyLabel);
        adapter = new Adapter();
        list.setLayoutManager(new LinearLayoutManager(getContext()));
        list.setAdapter(adapter);
        setHasOptionsMenu(true);
        return root;
    }

    @Override
    public void onStart() {
        super.onStart();
        refresh();
    }

    @Override
    public void onPrepareOptionsMenu(@NonNull Menu menu) {
        super.onPrepareOptionsMenu(menu);
        menu.findItem(R.id.statistics_reset).setVisible(false);
        menu.findItem(R.id.statistics_filter).setVisible(false);
    }

    private void refresh() {
        if (!AdmarkPreferences.isEnabled()) {
            progressBar.setVisibility(View.GONE);
            list.setVisibility(View.GONE);
            emptyLabel.setVisibility(View.VISIBLE);
            emptyLabel.setText(R.string.admark_statistics_disabled);
            return;
        }
        progressBar.setVisibility(View.VISIBLE);
        list.setVisibility(View.GONE);
        emptyLabel.setVisibility(View.GONE);
        AdmarkSkipStats skipStats = AdmarkIntegration.getSkipStats();
        AdmarkIntegration.loadSeriesRanking(false, (rows, statsUnavailable) -> {
            if (!isAdded()) {
                return;
            }
            progressBar.setVisibility(View.GONE);
            if (statsUnavailable && rows.isEmpty()) {
                emptyLabel.setVisibility(View.VISIBLE);
                emptyLabel.setText(R.string.admark_series_ranking_unavailable);
                list.setVisibility(View.GONE);
                return;
            }
            emptyLabel.setVisibility(View.GONE);
            list.setVisibility(View.VISIBLE);
            adapter.setData(skipStats, rows);
        });
    }

    private static final class Adapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private static final int TYPE_HEADER = 0;
        private static final int TYPE_ROW = 1;

        private AdmarkSkipStats skipStats;
        private final List<AdmarkSeriesRow> rows = new ArrayList<>();

        void setData(@Nullable AdmarkSkipStats skipStats, @NonNull List<AdmarkSeriesRow> rows) {
            this.skipStats = skipStats;
            this.rows.clear();
            this.rows.addAll(rows);
            notifyDataSetChanged();
        }

        @Override
        public int getItemViewType(int position) {
            return position == 0 ? TYPE_HEADER : TYPE_ROW;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LayoutInflater inflater = LayoutInflater.from(parent.getContext());
            if (viewType == TYPE_HEADER) {
                return new HeaderHolder(inflater.inflate(R.layout.admark_statistics_header, parent, false));
            }
            return new RowHolder(inflater.inflate(R.layout.statistics_listitem, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            if (holder instanceof HeaderHolder) {
                ((HeaderHolder) holder).bind(skipStats);
                return;
            }
            AdmarkSeriesRow row = rows.get(position - 1);
            ((RowHolder) holder).bind(row);
        }

        @Override
        public int getItemCount() {
            return 1 + rows.size();
        }
    }

    private static final class HeaderHolder extends RecyclerView.ViewHolder {
        private final TextView skipTotals;

        HeaderHolder(@NonNull View itemView) {
            super(itemView);
            skipTotals = itemView.findViewById(R.id.skipTotals);
        }

        void bind(@Nullable AdmarkSkipStats stats) {
            if (stats == null || stats.getCount() == 0) {
                skipTotals.setText(R.string.pref_admark_stats_none);
            } else {
                skipTotals.setText(itemView.getContext().getString(R.string.pref_admark_stats_value,
                        stats.getCount(), AdmarkSkipStats.formatSavedTime(stats.getSavedMs())));
            }
        }
    }

    private static final class RowHolder extends RecyclerView.ViewHolder {
        private final ImageView cover;
        private final TextView title;
        private final TextView chip;
        private final TextView value;

        RowHolder(@NonNull View itemView) {
            super(itemView);
            cover = itemView.findViewById(R.id.imgvCover);
            title = itemView.findViewById(R.id.txtvTitle);
            chip = itemView.findViewById(R.id.chip);
            value = itemView.findViewById(R.id.txtvValue);
        }

        void bind(@NonNull AdmarkSeriesRow row) {
            title.setText(row.getFeed().getTitle());
            AdmarkSeriesStats stats = row.getStats();
            int color = AdmarkSeriesStatsFormatter.color(stats.getTier());
            chip.setTextColor(color);
            if (stats.hasData()) {
                value.setText(itemView.getContext().getString(R.string.admark_statistics_series_value,
                        AdmarkSeriesStats.formatPercent(stats.getAdPercent()),
                        itemView.getContext().getString(
                                AdmarkSeriesStatsFormatter.tierLabel(stats.getTier()))));
            } else {
                value.setText(R.string.admark_series_tier_grey);
            }
            float density = itemView.getResources().getDisplayMetrics().density;
            GradientDrawable placeholder = new GradientDrawable();
            placeholder.setColor(Color.GRAY);
            placeholder.setCornerRadius(4 * density);
            Glide.with(itemView)
                    .load(row.getFeed().getImageUrl())
                    .apply(new RequestOptions().placeholder(placeholder).error(placeholder).centerCrop())
                    .into(cover);
        }
    }
}
