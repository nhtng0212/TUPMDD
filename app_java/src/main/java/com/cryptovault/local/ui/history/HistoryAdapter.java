package com.cryptovault.local.ui.history;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.cryptovault.local.FileManager;
import com.cryptovault.local.R;
import com.cryptovault.local.db.HistoryEntity;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class HistoryAdapter extends RecyclerView.Adapter<HistoryAdapter.ViewHolder> {
    private final List<HistoryEntity> list;
    private final SimpleDateFormat sdf = new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault());

    public HistoryAdapter(List<HistoryEntity> list) {
        this.list = list;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_history, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        HistoryEntity item = list.get(position);
        holder.tvOperation.setText(item.operationName);
        holder.tvFileNameInfo.setText(item.fileName + " (" + FileManager.formatFileSize(item.fileSizeBytes) + ")");
        holder.tvTimeMs.setText(String.format(Locale.US, "%.1f MB/s", item.throughputMBps));
        holder.tvDate.setText(sdf.format(new Date(item.timestamp)));

        if (holder.tvBreakdownInfo != null) {
            holder.tvBreakdownInfo.setText(String.format(
                    Locale.US,
                    "Algo: %dms | I/O: %dms | Tổng: %dms | RAM: +%.1fMB",
                    item.cryptoTimeMs,
                    item.readTimeMs + item.writeTimeMs,
                    item.processingTimeMs,
                    item.memoryDeltaMB
            ));
        }
    }

    @Override
    public int getItemCount() {
        return list == null ? 0 : list.size();
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        TextView tvOperation, tvFileNameInfo, tvTimeMs, tvDate, tvBreakdownInfo;

        public ViewHolder(@NonNull View itemView) {
            super(itemView);
            tvOperation = itemView.findViewById(R.id.tvOperation);
            tvFileNameInfo = itemView.findViewById(R.id.tvFileNameInfo);
            tvTimeMs = itemView.findViewById(R.id.tvTimeMs);
            tvDate = itemView.findViewById(R.id.tvDate);
            tvBreakdownInfo = itemView.findViewById(R.id.tvBreakdownInfo);
        }
    }
}
