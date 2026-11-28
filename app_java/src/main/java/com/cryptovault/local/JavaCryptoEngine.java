package com.cryptovault.local;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

public class JavaCryptoEngine {

    // Các chế độ thực thi trong App Java phục vụ Thí nghiệm Đối chứng (Ablation Study A, B, E)
    public static final int MODE_CHACHA20_INPLACE_ARRAY = 0; // Thí nghiệm A: ChaCha20 In-place trên byte[] (Đối chứng 1:1 với C++ 1 luồng)
    public static final int MODE_CHACHA20_COPY_ARRAY    = 1; // ChaCha20 cấp phát mảng byte[] output mới (Minh họa áp lực Java Heap)
    public static final int MODE_CHACHA20_DIRECT_BUFFER = 2; // Thí nghiệm B: ChaCha20 xử lý trên DirectByteBuffer bằng vòng lặp Java
    public static final int MODE_AES_256_GCM_PBKDF2     = 3; // Chuẩn AES-256/GCM/NoPadding + PBKDF2WithHmacSHA256 (Có xác thực AEAD)

    private static final String AES_GCM_ALGO = "AES/GCM/NoPadding";
    private static final int PBKDF2_ITERATIONS = 10000;
    private static final int SALT_LEN = 16;
    private static final int GCM_IV_LEN = 12;
    private static final int GCM_TAG_BITS = 128;

    private static int rotl32(int x, int n) {
        return (x << n) | (x >>> (32 - n));
    }

    private static void quarterRound(int[] s, int a, int b, int c, int d) {
        s[a] += s[b]; s[d] ^= s[a]; s[d] = rotl32(s[d], 16);
        s[c] += s[d]; s[b] ^= s[c]; s[b] = rotl32(s[b], 12);
        s[a] += s[b]; s[d] ^= s[a]; s[d] = rotl32(s[d], 8);
        s[c] += s[d]; s[b] ^= s[c]; s[b] = rotl32(s[b], 7);
    }

    /**
     * Dẫn xuất khóa 256-bit (8 từ 32-bit) và Nonce 96-bit (3 từ 32-bit) từ mã PIN
     * giống hệt 100% đến từng bit so với struct ChaChaContext trong crypto_engine.cpp.
     */
    private static void deriveChaChaContext(String pin, int[] outKey8, int[] outNonce3) {
        byte[] pinBytes = pin.getBytes(StandardCharsets.UTF_8);
        int pinLen = pinBytes.length;

        int[] state = new int[16];
        state[0] = 0x61707865;
        state[1] = 0x3320646e;
        state[2] = 0x79622d32;
        state[3] = 0x6b206574;

        for (int i = 4; i < 16; i++) {
            int acc = 0x9E3779B9 * i;
            for (int j = 0; j < pinLen; j++) {
                int ch = pinBytes[j] & 0xFF;
                acc = rotl32(acc ^ (ch + j * 31), 7) + 0x7F4A7C15;
            }
            state[i] = acc;
        }

        for (int round = 0; round < 10; round++) {
            quarterRound(state, 0, 4, 8,  12);
            quarterRound(state, 1, 5, 9,  13);
            quarterRound(state, 2, 6, 10, 14);
            quarterRound(state, 3, 7, 11, 15);
            quarterRound(state, 0, 5, 10, 15);
            quarterRound(state, 1, 6, 11, 12);
            quarterRound(state, 2, 7, 8,  13);
            quarterRound(state, 3, 4, 9,  14);
        }

        for (int i = 0; i < 8; i++) {
            outKey8[i] = state[i] ^ state[i + 8];
        }
        outNonce3[0] = state[12] ^ 0xA5A5A5A5;
        outNonce3[1] = state[13] ^ 0x5A5A5A5A;
        outNonce3[2] = state[14] ^ 0xF0F0F0F0;
    }

