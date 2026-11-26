package com.cryptovault.local;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

public class JavaCryptoEngine {

    private static final String CIPHER_ALGO = "AES/CBC/PKCS5Padding";

    /**
     * Chế độ 1 (Mặc định để Benchmark công bằng 1:1 với Native C++):
     * Thuật toán Stream Cipher (XOR + Bitwise Rotate) giống hệt 100% về mặt toán học với C++,
     * nhưng chạy trên máy ảo Java (ART/Dalvik) và cấp phát mảng byte[] trên Java Heap.
     * Ngoài ra, file được mã hóa bằng chế độ này có thể mang sang bản Native C++ giải mã và ngược lại!
     */
    public static byte[] processStreamCipher(byte[] input, String pin, boolean isEncrypt) {
        byte[] pinBytes = pin.getBytes(StandardCharsets.UTF_8);
        int pinLength = pinBytes.length;
        if (pinLength == 0) return input;

        // Cấp phát mảng kết quả mới trên Java Heap (gây áp lực bộ nhớ đúng bản chất xử lý mảng của Java)
        byte[] output = new byte[input.length];

        for (int i = 0; i < input.length; i++) {
            int keyChar = pinBytes[i % pinLength] & 0xFF;
            int dynamicKey = keyChar ^ (i & 0xFF);
            int shiftCount = (keyChar % 7) + 1;
            int val = input[i] & 0xFF;

            if (isEncrypt) {
                val = val ^ dynamicKey;
                val = ((val << shiftCount) | (val >>> (8 - shiftCount))) & 0xFF;
            } else {
                val = ((val >>> shiftCount) | (val << (8 - shiftCount))) & 0xFF;
                val = val ^ dynamicKey;
            }
            output[i] = (byte) val;
        }
        return output;
    }

    /**
     * Chế độ 2: Thuật toán chuẩn javax.crypto.Cipher (AES-256/CBC/PKCS5Padding).
     * Minh họa chi phí cấp phát nhiều mảng byte[] liên tiếp (doFinal + copy IV) trên Java Heap
     * và việc lộ toàn bộ logic sinh khóa SHA-256 khi dịch ngược APK bằng JADX.
     */
    private static SecretKeySpec generateKey(String pin) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] keyBytes = digest.digest(pin.getBytes(StandardCharsets.UTF_8));
        return new SecretKeySpec(keyBytes, "AES");
    }

    public static byte[] encryptAes(byte[] input, String pin) throws Exception {
        SecretKeySpec secretKey = generateKey(pin);
        Cipher cipher = Cipher.getInstance(CIPHER_ALGO);

        byte[] iv = new byte[16];
        new SecureRandom().nextBytes(iv);
        IvParameterSpec ivSpec = new IvParameterSpec(iv);

        cipher.init(Cipher.ENCRYPT_MODE, secretKey, ivSpec);
        byte[] encrypted = cipher.doFinal(input);

        byte[] finalData = new byte[iv.length + encrypted.length];
        System.arraycopy(iv, 0, finalData, 0, iv.length);
        System.arraycopy(encrypted, 0, finalData, iv.length, encrypted.length);

        return finalData;
    }

    public static byte[] decryptAes(byte[] input, String pin) throws Exception {
        if (input.length < 16) {
            throw new IllegalArgumentException("Dữ liệu không hợp lệ (Quá ngắn).");
        }

        SecretKeySpec secretKey = generateKey(pin);
        Cipher cipher = Cipher.getInstance(CIPHER_ALGO);

        byte[] iv = Arrays.copyOfRange(input, 0, 16);
        IvParameterSpec ivSpec = new IvParameterSpec(iv);

        cipher.init(Cipher.DECRYPT_MODE, secretKey, ivSpec);
        byte[] encryptedData = Arrays.copyOfRange(input, 16, input.length);

        try {
            return cipher.doFinal(encryptedData);
        } catch (Exception e) {
            throw new Exception("Mã PIN không đúng hoặc file không phải chuẩn AES!", e);
        }
    }
}
