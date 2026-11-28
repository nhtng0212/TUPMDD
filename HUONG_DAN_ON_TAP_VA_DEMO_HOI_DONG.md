# 🎓 CẨM NANG ÔN TẬP KIẾN THỨC, ĐỌC HIỂU CODE & KỊCH BẢN PHẢN BIỆN HỘI ĐỒNG

Tài liệu này được biên soạn riêng để bạn và các thành viên trong nhóm **nắm chắc 100% kiến thức nền tảng, hiểu từng dòng code trong dự án, biết cách thao tác demo trực tiếp và trả lời trôi chảy mọi câu hỏi xoáy của Hội đồng chấm đồ án**.

---

## PHẦN 1: BẢN ĐỒ TƯ DUY — HIỂU BẢN CHẤT ĐỀ TÀI TRONG 3 PHÚT

Khi hội đồng hỏi: *"Đề tài của nhóm em giải quyết vấn đề gì và đóng góp kỹ thuật cốt lõi nằm ở đâu?"*, hãy nhớ **3 trụ cột** sau:

### 1. Tại sao Java/Kotlin thuần túy gặp vấn đề với Dữ liệu lớn (Big Data)?
- Trên Android, mỗi ứng dụng chạy trên một máy ảo **ART (Android Runtime)** và bị giới hạn một vùng nhớ gọi là **Managed Java Heap** (thường chỉ từ 192MB – 512MB tùy máy).
- Khi xử lý file lớn (ví dụ 100MB) bằng Java truyền thống:
  - Đọc file qua `ByteArrayOutputStream` rồi gọi `.toByteArray()` -> Tốn ~100MB đến 200MB trên Java Heap.
  - Đưa mảng `byte[]` vào hàm mã hóa tạo ra mảng kết quả mới -> Tốn thêm 100MB nữa trên Java Heap.
  - Hệ quả: Bộ dọn rác **Garbage Collector (GC)** phải dừng ứng dụng (Stop-the-world GC Pause) để dọn bộ nhớ gây giật lag, hoặc sập ứng dụng ngay lập tức với lỗi **`OutOfMemoryError` (OOM)**.

### 2. Kiến trúc Native C++ (JNI/NDK) giải quyết bài toán đó như thế nào?
- **Về Bộ nhớ (100% Zero-Copy I/O)**:
  - Thay vì đưa dữ liệu vào mảng `byte[]` trên Java Heap, ứng dụng cấp phát **`DirectByteBuffer` (`ByteBuffer.allocateDirect`)** nằm ở vùng nhớ Native RAM ngoài Java Heap.
  - Dùng **`FileChannel`** đọc thẳng dữ liệu từ hệ điều hành vào `DirectByteBuffer`.
  - Khi gọi xuống C++ qua JNI, hàm **`env->GetDirectBufferAddress(buffer)`** lấy trực tiếp địa chỉ con trỏ vật lý (`uint8_t*`) của vùng nhớ đó mà **không sao chép 1 byte nào**.
  - C++ mã hóa **ghi đè trực tiếp tại chỗ (In-place)** rồi ghi thẳng từ `DirectByteBuffer` xuống ổ đĩa qua `FileChannel`. **Mức tăng Java Heap trong suốt quá trình mã hóa gần như bằng 0 MB!**
- **Về Tốc độ CPU (C++17 `-O3` + ARM NEON SIMD + Đa luồng `std::thread`)**:
  - Sử dụng thuật toán mật mã dòng chuẩn quốc tế **ChaCha20 (RFC 8439 - 256-bit ARX)**.
  - Vì ChaCha20 đánh số từng khối 64-byte bằng bộ đếm `blockCounter`, mỗi khối hoàn toàn độc lập nhau. Nhờ đó C++ dùng **`std::thread`** chia đều các khối cho **tất cả các nhân CPU** (4–8 nhân) xử lý song song cùng lúc.
  - Ở bước trộn dòng khóa (XOR 64 bytes), C++ dùng tập lệnh phần cứng **ARM NEON SIMD 128-bit (`<arm_neon.h>`)** xử lý **16 bytes trong 1 lệnh CPU duy nhất** thay vì từng byte một.