    private static void generateChaCha20Block(int[] key8, int[] nonce3, int blockCounter, byte[] outBlock64, int[] workingState16) {
        int[] init = {
            0x61707865, 0x3320646e, 0x79622d32, 0x6b206574,
            key8[0], key8[1], key8[2], key8[3],
            key8[4], key8[5], key8[6], key8[7],
            blockCounter, nonce3[0], nonce3[1], nonce3[2]
        };

        System.arraycopy(init, 0, workingState16, 0, 16);

        for (int i = 0; i < 10; i++) {
            quarterRound(workingState16, 0, 4, 8,  12);
            quarterRound(workingState16, 1, 5, 9,  13);
            quarterRound(workingState16, 2, 6, 10, 14);
            quarterRound(workingState16, 3, 7, 11, 15);
            quarterRound(workingState16, 0, 5, 10, 15);
            quarterRound(workingState16, 1, 6, 11, 12);
            quarterRound(workingState16, 2, 7, 8,  13);
            quarterRound(workingState16, 3, 4, 9,  14);
        }

        for (int i = 0; i < 16; i++) {
            int v = workingState16[i] + init[i];
            outBlock64[i * 4]     = (byte) (v & 0xFF);
            outBlock64[i * 4 + 1] = (byte) ((v >>> 8) & 0xFF);
            outBlock64[i * 4 + 2] = (byte) ((v >>> 16) & 0xFF);
            outBlock64[i * 4 + 3] = (byte) ((v >>> 24) & 0xFF);
        }
    }

    /**
     * THÍ NGHIỆM A (ĐỐI CHỨNG CÔNG BẰNG 1:1 VỚI C++ 1 LUỒNG SCALAR):
     * Thực thi ChaCha20 (RFC 8439) ghi đè trực tiếp tại chỗ (In-place) trên mảng byte[]
     * mà không cấp phát mảng output mới.
     */
    public static void processChaCha20InPlace(byte[] data, String pin) {
        if (data == null || data.length == 0 || pin.isEmpty()) return;

        int[] key = new int[8];
        int[] nonce = new int[3];
        deriveChaChaContext(pin, key, nonce);

        byte[] keystream = new byte[64];
        int[] workingState = new int[16];
        int totalLength = data.length;
        int totalBlocks = (totalLength + 63) / 64;

        for (int b = 0; b < totalBlocks; b++) {
            int byteOffset = b * 64;
            int remaining = Math.min(64, totalLength - byteOffset);
            generateChaCha20Block(key, nonce, b, keystream, workingState);

            for (int k = 0; k < remaining; k++) {
                data[byteOffset + k] ^= keystream[k];
            }
        }
    }

    /**
     * Chế độ Copy mảng mới trên Java Heap:
     * Minh họa chi phí cấp phát mảng byte[] output mới khi lập trình Java thông thường.
     */
    public static byte[] processChaCha20Copy(byte[] input, String pin) {
        if (input == null || input.length == 0 || pin.isEmpty()) return input;

        byte[] output = new byte[input.length];
        int[] key = new int[8];
        int[] nonce = new int[3];
        deriveChaChaContext(pin, key, nonce);

        byte[] keystream = new byte[64];
        int[] workingState = new int[16];
        int totalLength = input.length;
        int totalBlocks = (totalLength + 63) / 64;

        for (int b = 0; b < totalBlocks; b++) {
            int byteOffset = b * 64;
            int remaining = Math.min(64, totalLength - byteOffset);
            generateChaCha20Block(key, nonce, b, keystream, workingState);

            for (int k = 0; k < remaining; k++) {
                output[byteOffset + k] = (byte) (input[byteOffset + k] ^ keystream[k]);
            }
        }
        return output;
    }

