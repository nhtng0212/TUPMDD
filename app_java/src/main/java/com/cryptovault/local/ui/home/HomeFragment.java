package com.cryptovault.local.ui.home;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.RadioButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;

import com.cryptovault.local.FileManager;
import com.cryptovault.local.JavaCryptoEngine;
import com.cryptovault.local.R;
import com.cryptovault.local.db.AppDatabase;
import com.cryptovault.local.db.HistoryEntity;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.textfield.TextInputEditText;

import java.io.File;
import java.util.Locale;

public class HomeFragment extends Fragment {

    private TextView tvSelectedFile, tvSelectedFileSize;
    private TextView tvMetricTime, tvMetricTotalTime, tvMetricThroughput, tvMetricMemory;
    private RadioButton rbStreamCipher;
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
                        tvSelectedFileSize.setText("Dung lượng: " + FileManager.formatFileSize(selectedFileSize) + " • Java Heap byte[]");
                        logBenchmark(">> Đã nạp URI: " + selectedFileName + " (" + FileManager.formatFileSize(selectedFileSize) + ")");
                    }
                }
            }
    );

    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        View root = inflater.inflate(R.layout.fragment_home, container, false);

        tvSelectedFile = root.findViewById(R.id.tvSelectedFile);
        tvSelectedFileSize = root.findViewById(R.id.tvSelectedFileSize);
        tvMetricTime = root.findViewById(R.id.tvMetricTime);
        tvMetricTotalTime = root.findViewById(R.id.tvMetricTotalTime);
        tvMetricThroughput = root.findViewById(R.id.tvMetricThroughput);
        tvMetricMemory = root.findViewById(R.id.tvMetricMemory);
        rbStreamCipher = root.findViewById(R.id.rbStreamCipher);

        etPin = root.findViewById(R.id.etPin);
        tvBenchmarkResult = root.findViewById(R.id.tvBenchmarkResult);
        progressIndicator = root.findViewById(R.id.progressIndicator);
        btnSelectFile = root.findViewById(R.id.btnSelectFile);
        btnEncrypt = root.findViewById(R.id.btnEncrypt);
        btnDecrypt = root.findViewById(R.id.btnDecrypt);
        btnClearLog = root.findViewById(R.id.btnClearLog);

        btnSelectFile.setOnClickListener(v -> openFilePicker());
        btnClearLog.setOnClickListener(v -> tvBenchmarkResult.setText("Sẵn sàng..."));

        btnEncrypt.setOnClickListener(v -> handleProcess(true));
        btnDecrypt.setOnClickListener(v -> handleProcess(false));

        return root;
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

        boolean useStreamAlgo = rbStreamCipher == null || rbStreamCipher.isChecked();
        String algoLabel = useStreamAlgo ? "JAVA STREAM 1:1" : "JAVA AES-256";
        String modeName = isEncrypt ? "MÃ HÓA" : "GIẢI MÃ";

        setLoadingState(true);
        logBenchmark("[" + modeName + " " + algoLabel + "] Đang cấp phát mảng byte[] trên Java Heap...");

        new Thread(() -> {
            try {
                System.gc();
                long heapBefore = getUsedJavaHeapBytes();
                long totalStartNs = System.nanoTime();

                // 1. Read I/O (Cấp phát ByteArrayOutputStream + toByteArray trên Java Heap)
                long startReadNs = System.nanoTime();
                byte[] inputData = FileManager.readFileToByteArray(requireContext(), selectedFileUri);
                int dataSize = inputData.length;
                long readMs = Math.max(1, (System.nanoTime() - startReadNs) / 1_000_000);

                long heapAfterRead = getUsedJavaHeapBytes();

                // 2. Process (Pure Java)
                long startCryptoNs = System.nanoTime();
                byte[] processedData;
                if (useStreamAlgo) {
                    processedData = JavaCryptoEngine.processStreamCipher(inputData, pin, isEncrypt);
                } else {
                    processedData = isEncrypt
                            ? JavaCryptoEngine.encryptAes(inputData, pin)
                            : JavaCryptoEngine.decryptAes(inputData, pin);
                }
                long cryptoNs = System.nanoTime() - startCryptoNs;
                long cryptoMs = Math.max(1, cryptoNs / 1_000_000);

                // Đo đỉnh Java Heap khi cả mảng inputData và processedData cùng nằm trong RAM
                long heapPeak = Math.max(heapAfterRead, getUsedJavaHeapBytes());
                double javaHeapDeltaMB = Math.max(
                        (dataSize * 2.0) / (1024.0 * 1024.0),
                        (heapPeak - heapBefore) / (1024.0 * 1024.0)
                );

                // 3. Write I/O
                long startWriteNs = System.nanoTime();
                File outputDir = new File(requireContext().getFilesDir(), "CryptoVault");
                if (!outputDir.exists()) outputDir.mkdirs();

                String outName = FileManager.resolveOutputFileName(selectedFileName, isEncrypt);
                File outputFile = new File(outputDir, outName);

                FileManager.writeByteArrayToFile(processedData, outputFile);
                long writeMs = Math.max(1, (System.nanoTime() - startWriteNs) / 1_000_000);
                long totalMs = Math.max(1, (System.nanoTime() - totalStartNs) / 1_000_000);

                double sizeMB = dataSize / (1024.0 * 1024.0);
                double seconds = cryptoNs / 1_000_000_000.0;
                double throughputMBps = seconds > 0 ? (sizeMB / seconds) : 0.0;

                // Lưu vào Room Database
                AppDatabase.getDatabase(requireContext())
                        .historyDao()
                        .insertHistory(new HistoryEntity(
                                modeName + " (" + algoLabel + ")",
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
                            "  • Đọc ByteArrayOutputStream       : %d ms\n" +
                            "  • Thuật toán %s       : %d ms (%.1f MB/s)\n" +
                            "  • Ghi mảng byte[] ra File         : %d ms\n" +
                            "  • Đỉnh Java Heap RAM cấp phát     : +%.2f MB (Copy mảng)\n" +
                            "  • File lưu tại Két sắt            : %s\n" +
                            "----------------------------------------",
                            modeName, FileManager.formatFileSize(dataSize),
                            readMs, algoLabel, cryptoMs, throughputMBps, writeMs,
                            javaHeapDeltaMB, outputFile.getName());

                    logBenchmark(report);
                    setLoadingState(false);
                });

            } catch (OutOfMemoryError oom) {
                if (!isAdded()) return;
                requireActivity().runOnUiThread(() -> {
                    logBenchmark("✗ TRÀN BỘ NHỚ JAVA HEAP (OutOfMemoryError): " + oom.getMessage());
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