### 3. Tại sao kiến trúc Native C++ lại Chống Dịch Ngược (Anti-Reverse Engineering) vượt trội?
- File APK của Java chứa `classes.dex` — mở bằng công cụ **JADX-GUI** là thấy nguyên vẹn 100% code thuật toán (`JavaCryptoEngine.java`).
- Ngược lại, code C++ được biên dịch thành mã máy nhị phân **`libcryptovault_core.so`** và được bảo vệ bởi **5 lớp phòng thủ chiều sâu**:
  1. Tầng Java (`NativeVault.java`) chỉ chứa khai báo hàm `native` rỗng.
  2. **Đăng ký JNI động (`RegisterNatives` trong `JNI_OnLoad`)** + **`-fvisibility=hidden`**: Xóa sạch các tên hàm `Java_com_cryptovault_...` khỏi bảng `.dynsym` của file `.so` (mở IDA Pro / Ghidra không tìm thấy tên hàm mã hóa).
  3. **Strip Debug Symbols (`-s`)** & **R8/ProGuard Obfuscation**.
  4. **Mã hóa chuỗi lúc biên dịch (`constexpr ObfuscatedString`)**: Lệnh `strings` không thể đọc được các chuỗi nhạy cảm trong file `.so`.
  5. **4 tầng Anti-Debug & Anti-Frida lúc chạy (`checkDebuggerAndHooks`)**: Kiểm tra `TracerPid`, `/proc/self/maps`, tên luồng `/proc/self/task/*/comm` (`gum-js-loop`) và cổng mạng `27042` (`:69A2`).

---

## PHẦN 2: HƯỚNG DẪN ĐỌC HIỂU TỪNG FILE CODE QUAN TRỌNG

Khi giảng viên yêu cầu: *"Em mở đoạn code đó ra giải thích cho thầy nghe"*, bạn hãy mở đúng file và chỉ đúng dòng theo chỉ dẫn dưới đây:

### 1. File quan trọng nhất: [`app/src/main/cpp/crypto_engine.cpp`](app/src/main/cpp/crypto_engine.cpp)

| Vị trí dòng code | Tên thành phần | Giải thích ngắn gọn cho Giảng viên |
| :--- | :--- | :--- |
| **Dòng 10 – 15** | `#include <arm_neon.h>` | Kiểm tra kiến trúc chip ARM (`__ARM_NEON` / `__aarch64__`) để nạp thư viện tập lệnh vector phần cứng 128-bit của vi xử lý di động. |
| **Dòng 24 – 46** | `struct ObfuscatedString` & `OBFUSCATE_STR` | Dùng từ khóa `constexpr` của C++17 để trình biên dịch tự mã hóa XOR mọi chuỗi ký tự ngay lúc build. Chuỗi gốc không bao giờ nằm trong file `.so`. |
| **Dòng 56 – 137** | `checkDebuggerAndHooks()` | Hệ thống 4 tầng chống Debug & Frida: (1) Đọc `TracerPid` trong `/proc/self/status`, (2) Quét `/proc/self/maps`, (3) Duyệt `/proc/self/task/*/comm` tìm luồng `gum-js-loop` của Frida, (4) Quét `/proc/net/tcp` tìm cổng `:69A2` (27042). |
| **Dòng 156 – 239** | `chacha20QuarterRound`, `ChaChaContext`, `generateChaCha20Block` | Cài đặt chuẩn mật mã dòng **ChaCha20 (RFC 8439)**: Ma trận 16 từ 32-bit (512-bit), hằng số `"expand 32-byte k"`, khóa 256-bit, bộ đếm khối `blockCounter` và 20 vòng biến đổi ARX (`Add-Rotate-XOR`). |
| **Dòng 247 – 301** | `processChaCha20Range()` | Xử lý các khối 64-byte: Khi bật SIMD (`useSimd = true`), dùng 4 thanh ghi 128-bit `uint8x16_t` với lệnh `vld1q_u8`, `veorq_u8`, `vst1q_u8` để XOR 64 bytes chỉ trong 4 chu kỳ lệnh NEON. Khi tắt SIMD (`useSimd = false`), chạy vòng lặp từng byte để đối chứng Thí nghiệm A & D. |
| **Dòng 309 – 339** | `executeCryptoEngine()` | Điều phối 3 chế độ thí nghiệm: `mode = 0` (1 luồng Scalar), `mode = 1` (1 luồng NEON SIMD), `mode = 2` (Đa luồng `std::thread` chia đều các khối 64-byte cho tất cả nhân CPU + NEON SIMD). |
| **Dòng 345 – 375** | `validateAndProcessBuffer()` | Lấy con trỏ `GetDirectBufferAddress(buffer)` VÀ kiểm tra an toàn **`GetDirectBufferCapacity(buffer) >= length`** để chống tràn bộ nhớ đệm (Buffer Overflow). |
| **Dòng 404 – 431** | `gMethods[]` & `JNI_OnLoad()` | Đăng ký hàm JNI động bằng `env->RegisterNatives(...)`, giúp toàn bộ các hàm C++ ở trên đều được giữ ở trạng thái `static` ẩn danh. |

