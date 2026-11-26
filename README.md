# CryptoVault Local — Tối ưu tốc độ xử lý dữ liệu lớn và chống dịch ngược (Reverse Engineering) ứng dụng di động bằng kiến trúc Native C++ (JNI/NDK)

**Đề tài môn học**: Tối ưu phần mềm di động (Mobile Software Optimization)  
**Mô hình thực nghiệm**: Hệ thống 2 ứng dụng Android đối chứng độc lập (`:app` Native C++17 NDK vs `:app_java` Pure Java JVM/ART)

---

## 1. Tổng quan & Mục tiêu Đề tài

Khi xử lý các tệp dữ liệu lớn (Big Data / Large Files từ vài chục MB đến hàng trăm MB như video, tài liệu, bản sao lưu) kết hợp với yêu cầu bảo mật thuật toán trên thiết bị di động Android, kiến trúc lập trình thuần Java/Kotlin trên máy ảo **ART/JVM** bộc lộ **3 hạn chế lớn**:

1. **Nút thắt bộ nhớ & Garbage Collection (Memory Pressure & OOM)**:
   - Mọi mảng `byte[]` trong Java đều được cấp phát trên **Managed Java Heap** (vùng nhớ bị giới hạn nghiêm ngặt bởi hệ điều hành Android cho mỗi tiến trình ứng dụng).
   - Quá trình đọc file (`ByteArrayOutputStream`), biến đổi mật mã (`Cipher.doFinal()` hoặc cấp phát mảng kết quả `new byte[length]`) liên tục nhân bản các vùng nhớ hàng trăm MB, kích hoạt **Garbage Collector (GC Pause)** làm khựng giao diện (UI Jank) hoặc gây sập ứng dụng với lỗi **`java.lang.OutOfMemoryError` (OOM)**.
2. **Giới hạn tốc độ tính toán CPU trên tầng Máy ảo**:
   - Các vòng lặp xử lý hàng trăm triệu byte trên bytecode Java chịu chi phí kiểm tra biên mảng (`Array Bounds Checking`), thiếu khả năng can thiệp sâu vào bộ lập lịch đa nhân phần cứng và vector hóa tập lệnh SIMD (`ARM NEON`) ở cấp độ thanh ghi CPU.
3. **Rủi ro bị Dịch ngược hoàn toàn mã nguồn (Reverse Engineering Vulnerability)**:
   - Tệp thực thi `.dex` (Dalvik Executable) trong gói `.apk` chứa rất nhiều siêu dữ liệu (metadata). Chỉ với công cụ miễn phí như **JADX-GUI**, kẻ tấn công có thể khôi phục gần như **100% mã nguồn Java gốc** chỉ trong vài giây, làm lộ hoàn toàn thuật toán mã hóa, logic sinh khóa và cấu trúc dữ liệu.

### Giải pháp của dự án (`CryptoVault Local`)

Dự án xây dựng một hệ thống **Két sắt mã hóa tệp tin cục bộ (CryptoVault Local)** gồm **2 ứng dụng Android độc lập trong cùng một Workspace** để thực nghiệm, đo lường (Benchmark) và đối chứng trực tiếp:

| Tiêu chí so sánh | Module `:app` (Kiến trúc Native C++17 NDK/JNI) | Module `:app_java` (Kiến trúc Pure Java truyền thống) |
| :--- | :--- | :--- |
| **Tên ứng dụng** | **CryptoVault Local** (`com.cryptovault.local`) | **CryptoVault Java** (`com.cryptovault.local.java`) |
| **Giao diện nhận diện** | Cyber Emerald Dark Theme (`NDK C++ -O3`) | Cyber Amber Dark Theme (`JVM / ART`) |
| **Cơ chế Đọc/Ghi I/O** | **100% Zero-Copy I/O**: `ParcelFileDescriptor` + `FileChannel` đọc/ghi trực tiếp vào `DirectByteBuffer` (ngoài Java Heap). | **Managed Heap Copy**: `InputStream` -> `ByteArrayOutputStream` -> `toByteArray()` trên Java Heap. |
| **Cơ chế truyền dữ liệu** | **Zero-Copy Pointer**: `env->GetDirectBufferAddress(buffer)` lấy con trỏ vật lý `uint8_t*` và biến đổi **In-place** (ghi đè tại chỗ, tốn `0 byte` RAM phụ). | Truyền tham chiếu mảng `byte[]` và cấp phát mảng mới `new byte[]` cho mỗi bước xử lý. |
| **Tối ưu hóa CPU** | **Đa luồng phần cứng (`std::thread`)** chia tải trên toàn bộ nhân CPU ARM + Bảng tra khóa `KeySchedule` + Cờ biên dịch **`-O3 -ffast-math -ftree-vectorize -funroll-loops`**. | Đơn luồng trên máy ảo Java (hỗ trợ cả `Stream Cipher 1:1` và `AES-256/CBC/PKCS5Padding`). |
| **Chống dịch ngược** | Biên dịch ra mã máy `.so` + **`RegisterNatives` (`JNI_OnLoad`)** ẩn tên hàm JNI + **`-fvisibility=hidden`** + Strip symbol (`-s`) + **Mã hóa chuỗi `constexpr` C++17** + **Anti-Debug (`TracerPid`) & Anti-Frida (`/proc/self/maps`)** + **R8/ProGuard**. | Mã bytecode nằm trong `classes.dex`, lộ toàn bộ class `JavaCryptoEngine` khi mở bằng JADX-GUI. |

---

## 2. Cấu trúc Thư mục & Hướng dẫn Đọc Code Chi tiết

Để nắm vững toàn bộ dự án, bạn hãy đọc code theo **thứ tự từ tầng thấp nhất (C++ NDK) lên tầng giao diện (Java UI)**:

```text
TUPMDD/
├── settings.gradle                     # Khai báo 2 module: ':app' và ':app_java'
├── build.gradle                        # Cấu hình Android Gradle Plugin
├── BAO_CAO_DO_AN_CRYPTOVAULT_LOCAL.docx# Báo cáo Word chi tiết 5 chương
│
├── app/                                # [APP 1] PHIÊN BẢN TỐI ƯU NATIVE C++ (NDK/JNI)
│   ├── build.gradle                    # Cấu hình CMake, cờ C++17 -O3, bật R8 minifyEnabled
│   ├── proguard-rules.pro              # Luật làm rối mã Java (R8 Obfuscation)
│   └── src/main/
│       ├── cpp/
│       │   ├── CMakeLists.txt          # Cấu hình biên dịch thư viện libcryptovault_core.so
│       │   └── crypto_engine.cpp       # [TRọng tâm] Thuật toán C++, Đa luồng, Anti-Reverse
│       ├── java/com/cryptovault/local/
│       │   ├── NativeVault.java        # Cầu nối JNI (Khai báo các hàm native)
│       │   ├── FileManager.java        # Đọc/ghi file 100% Zero-Copy qua FileChannel & DirectByteBuffer
│       │   ├── MainActivity.java       # Xác thực vân tay BiometricPrompt & điều hướng BottomNav
│       │   ├── db/                     # Room Database (AppDatabase, HistoryDao, HistoryEntity)
│       │   └── ui/                     # Giao diện 3 tab: HomeFragment, VaultFragment, HistoryFragment
│       └── res/                        # Layout XML, Theme Cyber Emerald Dark
│
└── app_java/                           # [APP 2] PHIÊN BẢN ĐỐI CHỨNG PURE JAVA
    ├── build.gradle                    # Cấu hình thuần Java (Không có NDK/CMake)
    └── src/main/
        ├── java/com/cryptovault/local/
        │   ├── JavaCryptoEngine.java   # [Đối chứng] Thuật toán Stream Cipher 1:1 & AES-256 trên Java
        │   ├── FileManager.java        # Đọc/ghi file qua ByteArrayOutputStream (Java Heap)
        │   ├── MainActivity.java       # Xác thực vân tay & điều hướng
        │   ├── db/                     # Room Database lưu lịch sử Benchmark của bản Java
        │   └── ui/                     # Giao diện 3 tab: HomeFragment, VaultFragment, HistoryFragment
        └── res/                        # Layout XML, Theme Cyber Amber Dark
```

---

## 3. Phân tích Chuyên sâu Công nghệ & Logic Cốt lõi (Dùng để trả lời Vấn đáp)

### 3.1. Cơ chế 100% Zero-Copy I/O & DirectByteBuffer

