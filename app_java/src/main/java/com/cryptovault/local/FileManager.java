package com.cryptovault.local;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

public class FileManager {

    /**
     * Đọc toàn bộ nội dung file từ Uri vào mảng byte trên Java Heap.
     * Lưu ý: Cách này đưa toàn bộ file vào bộ nhớ Managed Heap (byte[])
     * để làm rõ nút thắt cổ chai về memory (OOM, GC Pause) khi xử lý bằng Pure Java so với Native C++.
     */
    public static byte[] readFileToByteArray(Context context, Uri uri) throws IOException {
        try (InputStream inputStream = context.getContentResolver().openInputStream(uri)) {
            if (inputStream == null) {
                throw new IOException("Không thể mở file.");
            }

            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            int nRead;
            byte[] data = new byte[16384]; // Chunk 16KB

            while ((nRead = inputStream.read(data, 0, data.length)) != -1) {
                buffer.write(data, 0, nRead);
            }

            buffer.flush();
            return buffer.toByteArray();
        }
    }

    /**
     * Ghi mảng byte ra file.
     */
    public static void writeByteArrayToFile(byte[] data, File outputFile) throws IOException {
        try (FileOutputStream fos = new FileOutputStream(outputFile)) {
            fos.write(data);
            fos.flush();
        }
    }

    public static String getFileName(Context context, Uri uri) {
        String result = null;
        if ("content".equals(uri.getScheme())) {
            try (Cursor cursor = context.getContentResolver().query(uri, null, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (index != -1) result = cursor.getString(index);
                }
            } catch (Exception ignored) {
            }
        }
        if (result == null) {
            result = uri.getPath();
            if (result != null) {
                int cut = result.lastIndexOf('/');
                if (cut != -1) result = result.substring(cut + 1);
            }
        }
        return result != null ? result : "unknown_file";
    }

    public static long getFileSize(Context context, Uri uri) {
        if ("content".equals(uri.getScheme())) {
            try (Cursor cursor = context.getContentResolver().query(uri, null, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE);
                    if (sizeIndex != -1 && !cursor.isNull(sizeIndex)) {
                        return cursor.getLong(sizeIndex);
                    }
                }
            } catch (Exception ignored) {
            }
        } else if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
            return new File(uri.getPath()).length();
        }
        return -1;
    }

    public static String formatFileSize(long bytes) {
        if (bytes < 0) return "Không rõ";
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(Locale.US, "%.2f MB", mb);
        double gb = mb / 1024.0;
        return String.format(Locale.US, "%.2f GB", gb);
    }

    public static String resolveOutputFileName(String inputFileName, boolean isEncrypt) {
        if (isEncrypt) {
            if (inputFileName.endsWith(".vault")) {
                return inputFileName;
            }
            return inputFileName + ".vault";
        } else {
            if (inputFileName.endsWith(".vault")) {
                String restored = inputFileName.substring(0, inputFileName.length() - ".vault".length());
                return "decrypted_" + restored;
            }
            int dotIndex = inputFileName.lastIndexOf('.');
            if (dotIndex > 0) {
                return inputFileName.substring(0, dotIndex) + "_decrypted" + inputFileName.substring(dotIndex);
            }
            return inputFileName + "_decrypted";
        }
    }
}