### 2. File Zero-Copy I/O: [`app/src/main/java/com/cryptovault/local/FileManager.java`](app/src/main/java/com/cryptovault/local/FileManager.java)
- **Hàm `readFileToByteBuffer(Context, Uri)` (Dòng 24 – 60)**:
  - Mở `ParcelFileDescriptor` và lấy `FileChannel`.
  - Lấy kích thước thật qua `channel.size()`.
  - Cấp phát `ByteBuffer.allocateDirect(exactSize)` và gọi `channel.read(directBuffer)` đọc thẳng từ nhân hệ điều hành vào Native RAM.
  - Gọi `directBuffer.flip()` để chốt giới hạn dữ liệu thực tế đã đọc (`limit`).
- **Hàm `writeByteBufferToFile(ByteBuffer, int validLength, File)` (Dòng 66 – 79)**:
  - Kiểm tra `validLength <= buffer.capacity()`, đặt `buffer.position(0)` và `buffer.limit(validLength)` rồi ghi thẳng qua `outChannel.write(buffer)`.

### 3. File Đo RAM Thực tế: [`app/src/main/java/com/cryptovault/local/MemoryProfiler.java`](app/src/main/java/com/cryptovault/local/MemoryProfiler.java)
- Tạo một luồng chạy ngầm `MemoryProfilerSampler` lấy mẫu mỗi `2ms` (`Runtime.getRuntime().totalMemory() - freeMemory()` và `Debug.getNativeHeapAllocatedSize()`).
- Ghi nhận đỉnh bộ nhớ thực tế (`peakJavaHeap - baselineJavaHeap`) trong suốt quá trình Đọc -> Mã hóa -> Ghi, đảm bảo số liệu RAM trung thực 100% từ JVM.

### 4. File Đối chứng Java: [`app_java/src/main/java/com/cryptovault/local/JavaCryptoEngine.java`](app_java/src/main/java/com/cryptovault/local/JavaCryptoEngine.java)
- **Cài đặt cùng thuật toán ChaCha20 (RFC 8439)** giống hệt từng phép toán bit với `crypto_engine.cpp` (file `.vault` mã hóa ở App Java đem sang App C++ giải mã ra lại đúng file gốc 100% và ngược lại!).
- Cung cấp 4 hàm tương ứng với 4 chế độ thí nghiệm trên Java:
  1. `processChaCha20InPlace(byte[] data, String pin)` -> **Thí nghiệm A** (Sửa trực tiếp trên mảng `data`, không tạo mảng mới, đối chứng công bằng 1:1 với C++ 1 luồng Scalar).
  2. `processChaCha20DirectBuffer(ByteBuffer buffer, int length, String pin)` -> **Thí nghiệm B** (Xử lý trên `DirectByteBuffer` bằng lệnh `buffer.get(idx)` và `buffer.put(idx)` của Java).
  3. `processChaCha20Copy(byte[] input, String pin)` -> Tạo mảng `byte[] output = new byte[input.length]` mới trên Java Heap (Minh họa áp lực bộ nhớ và GC).
  4. `encryptAesGcm` / `decryptAesGcm` -> Chuẩn mật mã có xác thực **`AES/GCM/NoPadding`** kết hợp dẫn xuất khóa **`PBKDF2WithHmacSHA256` (10,000 vòng + 16-byte Salt + 12-byte IV + 128-bit Auth Tag)**.

---

## PHẦN 3: KỊCH BẢN DEMO TRỰC TIẾP TRƯỚC HỘI ĐỒNG (10 PHÚT)