- **File mã nguồn**: `app/src/main/java/com/cryptovault/local/FileManager.java` và `app/src/main/cpp/crypto_engine.cpp`
- **Vấn đề nếu dùng mảng `byte[]` qua JNI**:
  Nếu truyền `jbyteArray` từ Java xuống C++ qua `env->GetByteArrayElements()`, máy ảo JVM thường phải **sao chép (copy)** toàn bộ mảng từ Java Heap sang một vùng nhớ cố định để Garbage Collector không di chuyển mảng trong lúc C++ đang xử lý. Với file 200MB, việc copy này làm tiêu tốn gấp đôi RAM và thời gian.
- **Cách giải quyết trong dự án**:
  1. **Ở tầng Java (`FileManager.readFileToByteBuffer`)**:
     - Mở `ParcelFileDescriptor` từ `Uri` để lấy `FileChannel`.
     - Cấp phát vùng nhớ **ngoài Java Heap** bằng `ByteBuffer.allocateDirect(size)`.
     - Đọc thẳng từ `FileChannel` vào `DirectByteBuffer`: `channel.read(directBuffer)`. **Không có bất kỳ byte nào đi qua Java Heap!**
  2. **Ở tầng C++ (`native_encryptDirect` / `native_decryptDirect`)**:
     - Gọi `uint8_t* dataPtr = static_cast<uint8_t*>(env->GetDirectBufferAddress(buffer));`
     - Hàm này trả về **con trỏ địa chỉ bộ nhớ vật lý trực tiếp** với độ phức tạp `O(1)` (vài nano-giây) mà không sao chép 1 byte nào.
     - C++ biến đổi dữ liệu **In-place** (ghi đè trực tiếp tại `dataPtr[i]`).
  3. **Khi ghi file (`FileManager.writeByteBufferToFile`)**:
     - Dùng `FileChannel.write(directBuffer)` đẩy thẳng vùng nhớ Native xuống bộ nhớ lưu trữ.

```mermaid
flowchart LR
    A["Bộ nhớ Flash (File gốc)"] -->|"FileChannel.read() (Zero-Copy)"| B["DirectByteBuffer (Native RAM)"]
    B <-->|"GetDirectBufferAddress() (In-place Pointer)"| C["C++17 Multi-Thread Engine (-O3)"]
    B -->|"FileChannel.write() (Zero-Copy)"| D["Két sắt (.vault)"]
```

### 3.2. Thuật toán Stream Cipher Đa luồng (`std::thread`) & Tối ưu Hóa Trình biên dịch (`-O3`)

- **File mã nguồn**: `app/src/main/cpp/crypto_engine.cpp`
- **Công thức toán học của thuật toán (XOR + Dynamic Position Key + Circular Bit Shift)**:
  Với mỗi byte dữ liệu `D[i]` tại vị trí `i` và ký tự khóa `K = PIN[i % pinLength]`:

```text
1. Khóa động chống lặp mẫu (Pattern):
   dynamicKey = K ^ (i & 0xFF)

2. Số bước xoay bit tuần hoàn (từ 1 đến 7 bit):
   shiftCount = (K % 7) + 1

3. Công thức Mã hóa (Encrypt):
   temp    = D[i] ^ dynamicKey
   C[i]    = (temp << shiftCount) | (temp >> (8 - shiftCount))   // RotateLeft 8-bit

4. Công thức Giải mã (Decrypt - Nghịch đảo hoàn toàn):
   temp    = (C[i] >> shiftCount) | (C[i] << (8 - shiftCount))   // RotateRight 8-bit
   D[i]    = temp ^ dynamicKey
```

