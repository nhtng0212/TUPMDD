package com.cryptovault.local;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.Locale;

public class FileManager {

    /**
     * Đọc toàn bộ nội dung file từ Uri vào mảng byte (Dùng cho Pure Java).
     * Đưa toàn bộ dữ liệu lên Java Heap (byte[]), dễ gây áp lực lên Garbage Collector và OOM với file lớn.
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
     * CHUẨN 100% ZERO-COPY I/O (DirectByteBuffer + FileChannel):
     * Đọc trực tiếp dữ liệu từ FileDescriptor qua FileChannel thẳng vào vùng nhớ Native (DirectByteBuffer)
     * mà KHÔNG cấp phát bất kỳ mảng byte[] trung gian nào trên Java Heap.
     */
    public static ByteBuffer readFileToByteBuffer(Context context, Uri uri) throws IOException {
        try (ParcelFileDescriptor pfd = context.getContentResolver().openFileDescriptor(uri, "r")) {
            if (pfd != null && pfd.getStatSize() > 0) {
                long fileSize = pfd.getStatSize();
                if (fileSize > Integer.MAX_VALUE) {
                    throw new IOException("Kích thước file vượt quá giới hạn Buffer đơn (2GB).");
                }
                int size = (int) fileSize;
                ByteBuffer directBuffer = ByteBuffer.allocateDirect(size);
                try (FileInputStream fis = new FileInputStream(pfd.getFileDescriptor());
                     FileChannel channel = fis.getChannel()) {
                    while (directBuffer.hasRemaining()) {
                        int read = channel.read(directBuffer);
                        if (read == -1) break;
                    }
                }
                directBuffer.flip();
                return directBuffer;
            }
        } catch (Exception ignored) {
            // Fallback nếu URI provider không hỗ trợ openFileDescriptor hoặc getStatSize()
        }

        // Fallback cho các ContentProvider đặc biệt không trả về statSize
        long queriedSize = getFileSize(context, uri);
        if (queriedSize > 0 && queriedSize <= Integer.MAX_VALUE) {
            ByteBuffer directBuffer = ByteBuffer.allocateDirect((int) queriedSize);
            try (InputStream is = context.getContentResolver().openInputStream(uri)) {
                if (is == null) throw new IOException("Không thể mở file.");
                byte[] chunk = new byte[65536]; // Chỉ dùng buffer tĩnh 64KB
                int nRead;
                while ((nRead = is.read(chunk)) != -1) {
                    directBuffer.put(chunk, 0, nRead);
                }
            }
            directBuffer.flip();
            return directBuffer;
        }

        // Fallback cuối cùng nếu không biết trước kích thước file
        byte[] resultBytes = readFileToByteArray(context, uri);
        ByteBuffer byteBuffer = ByteBuffer.allocateDirect(resultBytes.length);
        byteBuffer.put(resultBytes);
        byteBuffer.flip();
        return byteBuffer;
    }

    /**
     * Ghi mảng byte ra file (Dùng cho Pure Java).
     */
    public static void writeByteArrayToFile(byte[] data, File outputFile) throws IOException {
        try (FileOutputStream fos = new FileOutputStream(outputFile)) {
            fos.write(data);
            fos.flush();
        }
    }

    /**
     * CHUẨN 100% ZERO-COPY WRITE (DirectByteBuffer + FileChannel):
     * Ghi thẳng từ vùng nhớ Native (DirectByteBuffer) xuống ổ đĩa thông qua FileChannel
     * mà KHÔNG cần copy ngược ra mảng byte[] trên Java Heap.
     */
    public static void writeByteBufferToFile(ByteBuffer buffer, File outputFile) throws IOException {
        buffer.position(0);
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

    /**
     * Khôi phục đúng tên file gốc khi giải mã (tránh lỗi luôn nối _dec.bin làm hỏng định dạng file).
     */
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