### Bước 1: Demo Chống Dịch Ngược trên 2 cửa sổ JADX-GUI (3 phút)
1. Mở song song 2 cửa sổ **JADX-GUI**:
   - **Bên phải**: Mở `app_java-debug.apk` -> Vào `Source code -> com.cryptovault.local -> JavaCryptoEngine`.
     - Chỉ cho thầy cô thấy: Toàn bộ hàm `deriveChaChaContext`, `quarterRound`, hằng số `0x61707865`, hàm `deriveAesKeyPbkdf2` bị lộ 100%.
   - **Bên trái**: Mở `app-debug.apk` -> Vào `Source code -> com.cryptovault.local -> NativeVault`.
     - Chỉ cho thầy cô thấy: Chỉ có các dòng khai báo `public static native ...` rỗng. Toàn bộ thuật toán nằm trong `libcryptovault_core.so` và đã được ẩn symbol bằng `RegisterNatives` + mã hóa chuỗi `constexpr`.

### Bước 2: Demo Bộ Thí nghiệm Đối chứng Tách biến (Ablation Study A, B, C, D, E) trên 2 App (5 phút)
1. **Trên App Pure Java (`CryptoVault Java` - Màu Cam)**:
   - Chọn 1 file dữ liệu lớn (ví dụ 20MB – 50MB).
   - Bấm nút **`"CHẠY TỰ ĐỘNG THÍ NGHIỆM A, B, E (ABLATION)"`**.
   - App sẽ tự động chạy lần lượt 3 cấu hình trên cùng file đó và in bảng tổng hợp ngay trên màn hình Console:
     - **`[TN-A] Java byte[] In-place`**: Đo tốc độ ChaCha20 1 luồng của Java khi xử lý tại chỗ.
     - **`[TN-B] Java DirectByteBuffer`**: Cho thấy trên Java, mặc dù `DirectByteBuffer` không tốn Java Heap nhưng tốc độ xử lý lại bị chậm do phải gọi hàm `buffer.get()/put()` qua từng byte.
     - **`[Heap] Java byte[] Copy`**: Cho thấy lượng `Peak Java Heap` tăng vọt gấp đôi khi cấp phát mảng `output` mới.
2. **Trên App Native C++ (`CryptoVault Local` - Màu Xanh Ngọc)**:
   - Chọn đúng file dữ liệu lớn đó.
   - Bấm nút **`"CHẠY TỰ ĐỘNG THÍ NGHIỆM A, C, D, E (ABLATION)"`**.
   - App sẽ tự động chạy lần lượt 3 cấu hình C++ và in bảng kết quả:
     - **`[TN-A] C++ 1-Thread Scalar`**: So sánh trực tiếp với `[TN-A]` của Java (cùng 1 luồng, cùng In-place, cùng không SIMD) -> Chứng minh mã máy C++ `-O3` nhanh hơn bytecode Java rõ rệt và `Peak Java Heap` chỉ `~0.0 MB`.
     - **`[TN-D] C++ 1-Thread NEON SIMD`**: So sánh với `C++ 1-Thread Scalar` -> Chứng minh tập lệnh vector 128-bit `<arm_neon.h>` giúp tăng tốc ngay trên 1 nhân CPU.
     - **`[TN-C] C++ Multi-Thread + SIMD`**: Kích hoạt toàn bộ nhân CPU (`std::thread`) + NEON SIMD -> Đạt tốc độ xử lý cao nhất (nhanh gấp nhiều lần so với Java) với `Peak Java Heap = +0.00 MB`.

### Bước 3: Demo Tính năng Két sắt, Giải mã Khôi phục File gốc & Lịch sử Room DB (2 phút)
- Chuyển sang tab **Két sắt**: Xem các file `.vault` đã mã hóa, xem dung lượng, chia sẻ hoặc xóa.
- Chọn một file `.vault`, nhập mã PIN và bấm **Giải mã**: Chứng minh file sau giải mã khôi phục đúng định dạng gốc và mở xem bình thường.
- Chuyển sang tab **Lịch sử**: Xem danh sách toàn bộ các lần chạy thực nghiệm đã được lưu vào SQLite qua **Room Database**.

---

## PHẦN 4: BỘ CÂU HỎI PHẢN BIỆN CHUYÊN SÂU & CÂU TRẢ LỜI MẪU