    /**
     * THÍ NGHIỆM B (SO SÁNH JAVA byte[] VS JAVA DirectByteBuffer):
     * Xử lý ChaCha20 In-place trên DirectByteBuffer hoàn toàn bằng mã Java (buffer.get / buffer.put).
     */
    public static void processChaCha20DirectBuffer(ByteBuffer buffer, int length, String pin) {
        if (buffer == null || length <= 0 || length > buffer.capacity() || pin.isEmpty()) {
            throw new IllegalArgumentException("Buffer hoặc độ dài không hợp lệ.");
        }

        int[] key = new int[8];
        int[] nonce = new int[3];
        deriveChaChaContext(pin, key, nonce);

        byte[] keystream = new byte[64];
        int[] workingState = new int[16];
        int totalBlocks = (length + 63) / 64;

        for (int b = 0; b < totalBlocks; b++) {
            int byteOffset = b * 64;
            int remaining = Math.min(64, length - byteOffset);
            generateChaCha20Block(key, nonce, b, keystream, workingState);

            for (int k = 0; k < remaining; k++) {
                int idx = byteOffset + k;
                byte val = (byte) (buffer.get(idx) ^ keystream[k]);
                buffer.put(idx, val);
            }
        }
    }

    /**
     * CHUẨN MẬT MÃ CÓ XÁC THỰC (AEAD): AES-256/GCM/NoPadding + Dẫn xuất khóa PBKDF2WithHmacSHA256 (10,000 vòng + Salt 16-byte).
     * Khắc phục hoàn toàn điểm yếu của SHA-256 trực tiếp và AES-CBC không có xác thực toàn vẹn dữ liệu.
     */
    private static SecretKeySpec deriveAesKeyPbkdf2(String pin, byte[] salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(pin.toCharArray(), salt, PBKDF2_ITERATIONS, 256);
        SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        byte[] keyBytes = factory.generateSecret(spec).getEncoded();
        return new SecretKeySpec(keyBytes, "AES");
    }

    public static byte[] encryptAesGcm(byte[] input, String pin) throws Exception {
        SecureRandom random = new SecureRandom();
        byte[] salt = new byte[SALT_LEN];
        random.nextBytes(salt);

        byte[] iv = new byte[GCM_IV_LEN];
        random.nextBytes(iv);

        SecretKeySpec secretKey = deriveAesKeyPbkdf2(pin, salt);
        Cipher cipher = Cipher.getInstance(AES_GCM_ALGO);
        GCMParameterSpec gcmSpec = new GCMParameterSpec(GCM_TAG_BITS, iv);
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, gcmSpec);

        byte[] encrypted = cipher.doFinal(input);

        // Cấu trúc gói tin AEAD: [16-byte Salt][12-byte IV][Ciphertext + 16-byte AuthTag]
        byte[] finalData = new byte[SALT_LEN + GCM_IV_LEN + encrypted.length];
        System.arraycopy(salt, 0, finalData, 0, SALT_LEN);
        System.arraycopy(iv, 0, finalData, SALT_LEN, GCM_IV_LEN);
        System.arraycopy(encrypted, 0, finalData, SALT_LEN + GCM_IV_LEN, encrypted.length);

        return finalData;
    }

    public static byte[] decryptAesGcm(byte[] input, String pin) throws Exception {
        if (input.length < SALT_LEN + GCM_IV_LEN + 16) {
            throw new IllegalArgumentException("Dữ liệu quá ngắn, không đúng định dạng AES-256-GCM.");
        }

        byte[] salt = Arrays.copyOfRange(input, 0, SALT_LEN);
        byte[] iv = Arrays.copyOfRange(input, SALT_LEN, SALT_LEN + GCM_IV_LEN);
        byte[] ciphertextWithTag = Arrays.copyOfRange(input, SALT_LEN + GCM_IV_LEN, input.length);

        SecretKeySpec secretKey = deriveAesKeyPbkdf2(pin, salt);
        Cipher cipher = Cipher.getInstance(AES_GCM_ALGO);
        GCMParameterSpec gcmSpec = new GCMParameterSpec(GCM_TAG_BITS, iv);
        cipher.init(Cipher.DECRYPT_MODE, secretKey, gcmSpec);

        try {
            return cipher.doFinal(ciphertextWithTag);
        } catch (Exception e) {
            throw new Exception("Xác thực GCM Tag thất bại: Sai mã PIN hoặc tệp tin đã bị can thiệp!", e);
        }
    }
}