- **3 kỹ thuật tối ưu tốc độ C++**:
  1. **Tiền tính toán Bảng tra khóa (`struct KeySchedule`)**: Thay vì tính `(keyChar % 7) + 1` lặp đi lặp lại hàng trăm triệu lần trong vòng lặp (phép chia lấy dư `%` tốn nhiều chu kỳ xung nhịp CPU), C++ tính sẵn mảng `shiftCounts` một lần duy nhất trước khi vào vòng lặp.
  2. **Chia tải Đa luồng phần cứng (`processDataMultiThreaded`)**:
     - Gọi `std::thread::hardware_concurrency()` để lấy số nhân CPU thực tế của điện thoại (ví dụ 8 nhân).
     - Chia mảng `dataPtr` có độ dài `N` byte thành `T` phân đoạn rời nhau (`[startIdx, endIdx)`), mỗi nhân CPU xử lý độc lập một phân đoạn trên bộ nhớ dùng chung mà không cần khóa `mutex` (Lock-free Data Parallelism).
  3. **Cờ tối ưu hóa CMake (`-O3 -ffast-math -ftree-vectorize -funroll-loops`)**:
     - Cho phép trình biên dịch LLVM Clang của NDK tự động mở cuộn vòng lặp (Loop Unrolling) và sử dụng thanh ghi vector 128-bit **ARM NEON SIMD** để xử lý nhiều byte trong một chu kỳ lệnh.

### 3.3. Hệ thống 5 Lớp Chống Dịch Ngược (Anti-Reverse Engineering)

- **File mã nguồn**: `app/src/main/cpp/CMakeLists.txt` và `app/src/main/cpp/crypto_engine.cpp`

1. **Lớp 1 — Biên dịch ra mã máy Native (`.so`)**:
   Loại bỏ hoàn toàn mã nguồn thuật toán khỏi `classes.dex`. Công cụ JADX-GUI chỉ thấy các hàm `native` rỗng trong `NativeVault.java`.
2. **Lớp 2 — Đăng ký JNI Động (`RegisterNatives` trong `JNI_OnLoad`)**:
   - Cách viết JNI thông thường dùng `JNIEXPORT Java_com_cryptovault_local_NativeVault_encryptDirect`. Tên hàm này bắt buộc phải nằm trong bảng `.dynsym` (Dynamic Symbol Table) để JVM tìm thấy, khiến hacker mở IDA Pro/Ghidra là tìm ra ngay hàm mã hóa.
   - Dự án sử dụng `env->RegisterNatives(clazz, gMethods, ...)` bên trong `JNI_OnLoad` và đặt toàn bộ các hàm xử lý ở chế độ `static` nội bộ. Bảng export của file `.so` hoàn toàn không còn bất kỳ tên hàm `Java_...` nào!
3. **Lớp 3 — Ẩn Symbol & Strip Binary trong CMake**:
   - `set(CMAKE_CXX_VISIBILITY_PRESET hidden)` và cờ linker `-Wl,--gc-sections -Wl,--exclude-libs,ALL` cùng cờ `-s` (Strip symbols).
4. **Lớp 4 — Mã hóa chuỗi tĩnh tại thời điểm Compile (`constexpr ObfuscatedString`)**:
   - Template C++17 `ObfuscatedString<N, Key>` dùng từ khóa `constexpr` để mã hóa XOR toàn bộ chuỗi nhạy cảm (`"/proc/self/status"`, `"TracerPid:"`, `"/proc/self/maps"`, `"frida"`, `"com/cryptovault/local/NativeVault"`) ngay lúc biên dịch. Khi hacker chạy lệnh `strings libcryptovault_core.so`, các chuỗi này hoàn toàn không tồn tại dưới dạng văn bản thuần.
5. **Lớp 5 — Phát hiện Debugger & Công cụ Hook động lúc chạy (`checkDebuggerAndHooks()`)**:
   - **Anti-Debug**: Đọc `/proc/self/status` kiểm tra trường `TracerPid`. Nếu `TracerPid != 0` (có tiến trình `gdb`, `lldb`, `IDA` đang đính kèm debug), tầng C++ lập tức từ chối thực thi và báo động lên giao diện.
   - **Anti-Frida**: Quét bản đồ bộ nhớ `/proc/self/maps` của tiến trình để phát hiện chuỗi thư viện chèn động (`frida-agent`, `frida-gadget`).

---

## 4. Kịch bản Thuyết trình & Demo Bảo vệ Đồ án (Step-by-Step)

Khi đứng trước hội đồng bảo vệ, bạn hãy trình bày theo **3 phần thực nghiệm (khoảng 7–10 phút)** sau đây để đạt điểm tối đa:

### Phần Demo 1: Giới thiệu kiến trúc 2 App đối chứng trên Máy ảo (2 phút)
1. Mở máy ảo Android đã cài sẵn cả 2 ứng dụng:
   - **CryptoVault Java** (Giao diện màu Cam - `JVM / ART - DEX EXPOSED`).
   - **CryptoVault Local** (Giao diện màu Xanh Ngọc - `NDK C++ -O3 - PROTECTED • N CORES`).
2. Mở ứng dụng, đi qua màn hình xác thực sinh trắc học **BiometricPrompt**.
3. Chỉ vào thẻ **Trạng thái Anti-Reverse & Phần cứng** ở đầu màn hình bản Native C++: Giải thích rằng tầng C++ đã tự động kiểm tra `TracerPid` & `/proc/self/maps` (báo `PROTECTED`) và nhận diện số nhân CPU phần cứng (`N CORES`) để sẵn sàng chạy đa luồng `std::thread`.

### Phần Demo 2: Thực nghiệm So sánh Tốc độ & RAM với File Dữ liệu lớn (3–4 phút)
1. **Bước 1 — Chạy trên App Pure Java (`CryptoVault Java`)**:
   - Chọn một tệp tin lớn (ví dụ file video/zip từ **30MB – 100MB**).
   - Chọn chế độ **`Stream Cipher (1:1 với C++)`** (để so sánh công bằng cùng một thuật toán toán học với C++), nhập mã PIN `1234`, bấm **`MÃ HÓA JAVA`**.
   - Chỉ cho hội đồng xem **3 thẻ chỉ số Live Profiler**:
     - Thời gian thuật toán Java tốn hàng trăm `ms` đến vài giây.
     - Tốc độ xử lý (`MB/s`) thấp do chạy đơn luồng trên máy ảo.
     - Đặc biệt chú ý thẻ **`JAVA HEAP RAM`**: Tăng vọt lên gấp 2 lần dung lượng file (ví dụ file 50MB làm Java Heap tăng `+100 MB` do phải giữ cả mảng `inputData` và mảng `output` mới trên Heap).
2. **Bước 2 — Chạy cùng File đó trên App Native C++ (`CryptoVault Local`)**:
   - Mở App Native C++, chọn đúng file lớn đó, nhập mã PIN `1234`, bấm **`MÃ HÓA C++`**.
   - Chỉ cho hội đồng xem kết quả trên **3 thẻ chỉ số Live Profiler**:
     - Thời gian thuật toán C++ giảm xuống chỉ còn vài mili-giây đến vài chục mili-giây (**tốc độ `MB/s` nhanh gấp nhiều lần** bản Java nhờ đa luồng `std::thread` và cờ `-O3`).
     - Thẻ **`JAVA HEAP RAM`**: Hiển thị **`+0.0 MB`** (hoặc xấp xỉ `0 MB`) vì toàn bộ quá trình đọc `FileChannel`, mã hóa In-place và ghi file đều diễn ra trên `DirectByteBuffer` ngoài Java Heap (**100% Zero-Copy**).
3. **Bước 3 — Kiểm chứng tính đúng đắn của dữ liệu (Tab Két sắt & Giải mã)**:
   - Chuyển sang tab **Két sắt**: Xem file `.vault` vừa tạo, bấm xem thông tin chi tiết.
   - Quay lại tab **Mã hóa**, chọn file `.vault` đó và bấm **`GIẢI MÃ C++`**: File được khôi phục nguyên vẹn về định dạng gốc (`decrypted_<tên_file_gốc>`).
   - Chuyển sang tab **Lịch sử**: Cho hội đồng xem bảng thống kê lưu trong **Room Database** với tốc độ trung bình `MB/s`, thời gian từng pha (`Algo | I/O | Tổng | RAM`).

