package com.cryptovault.local.db;

import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "history_table")
public class HistoryEntity {
    @PrimaryKey(autoGenerate = true)
    public int id;

    public String operationName;     // Ví dụ: "MÃ HÓA (NATIVE C++)"
    public String fileName;
    public long fileSizeBytes;       // Dung lượng file (Bytes)
    public long readTimeMs;          // Thời gian đọc I/O (ms)
    public long cryptoTimeMs;        // Thời gian thuật toán (ms)
    public long writeTimeMs;         // Thời gian ghi I/O (ms)
    public long processingTimeMs;    // Tổng thời gian (ms)
    public double throughputMBps;    // Tốc độ xử lý thuật toán (MB/s)
    public double memoryDeltaMB;     // Mức tăng RAM Java/Native Heap (MB)
    public long timestamp;

    public HistoryEntity(String operationName, String fileName, long fileSizeBytes,
                         long readTimeMs, long cryptoTimeMs, long writeTimeMs,
                         long processingTimeMs, double throughputMBps, double memoryDeltaMB,
                         long timestamp) {
        this.operationName = operationName;
        this.fileName = fileName;
        this.fileSizeBytes = fileSizeBytes;
        this.readTimeMs = readTimeMs;
        this.cryptoTimeMs = cryptoTimeMs;
        this.writeTimeMs = writeTimeMs;
        this.processingTimeMs = processingTimeMs;
        this.throughputMBps = throughputMBps;
        this.memoryDeltaMB = memoryDeltaMB;
        this.timestamp = timestamp;
    }
}
