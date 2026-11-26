package com.cryptovault.local;

import java.nio.ByteBuffer;

public class NativeVault {

    static {
        System.loadLibrary("cryptovault_core");
    }

    /**
     * Mã hóa trực tiếp trên DirectByteBuffer (100% Zero-copy, In-place, Multi-threaded C++).
     * Hàm này được liên kết động thông qua RegisterNatives trong JNI_OnLoad để chống dịch ngược.
     */
    public static native boolean encryptDirect(ByteBuffer buffer, int length, String pin);

    /**
     * Giải mã trực tiếp trên DirectByteBuffer (100% Zero-copy, In-place, Multi-threaded C++).
     */
    public static native boolean decryptDirect(ByteBuffer buffer, int length, String pin);

    /**
     * Kiểm tra môi trường thực thi ở tầng Native C++:
     * Phát hiện Debugger (TracerPid) và công cụ Dynamic Hooking (Frida/Gadget).
     *
     * @return true nếu môi trường an toàn, false nếu phát hiện bị debug/hook.
     */
    public static native boolean isEnvironmentSecure();

    /**
     * Lấy số luồng phần cứng CPU mà C++ std::thread sử dụng để xử lý dữ liệu song song.
     */
    public static native int getNativeThreadCount();
}