### Phần Demo 3: Thực nghiệm Dịch ngược APK trên JADX-GUI (3 phút)
1. Mở song song **2 cửa sổ JADX-GUI**:
   - **Cửa sổ Phải (`app_java-debug.apk`)**: Mở `Source code -> com.cryptovault.local -> JavaCryptoEngine`.
     - Chỉ rõ cho hội đồng thấy toàn bộ công thức XOR, xoay bit, hàm băm `SHA-256` và `AES/CBC/PKCS5Padding` bị lộ nguyên vẹn 100%.
   - **Cửa sổ Trái (`app-debug.apk`)**: Mở `Source code -> com.cryptovault.local -> NativeVault`.
     - Chỉ rõ class `NativeVault` chỉ có 4 dòng khai báo `public static native ...` rỗng.
     - Mở tiếp `Resources -> lib -> arm64-v8a -> libcryptovault_core.so`: Chỉ ra rằng thuật toán đã nằm trong mã máy nhị phân ELF, đồng thời nhờ kỹ thuật `RegisterNatives` trong `JNI_OnLoad` và `ObfuscatedString`, ngay cả khi dùng IDA Pro hay lệnh `strings` cũng không thấy tên hàm `Java_...` hay các chuỗi nhạy cảm.

---

## 5. Bộ Câu hỏi Phản biện Thường gặp từ Giảng viên & Cách trả lời Ghi điểm

**Câu 1: Tại sao dùng JNI/NDK truyền dữ liệu lớn mà không bị tốn chi phí copy qua ranh giới Java - C++?**
> **Trả lời**: Nếu dùng mảng `byte[]` (`jbyteArray`), JNI sẽ phải copy dữ liệu từ Java Heap sang Native. Nhưng nhóm em sử dụng **`DirectByteBuffer` (`ByteBuffer.allocateDirect`)** kết hợp với **`FileChannel`** để đọc dữ liệu từ ổ đĩa thẳng vào vùng nhớ Native ngoài Java Heap. Khi xuống C++, hàm `env->GetDirectBufferAddress(buffer)` chỉ lấy địa chỉ con trỏ `uint8_t*` trỏ thẳng tới vùng nhớ đó và sửa dữ liệu trực tiếp tại chỗ (**In-place**). Do đó chi phí copy qua JNI bằng **0 (Zero-Copy)**.

**Câu 2: Làm sao đảm bảo phép so sánh tốc độ giữa App Java và App C++ là công bằng?**
> **Trả lời**: Nhóm em đã cài đặt chế độ **`Stream Cipher (1:1 với C++)`** bên trong `JavaCryptoEngine.java` sử dụng cùng một công thức toán học (`XOR` với `dynamicKey = keyChar ^ (i & 0xFF)` và xoay bit tuần hoàn `(keyChar % 7) + 1`) giống hệt 100% với hàm trong `crypto_engine.cpp`. Thậm chí file mã hóa ở App Java có thể đem sang App C++ giải mã thành công. Nhờ đó, sự chênh lệch tốc độ đo được phản ánh chính xác ưu thế của **C++ Multi-threading (`std::thread`), tiền tính toán `KeySchedule`, cờ tối ưu `-O3` và Zero-Copy** so với **Java Single-thread trên Managed Heap**.

**Câu 3: Nếu hacker không dùng JADX mà lấy file `libcryptovault_core.so` bỏ vào IDA Pro hoặc Ghidra thì nhóm em chống bằng cách nào?**
> **Trả lời**: Nhóm em đã triển khai 4 lớp bảo vệ chuyên sâu cho file `.so`:
> 1. Ẩn toàn bộ symbol nội bộ bằng `-fvisibility=hidden` và strip symbol (`-s`).
> 2. Không dùng tên hàm tĩnh `Java_com_cryptovault_...` mà dùng **`RegisterNatives` trong `JNI_OnLoad`**, khiến bảng `.dynsym` không có tên hàm gợi ý cho hacker.
> 3. Dùng template C++17 **`constexpr ObfuscatedString`** để mã hóa các chuỗi tĩnh ngay tại lúc compile, chống công cụ quét chuỗi `strings`.
> 4. Tích hợp **`checkDebuggerAndHooks()`** đọc `/proc/self/status` (`TracerPid`) để phát hiện Debugger (IDA/GDB/LLDB) và quét `/proc/self/maps` để phát hiện công cụ hook động **Frida**.

---

## 6. Hướng dẫn Build nhanh bằng Dòng lệnh

- **Build cả 2 APK Debug**:
  ```powershell
  .\gradlew.bat :app:assembleDebug :app_java:assembleDebug
  ```
- **Vị trí 2 file APK xuất ra**:
  - Bản Native C++: `app/build/outputs/apk/debug/app-debug.apk`
  - Bản Pure Java: `app_java/build/outputs/apk/debug/app_java-debug.apk`
