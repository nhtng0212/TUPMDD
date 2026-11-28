# CryptoVault Local — Tối ưu tốc độ xử lý dữ liệu lớn và chống dịch ngược (Reverse Engineering) ứng dụng di động bằng kiến trúc Native C++ (JNI/NDK)

**Đề tài môn học**: Tối ưu phần mềm di động (Mobile Software Optimization)  
**Mô hình thực nghiệm**: Hệ thống 2 ứng dụng Android đối chứng độc lập (`:app` Native C++17 NDK vs `:app_java` Pure Java JVM/ART) kèm **Bộ Thí nghiệm Đối chứng Tách biến (Ablation Study A, B, C, D, E)**.

---

## 1. Tổng quan & Mục tiêu Đề tài

Khi xử lý các tệp dữ liệu lớn (Big Data / Large Files từ vài chục MB đến hàng trăm MB như video, tài liệu, bản sao lưu) kết hợp với yêu cầu bảo mật thuật toán trên thiết bị di động Android, kiến trúc lập trình thuần Java/Kotlin trên máy ảo **ART/JVM** bộc lộ **3 hạn chế lớn**:

1. **Nút thắt bộ nhớ & Garbage Collection (Memory Pressure & OOM)**:
   - Mọi mảng `byte[]` trong Java đều được cấp phát trên **Managed Java Heap** (vùng nhớ bị giới hạn nghiêm ngặt bởi hệ điều hành Android cho mỗi tiến trình ứng dụng).
   - Quá trình đọc file (`ByteArrayOutputStream`), biến đổi mật mã (`Cipher.doFinal()` hoặc cấp phát mảng kết quả `new byte[length]`) liên tục nhân bản các vùng nhớ hàng trăm MB, kích hoạt **Garbage Collector (GC Pause)** làm khựng giao diện (UI Jank) hoặc gây sập ứng dụng với lỗi **`java.lang.OutOfMemoryError` (OOM)**.
2. **Giới hạn tốc độ tính toán CPU trên tầng Máy ảo**:
   - Các vòng lặp xử lý hàng trăm triệu byte trên bytecode Java chịu chi phí kiểm tra biên mảng (`Array Bounds Checking`), thiếu khả năng can thiệp sâu vào bộ lập lịch đa nhân phần cứng và không thể gọi trực tiếp tập lệnh vector phần cứng 128-bit **ARM NEON SIMD (`<arm_neon.h>`)**.
3. **Rủi ro bị Dịch ngược hoàn toàn mã nguồn (Reverse Engineering Vulnerability)**:
   - Tệp thực thi `.dex` (Dalvik Executable) trong gói `.apk` chứa rất nhiều siêu dữ liệu (metadata). Chỉ với công cụ miễn phí như **JADX-GUI**, kẻ tấn công có thể khôi phục gần như **100% mã nguồn Java gốc** chỉ trong vài giây, làm lộ hoàn toàn thuật toán mã hóa, logic dẫn xuất khóa và cấu trúc dữ liệu.

### Giải pháp của dự án (`CryptoVault Local`)

Dự án xây dựng một hệ thống **Két sắt mã hóa tệp tin cục bộ (CryptoVault Local)** gồm **2 ứng dụng Android độc lập trong cùng một Workspace** để thực nghiệm, đo lường (Benchmark) và đối chứng khoa học theo phương pháp **Tách biến (Ablation Study)**:

| Tiêu chí so sánh | Module `:app` (Kiến trúc Native C++17 NDK/JNI) | Module `:app_java` (Kiến trúc Pure Java truyền thống) |
| :--- | :--- | :--- |
| **Tên ứng dụng** | **CryptoVault Local** (`com.cryptovault.local`) | **CryptoVault Java** (`com.cryptovault.local.java`) |
| **Giao diện nhận diện** | Cyber Emerald Dark Theme (`NDK C++17 -O3`) | Cyber Amber Dark Theme (`JVM / ART`) |
| **Thuật toán mật mã** | **ChaCha20 Stream Cipher (Chuẩn quốc tế RFC 8439 - 256-bit ARX)** với KDF 20 vòng trộn trạng thái. | **ChaCha20 (RFC 8439) đồng nhất 100% đến từng bit với C++**, kèm chế độ **AES-256/GCM/NoPadding + PBKDF2-HMAC-SHA256**. |
| **Cơ chế Đọc/Ghi I/O** | **100% Pure Zero-Copy I/O**: `ParcelFileDescriptor` + `FileChannel` đọc/ghi trực tiếp vào `DirectByteBuffer` (hoàn toàn không có nhánh fallback `byte[]`). | Hỗ trợ cả **Managed Heap Copy** (`ByteArrayOutputStream` -> `byte[]`) và **`FileChannel` -> `DirectByteBuffer`** (phục vụ Thí nghiệm B). |
| **Kiểm tra an toàn bộ nhớ** | Kiểm tra chặt `GetDirectBufferCapacity(buffer) >= length` ở C++ và dùng `byteBuffer.remaining()` / `limit()` ở Java để chống tràn bộ nhớ (Buffer Overflow). | Kiểm tra biên mảng và giới hạn `DirectByteBuffer` ở tầng Java. |
| **Tối ưu hóa CPU & SIMD** | Hỗ trợ 3 chế độ tách biến: **(1) 1-Thread Scalar**, **(2) 1-Thread ARM NEON SIMD (`<arm_neon.h>`, `vld1q_u8`, `veorq_u8`, `vst1q_u8`)**, **(3) Multi-Thread (`std::thread`) + ARM NEON SIMD**. | Hỗ trợ 4 chế độ: **(1) `byte[]` In-place 1-Thread**, **(2) `DirectByteBuffer` 1-Thread**, **(3) `byte[]` Copy mảng mới**, **(4) `AES-256-GCM`**. |
| **Đo lường RAM thực tế** | **`MemoryProfiler` (Sampling Thread 2ms/lần)**: Đo trực tiếp `Peak Java Heap` & `Peak Native Heap` thực tế từ `Runtime` và `Debug.getNativeHeapAllocatedSize()`. | **`MemoryProfiler` (Sampling Thread 2ms/lần)**: Đo trực tiếp `Peak Java Heap` thực tế trong suốt vòng đời chạy, không dùng công thức ước lượng giả định. |
| **Chống dịch ngược** | Mã máy `.so` + **`RegisterNatives` (`JNI_OnLoad`)** ẩn tên hàm JNI + **`-fvisibility=hidden`** + Strip (`-s`) + **Mã hóa chuỗi `constexpr` C++17** + **4 tầng Anti-Debug/Anti-Frida (`TracerPid`, `/proc/self/maps`, `/proc/self/task/*/comm`, Port `27042`)** + **R8/ProGuard**. | Mã bytecode nằm trong `classes.dex`, lộ toàn bộ class `JavaCryptoEngine` khi mở bằng JADX-GUI. |

---

## 2. Thiết kế Bộ Thí nghiệm Đối chứng Tách biến (Ablation Study: A, B, C, D, E)

Để đảm bảo **tính công bằng tuyệt đối về mặt khoa học** (xác định chính xác từng yếu tố đóng góp bao nhiêu % vào mức cải thiện hiệu năng và bộ nhớ), dự án thiết kế **5 Thí nghiệm đối chứng tách biến** có thể chọn chạy từng chế độ hoặc bấm nút **"CHẠY TỰ ĐỘNG THÍ NGHIỆM (ABLATION)"** ngay trên màn hình chính:

| Mã Thí nghiệm | Biến số được cô lập để so sánh | Cấu hình Đối chứng 1 | Cấu hình Đối chứng 2 | Câu trả lời Khoa học rút ra |
| :--- | :--- | :--- | :--- | :--- |
| **Thí nghiệm A** | **Ngôn ngữ & Trình biên dịch thuần túy** (Cố định: Cùng thuật toán ChaCha20, cùng 1 luồng, cùng xử lý In-place, cùng không dùng SIMD) | `Java byte[] In-place` (1 Thread, Scalar) | `C++ DirectBuffer` (1 Thread, Scalar - `MODE_SINGLE_THREAD_SCALAR`) | Đo mức chênh lệch tốc độ thuần túy giữa **mã máy C++ (`-O3`)** và **bytecode Java trên ART** khi chạy cùng 1 công thức toán học trên 1 nhân CPU. |
| **Thí nghiệm B** | **Cơ chế vùng nhớ ngay trên Java** (Cố định: Cùng ngôn ngữ Java, cùng thuật toán ChaCha20, cùng 1 luồng) | `Java byte[] In-place` (Managed Java Heap) | `Java DirectByteBuffer` (Đọc `FileChannel`, xử lý bằng `buffer.get/put` trong Java) | Chứng minh trên Java: Dùng `DirectByteBuffer` giảm được `Java Heap RAM` xuống ~0 MB nhưng việc gọi `buffer.get(i)/put(i)` từ Java qua ranh giới JNI từng byte lại chậm hơn truy cập con trỏ trực tiếp trong C++. |
| **Thí nghiệm C** | **Hiệu quả của Đa luồng phần cứng (`std::thread`)** (Cố định: Cùng C++, cùng ChaCha20, cùng bật ARM NEON SIMD) | `C++ 1-Thread + ARM NEON SIMD` (`MODE_SINGLE_THREAD_SIMD`) | `C++ Multi-Thread + ARM NEON SIMD` (`MODE_MULTI_THREAD_SIMD` - tất cả nhân CPU) | Đo hệ số tăng tốc (**Speedup Factor**) khi chia các khối Counter 64-byte của ChaCha20 cho 4–8 nhân CPU xử lý song song không khóa (Lock-free). |
| **Thí nghiệm D** | **Hiệu quả của Vector hóa Phần cứng ARM NEON SIMD** (Cố định: Cùng C++, cùng 1 luồng duy nhất) | `C++ 1-Thread Scalar` (XOR tuần tự từng byte `uint8_t`) | `C++ 1-Thread ARM NEON SIMD` (Dùng thanh ghi 128-bit `uint8x16_t` xử lý 16 bytes/lệnh) | Đo mức tăng tốc của tập lệnh vector phần cứng `<arm_neon.h>` (`vld1q_u8`, `veorq_u8`, `vst1q_u8`) so với vòng lặp vô hướng thông thường. |
| **Thí nghiệm E** | **Đánh giá Toàn trình End-to-End I/O & Memory** | Tách bạch 3 pha: **Read I/O (`ms`)** + **Crypto Engine (`ms` & `MB/s`)** + **Write I/O (`ms`)** + **Peak Heap RAM (`+MB`)** | So sánh giữa `FileChannel` Zero-Copy và `ByteArrayOutputStream` | Chứng minh lợi ích kép ở cả khâu đọc/ghi I/O không qua Heap và khâu xử lý thuật toán. |

---

## 3. Cấu trúc Thư mục & Thứ tự Đọc hiểu Mã nguồn

