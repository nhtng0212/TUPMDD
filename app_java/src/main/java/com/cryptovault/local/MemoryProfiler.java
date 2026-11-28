package com.cryptovault.local;

import android.os.Debug;

/**
 * Bộ đo lường bộ nhớ thời gian thực (Real-time Memory Sampler):
 * Sử dụng một luồng lấy mẫu (Sampling Thread) tần số cao (2ms/lần) để ghi nhận chính xác
 * đỉnh bộ nhớ thực tế (Peak Java Heap & Peak Native Heap) từ JVM Runtime và Android Debug API,
 * tuyệt đối không sử dụng bất kỳ công thức nhân ước lượng giả định nào.
 */
public class MemoryProfiler {

    private volatile boolean running = false;
    private long baselineJavaHeap = 0;
    private long peakJavaHeap = 0;
    private long baselineNativeHeap = 0;
    private long peakNativeHeap = 0;
    private Thread samplerThread;

    public static long currentUsedJavaHeap() {
        Runtime rt = Runtime.getRuntime();
        return rt.totalMemory() - rt.freeMemory();
    }

    public void start() {
        Runtime.getRuntime().gc();
        try {
            Thread.sleep(15);
        } catch (InterruptedException ignored) {
        }
        baselineJavaHeap = currentUsedJavaHeap();
        peakJavaHeap = baselineJavaHeap;
        baselineNativeHeap = Debug.getNativeHeapAllocatedSize();
        peakNativeHeap = baselineNativeHeap;
        running = true;

        samplerThread = new Thread(() -> {
            while (running) {
                long curJava = currentUsedJavaHeap();
                if (curJava > peakJavaHeap) {
                    peakJavaHeap = curJava;
                }
                long curNative = Debug.getNativeHeapAllocatedSize();
                if (curNative > peakNativeHeap) {
                    peakNativeHeap = curNative;
                }
                try {
                    Thread.sleep(2);
                } catch (InterruptedException e) {
                    break;
                }
            }
        }, "MemoryProfilerSampler");
        samplerThread.setDaemon(true);
        samplerThread.start();
    }

    public void sampleNow() {
        long curJava = currentUsedJavaHeap();
        if (curJava > peakJavaHeap) {
            peakJavaHeap = curJava;
        }
        long curNative = Debug.getNativeHeapAllocatedSize();
        if (curNative > peakNativeHeap) {
            peakNativeHeap = curNative;
        }
    }

    public void stop() {
        sampleNow();
        running = false;
        if (samplerThread != null) {
            samplerThread.interrupt();
            try {
                samplerThread.join(30);
            } catch (InterruptedException ignored) {
            }
        }
    }

    public double getPeakJavaHeapDeltaMB() {
        long delta = Math.max(0L, peakJavaHeap - baselineJavaHeap);
        return delta / (1024.0 * 1024.0);
    }

    public double getPeakNativeHeapDeltaMB() {
        long delta = Math.max(0L, peakNativeHeap - baselineNativeHeap);
        return delta / (1024.0 * 1024.0);
    }
}
