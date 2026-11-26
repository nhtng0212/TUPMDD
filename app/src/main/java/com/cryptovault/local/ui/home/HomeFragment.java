package com.cryptovault.local.ui.home;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Debug;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.cryptovault.local.FileManager;
import com.cryptovault.local.NativeVault;
import com.cryptovault.local.R;
import com.cryptovault.local.db.AppDatabase;
import com.cryptovault.local.db.HistoryEntity;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.textfield.TextInputEditText;

import java.io.File;
import java.nio.ByteBuffer;
import java.util.Locale;

public class HomeFragment extends Fragment {

    private TextView tvSelectedFile, tvSelectedFileSize;
    private TextView tvSecurityStatus, tvHardwareInfo;
    private TextView tvMetricTime, tvMetricTotalTime, tvMetricThroughput, tvMetricMemory;
    private TextInputEditText etPin;
    private TextView tvBenchmarkResult;
    private LinearProgressIndicator progressIndicator;
    private MaterialButton btnSelectFile, btnEncrypt, btnDecrypt;
    private ImageButton btnClearLog;

    private Uri selectedFileUri = null;
    private String selectedFileName = "";
    private long selectedFileSize = -1;

    private final ActivityResultLauncher<Intent> filePickerLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                    selectedFileUri = result.getData().getData();
                    if (selectedFileUri != null) {
                        selectedFileName = FileManager.getFileName(requireContext(), selectedFileUri);
                        selectedFileSize = FileManager.getFileSize(requireContext(), selectedFileUri);
                        tvSelectedFile.setText(selectedFileName);
                        tvSelectedFileSize.setText("Dung lượng: " + FileManager.formatFileSize(selectedFileSize) + " • Zero-Copy DirectBuffer");
                        logBenchmark(">> Đã nạp URI: " + selectedFileName + " (" + FileManager.formatFileSize(selectedFileSize) + ")");
                    }
                }
            }
    );

    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        View root = inflater.inflate(R.layout.fragment_home, container, false);

        tvSelectedFile = root.findViewById(R.id.tvSelectedFile);
        tvSelectedFileSize = root.findViewById(R.id.tvSelectedFileSize);
        tvSecurityStatus = root.findViewById(R.id.tvSecurityStatus);
        tvHardwareInfo = root.findViewById(R.id.tvHardwareInfo);
        tvMetricTime = root.findViewById(R.id.tvMetricTime);
        tvMetricTotalTime = root.findViewById(R.id.tvMetricTotalTime);
        tvMetricThroughput = root.findViewById(R.id.tvMetricThroughput);
        tvMetricMemory = root.findViewById(R.id.tvMetricMemory);

        etPin = root.findViewById(R.id.etPin);
        tvBenchmarkResult = root.findViewById(R.id.tvBenchmarkResult);
        progressIndicator = root.findViewById(R.id.progressIndicator);
        btnSelectFile = root.findViewById(R.id.btnSelectFile);
        btnEncrypt = root.findViewById(R.id.btnEncrypt);
        btnDecrypt = root.findViewById(R.id.btnDecrypt);
        btnClearLog = root.findViewById(R.id.btnClearLog);

        refreshNativeSecurityStatus();

        btnSelectFile.setOnClickListener(v -> openFilePicker());
        btnClearLog.setOnClickListener(v -> tvBenchmarkResult.setText("Sẵn sàng..."));

        btnEncrypt.setOnClickListener(v -> handleProcess(true));
        btnDecrypt.setOnClickListener(v -> handleProcess(false));

        return root;
    }

    private void refreshNativeSecurityStatus() {
        try {
            boolean isSecure = NativeVault.isEnvironmentSecure();
            int threads = NativeVault.getNativeThreadCount();
            if (isSecure) {
                tvSecurityStatus.setText("PROTECTED • " + threads + " CORES");
                tvSecurityStatus.setTextColor(ContextCompat.getColor(requireContext(), R.color.vault_accent));
            } else {
                tvSecurityStatus.setText("ALERT: HOOK/DEBUG");
                tvSecurityStatus.setTextColor(ContextCompat.getColor(requireContext(), R.color.vault_danger));
            }
            tvHardwareInfo.setText("JNI RegisterNatives • " + threads + " Threads C++17 • Anti-Debug/Frida Active");
        } catch (Throwable t) {
            tvSecurityStatus.setText("NDK ERROR");
        }
    }

    private void openFilePicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        filePickerLauncher.launch(intent);
    }

    private long getUsedJavaHeapBytes() {
        Runtime rt = Runtime.getRuntime();
        return rt.totalMemory() - rt.freeMemory();
    }

    private void handleProcess(boolean isEncrypt) {
        if (selectedFileUri == null) {
            Toast.makeText(getContext(), "Vui lòng chọn file trước!", Toast.LENGTH_SHORT).show();
            return;
        }

        String pin = etPin.getText() != null ? etPin.getText().toString() : "";
        if (pin.isEmpty()) {
            Toast.makeText(getContext(), "Vui lòng nhập mã PIN!", Toast.LENGTH_SHORT).show();
            return;
        }

        setLoadingState(true);
        String modeName = isEncrypt ? "MÃ HÓA" : "GIẢI MÃ";
        int threads = NativeVault.getNativeThreadCount();
        logBenchmark("[" + modeName + " NATIVE C++] Khởi chạy (" + threads + " luồng CPU)...");

        new Thread(() -> {
            try {
                System.gc();
                long heapBefore = getUsedJavaHeapBytes();
                long nativeBefore = Debug.getNativeHeapAllocatedSize();
                long totalStartNs = System.nanoTime();

                // 1. Read I/O (100% Zero-copy qua FileChannel vào DirectByteBuffer)
                long startReadNs = System.nanoTime();
                ByteBuffer byteBuffer = FileManager.readFileToByteBuffer(requireContext(), selectedFileUri);
                int dataSize = byteBuffer.capacity();
                long readMs = Math.max(1, (System.nanoTime() - startReadNs) / 1_000_000);

                // 2. Process (Native C++ Multi-threaded In-Place)
                long startCryptoNs = System.nanoTime();
                boolean success = isEncrypt
                        ? NativeVault.encryptDirect(byteBuffer, dataSize, pin)
                        : NativeVault.decryptDirect(byteBuffer, dataSize, pin);
                long cryptoNs = System.nanoTime() - startCryptoNs;
                long cryptoMs = Math.max(1, cryptoNs / 1_000_000);

                if (!success) {
                    throw new SecurityException("Tầng C++ từ chối thực thi (Phát hiện Debugger/Frida hoặc lỗi Buffer)!");
                }

                // Đo mức tăng Java Heap ngay sau khi xử lý C++
                long heapAfter = getUsedJavaHeapBytes();
                long nativeAfter = Debug.getNativeHeapAllocatedSize();
                double javaHeapDeltaMB = Math.max(0.0, (heapAfter - heapBefore) / (1024.0 * 1024.0));
                double nativeDeltaMB = Math.max(0.0, (nativeAfter - nativeBefore) / (1024.0 * 1024.0));

                // 3. Write I/O (Zero-copy qua FileChannel)
                long startWriteNs = System.nanoTime();
                File outputDir = new File(requireContext().getFilesDir(), "CryptoVault");
                if (!outputDir.exists()) outputDir.mkdirs();

                String outName = FileManager.resolveOutputFileName(selectedFileName, isEncrypt);
                File outputFile = new File(outputDir, outName);

                FileManager.writeByteBufferToFile(byteBuffer, outputFile);
                long writeMs = Math.max(1, (System.nanoTime() - startWriteNs) / 1_000_000);
                long totalMs = Math.max(1, (System.nanoTime() - totalStartNs) / 1_000_000);

                // Tính tốc độ xử lý thuật toán (MB/s) dựa trên nanoTime chính xác
                double sizeMB = dataSize / (1024.0 * 1024.0);
                double seconds = cryptoNs / 1_000_000_000.0;
                double throughputMBps = seconds > 0 ? (sizeMB / seconds) : 0.0;

                // Lưu vào Room Database
                AppDatabase.getDatabase(requireContext())
                        .historyDao()
                        .insertHistory(new HistoryEntity(
                                modeName + " (NATIVE C++)",
                                outputFile.getName(),
                                dataSize,
                                readMs,
                                cryptoMs,
                                writeMs,
                                totalMs,
                                throughputMBps,
                                javaHeapDeltaMB,
                                System.currentTimeMillis()
                        ));

                if (!isAdded()) return;
                requireActivity().runOnUiThread(() -> {
                    tvMetricTime.setText(cryptoMs + " ms");
                    tvMetricTotalTime.setText("Tổng I/O: " + totalMs + " ms");
                    tvMetricThroughput.setText(String.format(Locale.US, "%.1f MB/s", throughputMBps));
                    tvMetricMemory.setText(String.format(Locale.US, "+%.1f MB", javaHeapDeltaMB));

                    String report = String.format(Locale.US,
                            "✓ HOÀN TẤT %s (%s)\n" +
                            "  • Đọc FileChannel -> DirectBuffer : %d ms\n" +
                            "  • Thuật toán C++ (%d Threads -O3) : %d ms (%.1f MB/s)\n" +
                            "  • Ghi DirectBuffer -> FileChannel : %d ms\n" +
                            "  • Java Heap tăng thêm             : +%.2f MB (Native: %.2f MB)\n" +
                            "  • File lưu tại Két sắt            : %s\n" +
                            "----------------------------------------",
                            modeName, FileManager.formatFileSize(dataSize),
                            readMs, threads, cryptoMs, throughputMBps, writeMs,
                            javaHeapDeltaMB, nativeDeltaMB, outputFile.getName());

                    logBenchmark(report);
                    setLoadingState(false);
                });

            } catch (Exception e) {
                if (!isAdded()) return;
                requireActivity().runOnUiThread(() -> {
                    logBenchmark("✗ LỖI: " + e.getMessage());
                    setLoadingState(false);
                });
            }
        }).start();
    }

    private void setLoadingState(boolean isLoading) {
        progressIndicator.setVisibility(isLoading ? View.VISIBLE : View.GONE);
        btnSelectFile.setEnabled(!isLoading);
        btnEncrypt.setEnabled(!isLoading);
        btnDecrypt.setEnabled(!isLoading);
    }

    private void logBenchmark(String message) {
        String currentText = tvBenchmarkResult.getText().toString();
        if ("Sẵn sàng...".equals(currentText)) currentText = "";
        tvBenchmarkResult.setText(message + "\n" + currentText);
    }
}
