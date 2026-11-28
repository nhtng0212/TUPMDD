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
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.cryptovault.local.FileManager;
import com.cryptovault.local.MemoryProfiler;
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
    private RadioButton rbNativeMultiSimd, rbNativeSingleSimd, rbNativeSingleScalar;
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
                        tvSelectedFileSize.setText("Dung lượng: " + FileManager.formatFileSize(selectedFileSize) + " • 100% Zero-Copy DirectBuffer");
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

        rbNativeMultiSimd = root.findViewById(R.id.rbNativeMultiSimd);
        rbNativeSingleSimd = root.findViewById(R.id.rbNativeSingleSimd);
        rbNativeSingleScalar = root.findViewById(R.id.rbNativeSingleScalar);

        etPin = root.findViewById(R.id.etPin);
        tvBenchmarkResult = root.findViewById(R.id.tvBenchmarkResult);
        progressIndicator = root.findViewById(R.id.progressIndicator);
        btnSelectFile = root.findViewById(R.id.btnSelectFile);
        btnEncrypt = root.findViewById(R.id.btnEncrypt);
        btnDecrypt = root.findViewById(R.id.btnDecrypt);
        btnRunAblationSuite = root.findViewById(R.id.btnRunAblationSuite);
        btnClearLog = root.findViewById(R.id.btnClearLog);

        refreshNativeSecurityStatus();

        btnSelectFile.setOnClickListener(v -> openFilePicker());
        btnClearLog.setOnClickListener(v -> tvBenchmarkResult.setText("Sẵn sàng..."));

        btnEncrypt.setOnClickListener(v -> handleProcess(true));
        btnDecrypt.setOnClickListener(v -> handleProcess(false));
        if (btnRunAblationSuite != null) {
            btnRunAblationSuite.setOnClickListener(v -> runAblationSuite());
        }

        return root;
    }

    private void refreshNativeSecurityStatus() {
        try {
            boolean isSecure = NativeVault.isEnvironmentSecure();
            int threads = NativeVault.getNativeThreadCount();
            boolean hasNeon = NativeVault.hasNeonSimdSupport();
            String simdTag = hasNeon ? "ARM NEON 128-bit" : "64-bit Vector";
            if (isSecure) {
                tvSecurityStatus.setText("PROTECTED • " + threads + " CORES");
                tvSecurityStatus.setTextColor(ContextCompat.getColor(requireContext(), R.color.vault_accent));
            } else {
                tvSecurityStatus.setText("ALERT: HOOK/DEBUG");
                tvSecurityStatus.setTextColor(ContextCompat.getColor(requireContext(), R.color.vault_danger));
            }
            tvHardwareInfo.setText("RegisterNatives • " + threads + " Threads • " + simdTag + " • 4-Layer Anti-Frida");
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

    private int getSelectedNativeMode() {
        if (rbNativeSingleScalar != null && rbNativeSingleScalar.isChecked()) {
            return NativeVault.MODE_SINGLE_THREAD_SCALAR;
        } else if (rbNativeSingleSimd != null && rbNativeSingleSimd.isChecked()) {
            return NativeVault.MODE_SINGLE_THREAD_SIMD;
        }
        return NativeVault.MODE_MULTI_THREAD_SIMD;
    }

    private String getNativeModeLabel(int mode) {
        int threads = NativeVault.getNativeThreadCount();
        switch (mode) {
            case NativeVault.MODE_SINGLE_THREAD_SCALAR:
                return "C++ 1-Thread Scalar [TN-A]";
            case NativeVault.MODE_SINGLE_THREAD_SIMD:
                return "C++ 1-Thread NEON SIMD [TN-D]";
            default:
                return "C++ " + threads + "-Threads + SIMD [TN-C]";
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

        int nativeMode = getSelectedNativeMode();
        String modeLabel = getNativeModeLabel(nativeMode);
        String actionName = isEncrypt ? "MÃ HÓA" : "GIẢI MÃ";

        setLoadingState(true);
        logBenchmark("[" + actionName + " • " + modeLabel + "] Đang khởi chạy...");

        new Thread(() -> {
            MemoryProfiler profiler = new MemoryProfiler();
            try {
                profiler.start();
                long totalStartNs = System.nanoTime();

                // 1. Read I/O (100% Zero-copy qua FileChannel vào DirectByteBuffer)
                long startReadNs = System.nanoTime();
                ByteBuffer byteBuffer = FileManager.readFileToByteBuffer(requireContext(), selectedFileUri);
                // SỬ DỤNG remaining() (SỐ BYTE HỢP LỆ THỰC TẾ ĐÃ ĐỌC) THAY VÌ capacity()
                int validDataSize = byteBuffer.remaining();
                long readMs = Math.max(1, (System.nanoTime() - startReadNs) / 1_000_000);
                profiler.sampleNow();

                // 2. Process (Native C++ ChaCha20 RFC 8439 In-Place với Bounds Check)
                long startCryptoNs = System.nanoTime();
                boolean success = NativeVault.processWithMode(byteBuffer, validDataSize, pin, nativeMode);
                long cryptoNs = System.nanoTime() - startCryptoNs;
                long cryptoMs = Math.max(1, cryptoNs / 1_000_000);
                profiler.sampleNow();

                if (!success) {
                    throw new SecurityException("Tầng C++ từ chối thực thi (Phát hiện Debugger/Frida hoặc sai lệch kích thước Buffer)!");
                }

                // 3. Write I/O (Zero-copy qua FileChannel với đúng validDataSize)
                long startWriteNs = System.nanoTime();
                File outputDir = new File(requireContext().getFilesDir(), "CryptoVault");
                if (!outputDir.exists()) outputDir.mkdirs();

                String outName = FileManager.resolveOutputFileName(selectedFileName, isEncrypt);
                File outputFile = new File(outputDir, outName);

                FileManager.writeByteBufferToFile(byteBuffer, validDataSize, outputFile);
                long writeMs = Math.max(1, (System.nanoTime() - startWriteNs) / 1_000_000);
                long totalMs = Math.max(1, (System.nanoTime() - totalStartNs) / 1_000_000);

                profiler.stop();
                double javaHeapDeltaMB = profiler.getPeakJavaHeapDeltaMB();
                double nativeDeltaMB = profiler.getPeakNativeHeapDeltaMB();

                double sizeMB = validDataSize / (1024.0 * 1024.0);
                double seconds = cryptoNs / 1_000_000_000.0;
                double throughputMBps = seconds > 0 ? (sizeMB / seconds) : 0.0;

                AppDatabase.getDatabase(requireContext())
                        .historyDao()
                        .insertHistory(new HistoryEntity(
                                actionName + " (" + modeLabel + ")",
                                outputFile.getName(),
                                validDataSize,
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
                            "  • [TN-E] Read FileChannel -> Direct : %d ms\n" +
                            "  • [TN-E] ChaCha20 C++ Engine        : %d ms (%.1f MB/s)\n" +
                            "  • [TN-E] Write Direct -> FileChannel: %d ms (Tổng: %d ms)\n" +
                            "  • Peak Java Heap (Sampler 2ms thực) : +%.2f MB (Native: +%.2f MB)\n" +
                            "  • Lưu tại Két sắt                   : %s\n" +
                            "----------------------------------------",
                            actionName, modeLabel, FileManager.formatFileSize(validDataSize),
                            readMs, cryptoMs, throughputMBps, writeMs, totalMs,
                            javaHeapDeltaMB, nativeDeltaMB, outputFile.getName());

                    logBenchmark(report);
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
     * CHẠY TỰ ĐỘNG BỘ THÍ NGHIỆM TÁCH BIẾN (ABLATION STUDY A, C, D, E):
     * Đo liên tiếp 3 cấu hình C++ trên cùng một tệp dữ liệu:
     * 1. [TN-A] C++ 1-Thread Scalar (Đối chứng 1:1 với Java 1-Thread In-place)
     * 2. [TN-D] C++ 1-Thread ARM NEON SIMD (Đánh giá hiệu quả Vector hóa SIMD trên 1 nhân)
     * 3. [TN-C] C++ Multi-Thread + ARM NEON SIMD (Đánh giá hiệu quả Đa luồng phần cứng)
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
        logBenchmark("=== BẮT ĐẦU BỘ THÍ NGHIỆM TÁCH BIẾN NATIVE C++ (A, C, D, E) ===");

        new Thread(() -> {
            try {
                int[] modes = {
                    NativeVault.MODE_SINGLE_THREAD_SCALAR,
                    NativeVault.MODE_SINGLE_THREAD_SIMD,
                    NativeVault.MODE_MULTI_THREAD_SIMD
                };

                StringBuilder suiteReport = new StringBuilder();
                suiteReport.append("=== KẾT QUẢ ABLATION STUDY NATIVE C++ ===\n");

                for (int mode : modes) {
                    String label = getNativeModeLabel(mode);
                    MemoryProfiler profiler = new MemoryProfiler();
                    profiler.start();

                    long t0 = System.nanoTime();
                    ByteBuffer buf = FileManager.readFileToByteBuffer(requireContext(), selectedFileUri);
                    int validSize = buf.remaining();
                    long readMs = Math.max(1, (System.nanoTime() - t0) / 1_000_000);

                    long c0 = System.nanoTime();
                    boolean ok = NativeVault.processWithMode(buf, validSize, testPin, mode);
                    long cryptoNs = System.nanoTime() - c0;
                    long cryptoMs = Math.max(1, cryptoNs / 1_000_000);
                    if (!ok) throw new SecurityException("Native execution failed in mode " + mode);

                    File outDir = new File(requireContext().getFilesDir(), "CryptoVault");
                    if (!outDir.exists()) outDir.mkdirs();
                    File outFile = new File(outDir, FileManager.resolveOutputFileName(selectedFileName, true));

                    long w0 = System.nanoTime();
                    FileManager.writeByteBufferToFile(buf, validSize, outFile);
                    long writeMs = Math.max(1, (System.nanoTime() - w0) / 1_000_000);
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
