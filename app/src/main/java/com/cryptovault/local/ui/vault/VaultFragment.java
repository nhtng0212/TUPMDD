package com.cryptovault.local.ui.vault;

import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.content.FileProvider;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.cryptovault.local.FileManager;
import com.cryptovault.local.R;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class VaultFragment extends Fragment {

    private RecyclerView rvVault;
    private TextView tvEmptyVault, tvVaultCount, tvVaultTotalSize;
    private VaultAdapter adapter;
    private final List<File> fileList = new ArrayList<>();

    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        View root = inflater.inflate(R.layout.fragment_vault, container, false);

        rvVault = root.findViewById(R.id.rvVault);
        tvEmptyVault = root.findViewById(R.id.tvEmptyVault);
        tvVaultCount = root.findViewById(R.id.tvVaultCount);
        tvVaultTotalSize = root.findViewById(R.id.tvVaultTotalSize);

        rvVault.setLayoutManager(new LinearLayoutManager(getContext()));
        adapter = new VaultAdapter(fileList, new VaultAdapter.OnFileClickListener() {
            @Override
            public void onDelete(File file) {
                new AlertDialog.Builder(requireContext())
                        .setTitle("Xác nhận xóa")
                        .setMessage("Bạn có chắc muốn xóa vĩnh viễn file \"" + file.getName() + "\" khỏi Két sắt?")
                        .setPositiveButton("Xóa", (dialog, which) -> {
                            if (file.delete()) {
                                Toast.makeText(getContext(), "Đã xóa file khỏi Két sắt!", Toast.LENGTH_SHORT).show();
                                loadFiles();
                            } else {
                                Toast.makeText(getContext(), "Xóa thất bại!", Toast.LENGTH_SHORT).show();
                            }
                        })
                        .setNegativeButton("Hủy", null)
                        .show();
            }

            @Override
            public void onShare(File file) {
                Uri fileUri = FileProvider.getUriForFile(requireContext(), requireContext().getPackageName() + ".fileprovider", file);
                Intent intent = new Intent(Intent.ACTION_SEND);
                intent.setType("*/*");
                intent.putExtra(Intent.EXTRA_STREAM, fileUri);
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(intent, "Chia sẻ hoặc xuất file"));
            }

            @Override
            public void onInfo(File file) {
                SimpleDateFormat sdf = new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault());
                boolean isEncrypted = file.getName().endsWith(".vault");
                String status = isEncrypted ? "Đã mã hóa bảo mật (.vault)" : "Đã giải mã (File gốc)";
                String info = "Tên file: " + file.getName() + "\n\n"
                        + "Trạng thái: " + status + "\n\n"
                        + "Kích thước: " + FileManager.formatFileSize(file.length()) + " (" + file.length() + " bytes)\n\n"
                        + "Cập nhật: " + sdf.format(new Date(file.lastModified())) + "\n\n"
                        + "Vùng nhớ: " + file.getAbsolutePath();

                new AlertDialog.Builder(getContext())
                        .setTitle("Chi tiết File trong Két sắt")
                        .setMessage(info)
                        .setPositiveButton("Đóng", null)
                        .setNeutralButton("Chia sẻ / Xuất", (d, w) -> onShare(file))
                        .show();
            }
        });
        rvVault.setAdapter(adapter);

        loadFiles();

        return root;
    }

    private void loadFiles() {
        fileList.clear();
        File outputDir = new File(requireContext().getFilesDir(), "CryptoVault");
        long totalBytes = 0;
        if (outputDir.exists()) {
            File[] files = outputDir.listFiles();
            if (files != null) {
                Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
                for (File f : files) {
                    fileList.add(f);
                    totalBytes += f.length();
                }
            }
        }

        if (tvVaultCount != null) {
            tvVaultCount.setText("Tổng số file: " + fileList.size());
        }
        if (tvVaultTotalSize != null) {
            tvVaultTotalSize.setText("Tổng dung lượng: " + FileManager.formatFileSize(totalBytes));
        }

        if (fileList.isEmpty()) {
            tvEmptyVault.setVisibility(View.VISIBLE);
            rvVault.setVisibility(View.GONE);
        } else {
            tvEmptyVault.setVisibility(View.GONE);
            rvVault.setVisibility(View.VISIBLE);
        }
        adapter.notifyDataSetChanged();
    }
}
