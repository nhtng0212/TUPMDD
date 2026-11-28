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
import com.cryptovault.local.MemoryProfiler;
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
    private TextView tvMetricTime, tvMetricTotalTime, tvMetricThroughput, tvMetricMemory;
    private RadioButton rbJavaInplace, rbJavaDirectBuffer, rbJavaCopyArray, rbAesCipher;
    private TextInputEditText etPin;
    private TextView tvBenchmarkResult;
    private LinearProgressIndicator progressIndicator;
    private MaterialButton btnSelectFile, btnEncrypt, btnDecrypt, btnRunAblationSuite;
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
                        tvSelectedFileSize.setText("Dung lượng: " + FileManager.formatFileSize(selectedFileSize) + " • Chế độ đối chứng Java");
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

        rbJavaInplace = root.findViewById(R.id.rbJavaInplace);
        rbJavaDirectBuffer = root.findViewById(R.id.rbJavaDirectBuffer);
        rbJavaCopyArray = root.findViewById(R.id.rbJavaCopyArray);
        rbAesCipher = root.findViewById(R.id.rbAesCipher);

        etPin = root.findViewById(R.id.etPin);
        tvBenchmarkResult = root.findViewById(R.id.tvBenchmarkResult);
        progressIndicator = root.findViewById(R.id.progressIndicator);
        btnSelectFile = root.findViewById(R.id.btnSelectFile);
        btnEncrypt = root.findViewById(R.id.btnEncrypt);
        btnDecrypt = root.findViewById(R.id.btnDecrypt);
        btnRunAblationSuite = root.findViewById(R.id.btnRunAblationSuite);
        btnClearLog = root.findViewById(R.id.btnClearLog);

        btnSelectFile.setOnClickListener(v -> openFilePicker());
        btnClearLog.setOnClickListener(v -> tvBenchmarkResult.setText("Sẵn sàng..."));

        btnEncrypt.setOnClickListener(v -> handleProcess(true));
        btnDecrypt.setOnClickListener(v -> handleProcess(false));
        if (btnRunAblationSuite != null) {
            btnRunAblationSuite.setOnClickListener(v -> runAblationSuite());
        }

        return root;
    }

    private void openFilePicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        filePickerLauncher.launch(intent);
    }

    private int getSelectedJavaMode() {
        if (rbJavaDirectBuffer != null && rbJavaDirectBuffer.isChecked()) {
            return JavaCryptoEngine.MODE_CHACHA20_DIRECT_BUFFER;
        } else if (rbJavaCopyArray != null && rbJavaCopyArray.isChecked()) {
            return JavaCryptoEngine.MODE_CHACHA20_COPY_ARRAY;
        } else if (rbAesCipher != null && rbAesCipher.isChecked()) {
            return JavaCryptoEngine.MODE_AES_256_GCM_PBKDF2;
        }
        return JavaCryptoEngine.MODE_CHACHA20_INPLACE_ARRAY;
    }

    private String getJavaModeLabel(int mode) {
        switch (mode) {
            case JavaCryptoEngine.MODE_CHACHA20_DIRECT_BUFFER:
                return "Java DirectByteBuffer [TN-B]";
            case JavaCryptoEngine.MODE_CHACHA20_COPY_ARRAY:
                return "Java byte[] Copy [Heap]";
            case JavaCryptoEngine.MODE_AES_256_GCM_PBKDF2:
                return "Java AES-256-GCM [PBKDF2]";
            default:
                return "Java byte[] In-place [TN-A]";
        }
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

        int javaMode = getSelectedJavaMode();
        String modeLabel = getJavaModeLabel(javaMode);
        String actionName = isEncrypt ? "MÃ HÓA" : "GIẢI MÃ";

        setLoadingState(true);
        logBenchmark("[" + actionName + " • " + modeLabel + "] Đang thực thi trên JVM/ART...");

        new Thread(() -> {
            MemoryProfiler profiler = new MemoryProfiler();
            try {
                profiler.start();
                long totalStartNs = System.nanoTime();

                long readMs;
                long cryptoNs;
                long cryptoMs;
                long writeMs;
                int dataSize;

                File outputDir = new File(requireContext().getFilesDir(), "CryptoVault");
                if (!outputDir.exists()) outputDir.mkdirs();
                String outName = FileManager.resolveOutputFileName(selectedFileName, isEncrypt);
                File outputFile = new File(outputDir, outName);

                if (javaMode == JavaCryptoEngine.MODE_CHACHA20_DIRECT_BUFFER) {
                    // THÍ NGHIỆM B: Đọc vào DirectByteBuffer và chạy vòng lặp ChaCha20 bằng Java get()/put()
                    long startReadNs = System.nanoTime();
                    ByteBuffer directBuffer = FileManager.readFileToDirectByteBuffer(requireContext(), selectedFileUri);
                    dataSize = directBuffer.remaining();
                    readMs = Math.max(1, (System.nanoTime() - startReadNs) / 1_000_000);
                    profiler.sampleNow();

                    long startCryptoNs = System.nanoTime();
                    JavaCryptoEngine.processChaCha20DirectBuffer(directBuffer, dataSize, pin);
                    cryptoNs = System.nanoTime() - startCryptoNs;
                    cryptoMs = Math.max(1, cryptoNs / 1_000_000);
                    profiler.sampleNow();

                    long startWriteNs = System.nanoTime();
                    FileManager.writeByteBufferToFile(directBuffer, dataSize, outputFile);
                    writeMs = Math.max(1, (System.nanoTime() - startWriteNs) / 1_000_000);
                } else {
                    // Đọc vào mảng byte[] trên Java Heap
                    long startReadNs = System.nanoTime();
                    byte[] inputData = FileManager.readFileToByteArray(requireContext(), selectedFileUri);
                    dataSize = inputData.length;
                    readMs = Math.max(1, (System.nanoTime() - startReadNs) / 1_000_000);
                    profiler.sampleNow();

                    long startCryptoNs = System.nanoTime();
                    byte[] outputData;
                    if (javaMode == JavaCryptoEngine.MODE_CHACHA20_INPLACE_ARRAY) {
                        // THÍ NGHIỆM A: Xử lý In-place ngay trên mảng inputData (Đối chứng công bằng 1:1 với C++)
                        JavaCryptoEngine.processChaCha20InPlace(inputData, pin);
                        outputData = inputData;
                    } else if (javaMode == JavaCryptoEngine.MODE_CHACHA20_COPY_ARRAY) {
                        // Cấp phát mảng output mới trên Java Heap
                        outputData = JavaCryptoEngine.processChaCha20Copy(inputData, pin);
                    } else {
                        // AES-256-GCM + PBKDF2WithHmacSHA256
                        outputData = isEncrypt
                                ? JavaCryptoEngine.encryptAesGcm(inputData, pin)
                                : JavaCryptoEngine.decryptAesGcm(inputData, pin);
                    }
                    cryptoNs = System.nanoTime() - startCryptoNs;
                    cryptoMs = Math.max(1, cryptoNs / 1_000_000);
                    profiler.sampleNow();

                    long startWriteNs = System.nanoTime();
                    FileManager.writeByteArrayToFile(outputData, outputFile);
                    writeMs = Math.max(1, (System.nanoTime() - startWriteNs) / 1_000_000);
                }

                long totalMs = Math.max(1, (System.nanoTime() - totalStartNs) / 1_000_000);

                // ĐO PEAK JAVA HEAP THỰC TẾ 100% TỪ MEMORY PROFILER (KHÔNG DÙNG dataSize * 2.0)
                profiler.stop();
                double javaHeapDeltaMB = profiler.getPeakJavaHeapDeltaMB();

                double sizeMB = dataSize / (1024.0 * 1024.0);
                double seconds = cryptoNs / 1_000_000_000.0;
                double throughputMBps = seconds > 0 ? (sizeMB / seconds) : 0.0;

                AppDatabase.getDatabase(requireContext())
                        .historyDao()
                        .insertHistory(new HistoryEntity(
                                actionName + " (" + modeLabel + ")",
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
                    tvMetricMemory.setText(String.format(Locale.US, "+%.2f MB", javaHeapDeltaMB));

                    String report = String.format(Locale.US,
                            "✓ HOÀN TẤT %s [%s] (%s)\n" +
                            "  • [TN-E] Thời gian Đọc File I/O     : %d ms\n" +
                            "  • [TN-E] Thuật toán Java Engine     : %d ms (%.1f MB/s)\n" +
                            "  • [TN-E] Thời gian Ghi File I/O     : %d ms (Tổng: %d ms)\n" +
                            "  • Peak Java Heap (Sampler 2ms thực) : +%.2f MB\n" +
                            "  • Lưu tại Két sắt                   : %s\n" +
                            "----------------------------------------",
                            actionName, modeLabel, FileManager.formatFileSize(dataSize),
                            readMs, cryptoMs, throughputMBps, writeMs, totalMs,
                            javaHeapDeltaMB, outputFile.getName());

                    logBenchmark(report);
                    setLoadingState(false);
                });

            } catch (OutOfMemoryError oom) {
                profiler.stop();
                if (!isAdded()) return;
                requireActivity().runOnUiThread(() -> {
                    logBenchmark("✗ TRÀN BỘ NHỚ JAVA HEAP (OutOfMemoryError): " + oom.getMessage());
                    setLoadingState(false);
                });
            } catch (Exception e) {
                profiler.stop();
                if (!isAdded()) return;
                requireActivity().runOnUiThread(() -> {
                    logBenchmark("✗ LỖI: " + e.getMessage());
                    setLoadingState(false);
                });
            }
        }).start();
    }

    /**
     * CHẠY TỰ ĐỘNG BỘ THÍ NGHIỆM TÁCH BIẾN TRÊN JAVA (ABLATION STUDY A, B, E):
     * 1. [TN-A] ChaCha20 Java byte[] In-place (Đối chứng 1:1 với C++ 1-Thread Scalar)
     * 2. [TN-B] ChaCha20 Java DirectByteBuffer (So sánh byte[] vs DirectByteBuffer trên Java)
     * 3. [Heap] ChaCha20 Java byte[] Copy mảng mới (Đo chênh lệch RAM khi không xử lý In-place)
     */
    private void runAblationSuite() {
        if (selectedFileUri == null) {
            Toast.makeText(getContext(), "Vui lòng chọn file để chạy Bộ thí nghiệm!", Toast.LENGTH_SHORT).show();
            return;
        }
        String pin = etPin.getText() != null ? etPin.getText().toString() : "";
        if (pin.isEmpty()) {
            pin = "123456";
            etPin.setText(pin);
        }
        final String testPin = pin;

        setLoadingState(true);
        logBenchmark("=== BẮT ĐẦU BỘ THÍ NGHIỆM TÁCH BIẾN PURE JAVA (A, B, E) ===");

        new Thread(() -> {
            try {
                int[] modes = {
                    JavaCryptoEngine.MODE_CHACHA20_INPLACE_ARRAY,
                    JavaCryptoEngine.MODE_CHACHA20_DIRECT_BUFFER,
                    JavaCryptoEngine.MODE_CHACHA20_COPY_ARRAY
                };

                StringBuilder suiteReport = new StringBuilder();
                suiteReport.append("=== KẾT QUẢ ABLATION STUDY PURE JAVA ===\n");

                for (int mode : modes) {
                    String label = getJavaModeLabel(mode);
                    MemoryProfiler profiler = new MemoryProfiler();
                    profiler.start();

                    long readMs;
                    long cryptoNs;
                    long cryptoMs;
                    long writeMs;
                    int validSize;

                    File outDir = new File(requireContext().getFilesDir(), "CryptoVault");
                    if (!outDir.exists()) outDir.mkdirs();
                    File outFile = new File(outDir, FileManager.resolveOutputFileName(selectedFileName, true));

                    if (mode == JavaCryptoEngine.MODE_CHACHA20_DIRECT_BUFFER) {
                        long r0 = System.nanoTime();
                        ByteBuffer buf = FileManager.readFileToDirectByteBuffer(requireContext(), selectedFileUri);
                        validSize = buf.remaining();
                        readMs = Math.max(1, (System.nanoTime() - r0) / 1_000_000);
                        profiler.sampleNow();

                        long c0 = System.nanoTime();
                        JavaCryptoEngine.processChaCha20DirectBuffer(buf, validSize, testPin);
                        cryptoNs = System.nanoTime() - c0;
                        cryptoMs = Math.max(1, cryptoNs / 1_000_000);
                        profiler.sampleNow();

                        long w0 = System.nanoTime();
                        FileManager.writeByteBufferToFile(buf, validSize, outFile);
                        writeMs = Math.max(1, (System.nanoTime() - w0) / 1_000_000);
                    } else {
                        long r0 = System.nanoTime();
                        byte[] arr = FileManager.readFileToByteArray(requireContext(), selectedFileUri);
                        validSize = arr.length;
                        readMs = Math.max(1, (System.nanoTime() - r0) / 1_000_000);
                        profiler.sampleNow();

                        long c0 = System.nanoTime();
                        byte[] outArr;
                        if (mode == JavaCryptoEngine.MODE_CHACHA20_INPLACE_ARRAY) {
                            JavaCryptoEngine.processChaCha20InPlace(arr, testPin);
                            outArr = arr;
                        } else {
                            outArr = JavaCryptoEngine.processChaCha20Copy(arr, testPin);
                        }
                        cryptoNs = System.nanoTime() - c0;
                        cryptoMs = Math.max(1, cryptoNs / 1_000_000);
                        profiler.sampleNow();

                        long w0 = System.nanoTime();
                        FileManager.writeByteArrayToFile(outArr, outFile);
                        writeMs = Math.max(1, (System.nanoTime() - w0) / 1_000_000);
                    }

                    long totalMs = readMs + cryptoMs + writeMs;
                    profiler.stop();
                    double heapMB = profiler.getPeakJavaHeapDeltaMB();
                    double sizeMB = validSize / (1024.0 * 1024.0);
                    double mbps = (cryptoNs > 0) ? (sizeMB / (cryptoNs / 1_000_000_000.0)) : 0.0;

                    AppDatabase.getDatabase(requireContext())
                            .historyDao()
                            .insertHistory(new HistoryEntity(
                                    "ABLATION (" + label + ")",
                                    outFile.getName(),
                                    validSize,
                                    readMs,
                                    cryptoMs,
                                    writeMs,
                                    totalMs,
                                    mbps,
                                    heapMB,
                                    System.currentTimeMillis()
                            ));

                    suiteReport.append(String.format(Locale.US,
                            "• %s:\n  Algo: %d ms (%.1f MB/s) | Read: %d ms | Write: %d ms | JavaHeap: +%.2f MB\n",
                            label, cryptoMs, mbps, readMs, writeMs, heapMB));

                    final long uiCryptoMs = cryptoMs;
                    final long uiTotalMs = totalMs;
                    final double uiMbps = mbps;
                    final double uiHeap = heapMB;
                    if (isAdded()) {
                        requireActivity().runOnUiThread(() -> {
                            tvMetricTime.setText(uiCryptoMs + " ms");
                            tvMetricTotalTime.setText("Tổng I/O: " + uiTotalMs + " ms");
                            tvMetricThroughput.setText(String.format(Locale.US, "%.1f MB/s", uiMbps));
                            tvMetricMemory.setText(String.format(Locale.US, "+%.2f MB", uiHeap));
                        });
                    }
                }

                suiteReport.append("----------------------------------------");
                if (!isAdded()) return;
                requireActivity().runOnUiThread(() -> {
                    logBenchmark(suiteReport.toString());
                    setLoadingState(false);
                });
            } catch (Exception e) {
                if (!isAdded()) return;
                requireActivity().runOnUiThread(() -> {
                    logBenchmark("✗ LỖI ABLATION SUITE: " + e.getMessage());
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
        if (btnRunAblationSuite != null) {
            btnRunAblationSuite.setEnabled(!isLoading);
        }
    }

    private void logBenchmark(String message) {
        String currentText = tvBenchmarkResult.getText().toString();
        if ("Sẵn sàng...".equals(currentText)) currentText = "";
        tvBenchmarkResult.setText(message + "\n" + currentText);
    }
}
