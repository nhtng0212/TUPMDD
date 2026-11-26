package com.cryptovault.local.ui.vault;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.cryptovault.local.FileManager;
import com.cryptovault.local.R;

import java.io.File;
import java.util.List;

public class VaultAdapter extends RecyclerView.Adapter<VaultAdapter.ViewHolder> {
    private final List<File> list;
    private final OnFileClickListener listener;

    public interface OnFileClickListener {
        void onDelete(File file);
        void onShare(File file);
        void onInfo(File file);
    }

    public VaultAdapter(List<File> list, OnFileClickListener listener) {
        this.list = list;
        this.listener = listener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_vault_file, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        File file = list.get(position);
        boolean isEncrypted = file.getName().endsWith(".vault");

        holder.tvFileName.setText(file.getName());
        holder.tvFileSize.setText("• " + FileManager.formatFileSize(file.length()));

        if (isEncrypted) {
            holder.tvFileStatusBadge.setText("ENCRYPTED (.VAULT)");
            holder.tvFileStatusBadge.setTextColor(ContextCompat.getColor(holder.itemView.getContext(), R.color.vault_accent));
            holder.ivFileIcon.setImageResource(android.R.drawable.ic_lock_lock);
            holder.ivFileIcon.setColorFilter(ContextCompat.getColor(holder.itemView.getContext(), R.color.vault_accent));
        } else {
            holder.tvFileStatusBadge.setText("DECRYPTED FILE");
            holder.tvFileStatusBadge.setTextColor(ContextCompat.getColor(holder.itemView.getContext(), R.color.vault_cyan));
            holder.ivFileIcon.setImageResource(android.R.drawable.ic_menu_view);
            holder.ivFileIcon.setColorFilter(ContextCompat.getColor(holder.itemView.getContext(), R.color.vault_cyan));
        }

        holder.btnDeleteFile.setOnClickListener(v -> {
            if (listener != null) listener.onDelete(file);
        });

        holder.btnShareFile.setOnClickListener(v -> {
            if (listener != null) listener.onShare(file);
        });

        holder.itemView.setOnClickListener(v -> {
            if (listener != null) listener.onInfo(file);
        });
    }

    @Override
    public int getItemCount() {
        return list == null ? 0 : list.size();
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        ImageView ivFileIcon;
        TextView tvFileName, tvFileSize, tvFileStatusBadge;
        ImageButton btnDeleteFile, btnShareFile;

        public ViewHolder(@NonNull View itemView) {
            super(itemView);
            ivFileIcon = itemView.findViewById(R.id.ivFileIcon);
            tvFileName = itemView.findViewById(R.id.tvFileName);
            tvFileSize = itemView.findViewById(R.id.tvFileSize);
            tvFileStatusBadge = itemView.findViewById(R.id.tvFileStatusBadge);
            btnDeleteFile = itemView.findViewById(R.id.btnDeleteFile);
            btnShareFile = itemView.findViewById(R.id.btnShareFile);
        }
    }
}