### Câu 1: *"Trước đây nếu dùng phép XOR đơn giản thì không an toàn, hiện tại nhóm em dùng thuật toán gì để đảm bảo cả tốc độ lẫn độ an toàn mật mã học?"*
- **Trả lời**:
  > "Thưa thầy/cô, nhóm em sử dụng thuật toán mật mã dòng chuẩn quốc tế **ChaCha20 (RFC 8439)** với khóa 256-bit ở cả tầng C++ và Java, đồng thời ở bản Java nhóm em trang bị thêm chuẩn mã hóa có xác thực **AES-256-GCM kết hợp dẫn xuất khóa PBKDF2-HMAC-SHA256 (10,000 vòng + Salt 16-byte)**. ChaCha20 là thuật toán được Google lựa chọn làm chuẩn mã hóa trong TLS 1.3 và Android vì dựa trên cấu trúc **ARX (Add-Rotate-XOR 32-bit)** vừa đạt độ an toàn mật mã hiện đại, vừa cho phép chia khối độc lập theo `blockCounter` để xử lý đa luồng (`std::thread`) và vector hóa bằng tập lệnh **ARM NEON SIMD**."

### Câu 2: *"Làm sao em chắc chắn rằng khi truyền `DirectByteBuffer` xuống C++ sẽ không xảy ra lỗi ghi tràn bộ nhớ (Buffer Overflow) nếu tham số `length` truyền vào bị sai?"*
- **Trả lời**:
  > "Thưa thầy/cô, nhóm em kiểm soát chặt chẽ ở cả 2 đầu:
  > 1. Ở tầng Java (`FileManager` và `HomeFragment`), sau khi đọc `FileChannel` vào `DirectByteBuffer` và gọi `flip()`, nhóm em lấy kích thước dữ liệu hợp lệ qua `byteBuffer.remaining()` (tức `limit` thực tế đã đọc), chứ không dùng `capacity()`.
  > 2. Ở tầng C++ (`validateAndProcessBuffer` trong `crypto_engine.cpp`), trước khi chạm vào con trỏ `dataPtr`, nhóm em gọi hàm JNI **`env->GetDirectBufferCapacity(buffer)`** và kiểm tra điều kiện `if (dataPtr == nullptr || capacity < length) return false;`. Nhờ đó ngăn chặn tuyệt đối mọi nguy cơ đọc hoặc ghi vượt quá vùng nhớ thực của `DirectByteBuffer`."

### Câu 3: *"Khi phiên bản Native C++ chạy nhanh hơn phiên bản Java, làm sao em biết nó nhanh hơn là nhờ ngôn ngữ C++, nhờ SIMD hay nhờ Đa luồng?"*
- **Trả lời**:
  > "Thưa thầy/cô, để trả lời chính xác câu hỏi này, nhóm em đã thiết kế **Bộ thí nghiệm đối chứng tách biến (Ablation Study gồm các thí nghiệm A, B, C, D, E)** ngay trên ứng dụng:
  > - **Thí nghiệm A** giữ nguyên 1 luồng, xử lý In-place và tắt SIMD ở cả Java và C++ để đo thuần túy mức cải thiện của trình biên dịch C++ so với máy ảo ART.
  > - **Thí nghiệm B** so sánh `byte[]` và `DirectByteBuffer` ngay trong Java để tách biệt tác động của vùng nhớ.
  > - **Thí nghiệm D** giữ nguyên 1 luồng C++ và bật **ARM NEON SIMD (`<arm_neon.h>`)** để đo mức đóng góp của tập lệnh vector 128-bit.
  > - **Thí nghiệm C** giữ nguyên C++ SIMD và bật **Đa luồng (`std::thread`)** trên toàn bộ nhân CPU để đo hệ số tăng tốc đa nhân."

### Câu 4: *"Thông số RAM (`Peak Java Heap`) hiển thị trên màn hình được đo như thế nào? Có dùng công thức giả định không?"*
- **Trả lời**:
  > "Thưa thầy/cô, hoàn toàn không dùng công thức giả định. Nhóm em viết lớp `MemoryProfiler.java` khởi chạy một luồng lấy mẫu độc lập (`Sampling Thread`) với chu kỳ **2 mili-giây/lần** xuyên suốt quá trình Đọc, Mã hóa và Ghi file. Luồng này liên tục đo `Runtime.getRuntime().totalMemory() - freeMemory()` và `Debug.getNativeHeapAllocatedSize()` để bắt chính xác đỉnh bộ nhớ thực tế (`peakJavaHeap - baselineJavaHeap`) phát sinh trong phiên chạy."
