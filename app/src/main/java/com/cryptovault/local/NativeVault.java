package com.cryptovault.local;

import java.nio.ByteBuffer;

public class NativeVault {

    // Các chế độ thực thi phục vụ Thí nghiệm Đối chứng Tách biến (Ablation Study A, C, D)
    public static final int MODE_SINGLE_THREAD_SCALAR = 0; // Thí nghiệm A & D: 1 luồng, Scalar tuần tự
    public static final int MODE_SINGLE_THREAD_SIMD   = 1; // Thí nghiệm C & D: 1 luồng, bật ARM NEON SIMD
    public static final int MODE_MULTI_THREAD_SIMD    = 2; // Thí nghiệm C: Đa luồng std::thread + ARM NEON SIMD

    static {
        System.loadLibrary("cryptovault_core");
    }

    /**
     * Mã hóa trực tiếp trên DirectByteBuffer (ChaCha20 RFC 8439, 100% Zero-copy, Multi-threaded + NEON SIMD).
     */
    public static native boolean encryptDirect(ByteBuffer buffer, int length, String pin);

    /**
     * Giải mã trực tiếp trên DirectByteBuffer (ChaCha20 RFC 8439, 100% Zero-copy, Multi-threaded + NEON SIMD).
     */
    public static native boolean decryptDirect(ByteBuffer buffer, int length, String pin);

    /**
     * Thực thi ChaCha20 với cấu hình chỉ định (MODE_SINGLE_THREAD_SCALAR, MODE_SINGLE_THREAD_SIMD, MODE_MULTI_THREAD_SIMD)
     * phục vụ các Thí nghiệm đối chứng A, C, D.
     */
    public static native boolean processWithMode(ByteBuffer buffer, int length, String pin, int mode);

    /**
     * Kiểm tra môi trường thực thi 4 tầng ở C++ (TracerPid, /proc/self/maps, /proc/self/task/[tid]/comm, Port 27042).
     */
    public static native boolean isEnvironmentSecure();

    /**
     * Lấy số nhân CPU phần cứng mà C++ std::thread sử dụng.
     */
    public static native int getNativeThreadCount();

    /**
     * Kiểm tra kiến trúc chip hiện tại có kích hoạt tập lệnh phần cứng ARM NEON 128-bit SIMD hay không.
     */
    public static native boolean hasNeonSimdSupport();
}