```text
TUPMDD/
├── settings.gradle                             # Khai báo 2 module: ':app' và ':app_java'
├── README.md                                   # Tài liệu tổng quan dự án & kiến trúc
├── HUONG_DAN_ON_TAP_VA_DEMO_HOI_DONG.md        # Cẩm nang học kiến thức, giải thích code & hỏi đáp bảo vệ
├── BAO_CAO_DO_AN_CRYPTOVAULT_LOCAL.docx        # Báo cáo Word học thuật 5 chương
│
├── app/                                        # [APP 1] PHIÊN BẢN TỐI ƯU NATIVE C++ (NDK/JNI)
│   ├── build.gradle                            # Cấu hình CMake, cờ C++17 -O3, bật R8 minifyEnabled
│   ├── proguard-rules.pro                      # Luật làm rối mã Java (R8 Obfuscation)
│   └── src/main/
│       ├── cpp/
│       │   ├── CMakeLists.txt                  # Cấu hình biên dịch thư viện libcryptovault_core.so
│       │   └── crypto_engine.cpp               # [TRỌNG TÂM] ChaCha20, ARM NEON SIMD, Đa luồng, 4-Layer Anti-Frida
│       ├── java/com/cryptovault/local/
│       │   ├── NativeVault.java                # Cầu nối JNI (Khai báo các hàm native & hằng số Mode thí nghiệm)
│       │   ├── FileManager.java                # 100% Pure Zero-Copy I/O qua FileChannel & DirectByteBuffer
│       │   ├── MemoryProfiler.java             # Luồng lấy mẫu Peak Java/Native Heap thực tế mỗi 2ms
│       │   ├── MainActivity.java               # Xác thực vân tay BiometricPrompt & điều hướng BottomNav
│       │   ├── db/                             # Room Database (AppDatabase, HistoryDao, HistoryEntity)
│       │   └── ui/                             # Giao diện 3 tab: HomeFragment, VaultFragment, HistoryFragment
│       └── res/                                # Layout XML, Theme Cyber Emerald Dark
│
└── app_java/                                   # [APP 2] PHIÊN BẢN ĐỐI CHỨNG PURE JAVA
    ├── build.gradle                            # Cấu hình thuần Java (Không có NDK/CMake)
    └── src/main/
        ├── java/com/cryptovault/local/
        │   ├── JavaCryptoEngine.java           # [ĐỐI CHỨNG] ChaCha20 (In-place, Copy, DirectBuffer) & AES-256-GCM
        │   ├── FileManager.java                # Đọc/ghi file qua ByteArrayOutputStream & DirectByteBuffer
        │   ├── MemoryProfiler.java             # Luồng lấy mẫu Peak Java Heap thực tế mỗi 2ms
        │   ├── MainActivity.java               # Xác thực vân tay & điều hướng
        │   ├── db/                             # Room Database lưu lịch sử Benchmark của bản Java
        │   └── ui/                             # Giao diện 3 tab: HomeFragment, VaultFragment, HistoryFragment
        └── res/                                # Layout XML, Theme Cyber Amber Dark
```

```mermaid
flowchart LR
    A["Bộ nhớ Flash (File gốc)"] -->|"FileChannel.read() (100% Zero-Copy)"| B["DirectByteBuffer (Native RAM)"]
    B <-->|"GetDirectBufferAddress() + GetDirectBufferCapacity()"| C["C++17 ChaCha20 Engine (std::thread + ARM NEON SIMD)"]
    B -->|"FileChannel.write() (validDataSize)"| D["Két sắt (.vault)"]
```

---

## 4. Phân tích Chuyên sâu 4 Trụ cột Kỹ thuật Mới

### 4.1. Thuật toán Mật mã dòng ChaCha20 (RFC 8439) & Khả năng Chia luồng Độc lập (Counter-based Parallelism)
- Khác với `AES-CBC` (mỗi khối sau phải chờ khối trước mã hóa xong nên không thể chia luồng khi mã hóa) và khác với phép `XOR` đơn giản (không an toàn mật mã), **ChaCha20 (RFC 8439)** tạo ra dòng khóa 64-byte (512-bit) từ một ma trận trạng thái $4 \times 4$ từ 32-bit (`uint32_t state[16]`):
  - 4 từ đầu (`state[0..3]`): Hằng số chuẩn `"expand 32-byte k"` (`0x61707865`, `0x3320646e`, `0x79622d32`, `0x6b206574`).
  - 8 từ tiếp theo (`state[4..11]`): Khóa bí mật 256-bit (32 bytes) được dẫn xuất từ mã PIN qua 20 vòng trộn ARX KDF.
  - Từ thứ 12 (`state[12]`): **Chỉ số khối 32-bit (`blockCounter`)**.
  - 3 từ cuối (`state[13..15]`): Nonce 96-bit.
- Nhờ có `blockCounter`, khối thứ $b$ (tại địa chỉ byte `b * 64`) hoàn toàn độc lập với khối thứ $b-1$. Do đó, C++ có thể chia tệp tin 100MB thành 8 phần cho 8 nhân CPU chạy đồng thời mà kết quả đầu ra vẫn **giống hệt đến từng bit** so với khi chạy 1 luồng trên C++ hoặc 1 luồng trên Java!

