package com.cryptovault.local;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.Locale;

public class FileManager {

    /**
     * CHUẨN 100% ZERO-COPY I/O (DirectByteBuffer + FileChannel):
     * Đọc trực tiếp dữ liệu từ FileChannel của hệ điều hành thẳng vào vùng nhớ Native (DirectByteBuffer).
     * Đã loại bỏ hoàn toàn mọi nhánh fallback sử dụng mảng byte[] trung gian trên Java Heap.
     */
    public static ByteBuffer readFileToByteBuffer(Context context, Uri uri) throws IOException {
        try (ParcelFileDescriptor pfd = context.getContentResolver().openFileDescriptor(uri, "r")) {
            if (pfd == null) {
                throw new IOException("ContentResolver trả về ParcelFileDescriptor null.");
            }
            try (FileInputStream fis = new FileInputStream(pfd.getFileDescriptor());
                 FileChannel channel = fis.getChannel()) {

                long fileSize = channel.size();
                if (fileSize <= 0) {
                    fileSize = pfd.getStatSize();
                }
                if (fileSize <= 0) {
                    fileSize = getFileSize(context, uri);
                }
                if (fileSize <= 0) {
                    throw new IOException("Tệp tin rỗng hoặc không xác định được kích thước FileChannel.");
                }
                if (fileSize > Integer.MAX_VALUE) {
                    throw new IOException("Kích thước tệp vượt quá giới hạn DirectByteBuffer đơn (2GB).");
                }

                int exactSize = (int) fileSize;
                ByteBuffer directBuffer = ByteBuffer.allocateDirect(exactSize);
                while (directBuffer.hasRemaining()) {
                    int bytesRead = channel.read(directBuffer);
                    if (bytesRead == -1) {
                        break;
                    }
                }
                // Đặt limit = số byte thực tế đã đọc và đưa position về 0
                directBuffer.flip();
                return directBuffer;
            }
        }
    }

    /**
     * CHUẨN 100% ZERO-COPY WRITE (DirectByteBuffer + FileChannel):
     * Ghi chính xác vùng dữ liệu hợp lệ [0 .. limit) từ DirectByteBuffer xuống ổ đĩa qua FileChannel.
     */
    public static void writeByteBufferToFile(ByteBuffer buffer, int validLength, File outputFile) throws IOException {
        if (validLength < 0 || validLength > buffer.capacity()) {
            throw new IllegalArgumentException("Độ dài ghi không hợp lệ so với dung lượng DirectByteBuffer.");
        }
        buffer.position(0);
        buffer.limit(validLength);
        try (FileOutputStream fos = new FileOutputStream(outputFile);
             FileChannel outChannel = fos.getChannel()) {
            while (buffer.hasRemaining()) {
                outChannel.write(buffer);
            }
            outChannel.force(true);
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
            try (AssetFileDescriptor afd = context.getContentResolver().openAssetFileDescriptor(uri, "r")) {
                if (afd != null && afd.getLength() > 0) {
                    return afd.getLength();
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
