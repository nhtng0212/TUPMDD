package com.cryptovault.local.ui.history;

import android.app.AlertDialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.cryptovault.local.R;
import com.cryptovault.local.db.AppDatabase;
import com.cryptovault.local.db.HistoryEntity;

import java.util.List;
import java.util.Locale;

public class HistoryFragment extends Fragment {

    private RecyclerView rvHistory;
    private TextView tvEmptyHistory, tvHistorySummaryLeft, tvHistorySummaryRight;

    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        View root = inflater.inflate(R.layout.fragment_history, container, false);

        rvHistory = root.findViewById(R.id.rvHistory);
        tvEmptyHistory = root.findViewById(R.id.tvEmptyHistory);
        tvHistorySummaryLeft = root.findViewById(R.id.tvHistorySummaryLeft);
        tvHistorySummaryRight = root.findViewById(R.id.tvHistorySummaryRight);
        ImageButton btnClearHistory = root.findViewById(R.id.btnClearHistory);

        rvHistory.setLayoutManager(new LinearLayoutManager(getContext()));

        if (btnClearHistory != null) {
            btnClearHistory.setOnClickListener(v -> {
                new AlertDialog.Builder(requireContext())
                        .setTitle("Xóa lịch sử Benchmark")
                        .setMessage("Bạn có chắc muốn xóa toàn bộ bản ghi lịch sử đo hiệu năng?")
                        .setPositiveButton("Xóa", (d, w) -> {
                            new Thread(() -> {
                                AppDatabase.getDatabase(requireContext()).historyDao().clearAll();
                                if (isAdded()) {
                                    requireActivity().runOnUiThread(() -> {
                                        Toast.makeText(getContext(), "Đã xóa lịch sử!", Toast.LENGTH_SHORT).show();
                                        loadHistory();
                                    });
                                }
                            }).start();
                        })
                        .setNegativeButton("Hủy", null)
                        .show();
            });
        }

        loadHistory();
        return root;
    }

    private void loadHistory() {
        new Thread(() -> {
            List<HistoryEntity> historyList = AppDatabase.getDatabase(requireContext()).historyDao().getAllHistory();
            double avgThroughput = 0.0;
            if (!historyList.isEmpty()) {
                double sum = 0.0;
                for (HistoryEntity item : historyList) {
                    sum += item.throughputMBps;
                }
                avgThroughput = sum / historyList.size();
            }
            final double finalAvg = avgThroughput;

            if (!isAdded()) return;
            requireActivity().runOnUiThread(() -> {
                if (tvHistorySummaryLeft != null) {
                    tvHistorySummaryLeft.setText("Số lần đo: " + historyList.size());
                }
                if (tvHistorySummaryRight != null) {
                    tvHistorySummaryRight.setText(String.format(Locale.US, "TB tốc độ: %.1f MB/s", finalAvg));
                }

                if (historyList.isEmpty()) {
                    tvEmptyHistory.setVisibility(View.VISIBLE);
                    rvHistory.setVisibility(View.GONE);
                } else {
                    tvEmptyHistory.setVisibility(View.GONE);
                    rvHistory.setVisibility(View.VISIBLE);
                    rvHistory.setAdapter(new HistoryAdapter(historyList));
                }
            });
        }).start();
    }
}