### 4.2. Bằng chứng Tập lệnh Phần cứng ARM NEON SIMD (`<arm_neon.h>`)
- Trong `app/src/main/cpp/crypto_engine.cpp`, khi biên dịch cho kiến trúc ARM (`arm64-v8a` / `armeabi-v7a`), macro `HAS_ARM_NEON` được kích hoạt và gọi trực tiếp các hàm nội tại phần cứng (Hardware Intrinsics) trên thanh ghi vector 128-bit (`uint8x16_t`):
  ```cpp
  uint8x16_t d0 = vld1q_u8(ptr + 0);       // Nạp 16 bytes dữ liệu vào thanh ghi NEON 128-bit
  uint8x16_t k0 = vld1q_u8(keystream + 0); // Nạp 16 bytes dòng khóa ChaCha20
  vst1q_u8(ptr + 0, veorq_u8(d0, k0));     // Thực hiện XOR 16 bytes trong 1 chu kỳ lệnh và ghi trả về RAM
  ```

### 4.3. Kiểm tra An toàn Biên Bộ nhớ (DirectByteBuffer Bounds Validation)
- Ở tầng C++ (`validateAndProcessBuffer` trong `crypto_engine.cpp`):
  ```cpp
  auto *dataPtr = static_cast<uint8_t *>(env->GetDirectBufferAddress(buffer));
  jlong capacity = env->GetDirectBufferCapacity(buffer);
  if (dataPtr == nullptr || capacity < static_cast<jlong>(length)) {
      return false; // Ngăn chặn tuyệt đối lỗi đọc/ghi tràn bộ nhớ (Out-of-bounds access)
  }
  ```
- Ở tầng Java (`HomeFragment.java` & `FileManager.java`):
  Sau khi đọc từ `FileChannel` và gọi `directBuffer.flip()`, kích thước dữ liệu hợp lệ luôn được lấy qua `int validDataSize = byteBuffer.remaining();` (tức `limit`), và khi ghi ra tệp luôn khóa `buffer.limit(validLength)` trước khi `outChannel.write(buffer)`.

### 4.4. Hệ thống Chống Dịch Ngược & Anti-Frida 4 Tầng
1. **Ẩn danh sách hàm JNI (`RegisterNatives` trong `JNI_OnLoad`) + `-fvisibility=hidden` + Strip (`-s`)**: Xóa sạch các symbol `Java_com_cryptovault_...` khỏi bảng `.dynsym`.
2. **Mã hóa chuỗi tại thời điểm biên dịch (`constexpr ObfuscatedString`)**: Toàn bộ đường dẫn hệ thống và chữ ký nhận diện bị mã hóa XOR ngay lúc compile.
3. **4 tầng phát hiện Debugger & Dynamic Hooking (`checkDebuggerAndHooks()`)**:
   - **Tầng 1**: Đọc `/proc/self/status` kiểm tra `TracerPid != 0` (phát hiện `gdb`, `lldb`, `IDA Pro`).
   - **Tầng 2**: Quét `/proc/self/maps` tìm các vùng nhớ chứa `frida`, `gadget`, `xposed`, `substrate`.
   - **Tầng 3**: Duyệt toàn bộ thư mục `/proc/self/task/<tid>/comm` để bắt tên luồng đặc trưng của Frida (`gum-js-loop`, `pool-frida`) ngay cả khi kẻ tấn công đã đổi tên file `.so`.
   - **Tầng 4**: Quét bảng kết nối mạng `/proc/net/tcp` tìm cổng mặc định của `frida-server` (`27042` -> `:69A2` ở dạng Hex).

---

## 5. Hướng dẫn Build & Kiểm thử Nhanh

- **Build cả 2 APK Debug**:
  ```powershell
  .\gradlew.bat :app:assembleDebug :app_java:assembleDebug
  ```
- **Đường dẫn 2 file APK**:
  - Bản Native C++: `app/build/outputs/apk/debug/app-debug.apk`
  - Bản Pure Java: `app_java/build/outputs/apk/debug/app_java-debug.apk`
- **Tài liệu ôn tập để thuyết trình và trả lời phản biện hội đồng**: Xem chi tiết tại file [`HUONG_DAN_ON_TAP_VA_DEMO_HOI_DONG.md`](HUONG_DAN_ON_TAP_VA_DEMO_HOI_DONG.md).
