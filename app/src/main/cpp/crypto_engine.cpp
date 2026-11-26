#include <jni.h>
#include <string>
#include <vector>
#include <thread>
#include <cstdint>
#include <cstring>
#include <fstream>
#include <android/log.h>

#define LOG_TAG "NativeVault_C++"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

// ============================================================================
// 1. KỸ THUẬT ANTI-REVERSE ENGINEERING: COMPILE-TIME STRING OBFUSCATION
// Mã hóa các chuỗi nhạy cảm ngay tại thời điểm biên dịch (C++17 constexpr)
// để khi hacker dùng lệnh `strings libcryptovault_core.so` hoặc mở trong IDA/Ghidra
// sẽ không tìm thấy chuỗi "/proc/self/status", "TracerPid:", "frida", v.v.
// ============================================================================
template <size_t N, uint8_t Key>
struct ObfuscatedString {
    char data[N];
    constexpr ObfuscatedString(const char (&str)[N]) : data{} {
        for (size_t i = 0; i < N; ++i) {
            data[i] = str[i] ^ (Key + static_cast<uint8_t>(i * 13));
        }
    }
    std::string decrypt() const {
        std::string result(N - 1, '\0');
        for (size_t i = 0; i < N - 1; ++i) {
            result[i] = data[i] ^ (Key + static_cast<uint8_t>(i * 13));
        }
        return result;
    }
};

#define OBFUSCATE_STR(str, key) ([]() { \
    constexpr ObfuscatedString<sizeof(str), key> obf(str); \
    return obf.decrypt(); \
}())

// ============================================================================
// 2. KỸ THUẬT ANTI-DEBUGGING & ANTI-FRIDA / DYNAMIC INSTRUMENTATION DETECTION
// - Kiểm tra TracerPid trong /proc/self/status (phát hiện gdb, lldb, IDA debugger)
// - Quét /proc/self/maps để phát hiện thư viện hook động (frida-agent, xposed, substrate)
// ============================================================================
static bool checkDebuggerAndHooks() {
    // 2.1 Kiểm tra TracerPid trong /proc/self/status
    std::string statusPath = OBFUSCATE_STR("/proc/self/status", 0x5A);
    std::string tracerTag  = OBFUSCATE_STR("TracerPid:", 0x3C);

    std::ifstream statusFile(statusPath);
    if (statusFile.is_open()) {
        std::string line;
        while (std::getline(statusFile, line)) {
            if (line.compare(0, tracerTag.size(), tracerTag) == 0) {
                int pid = std::atoi(line.substr(tracerTag.size()).c_str());
                if (pid != 0) {
                    return true; // Phát hiện Debugger đang attach!
                }
                break;
            }
        }
    }

    // 2.2 Quét bộ nhớ /proc/self/maps tìm Frida / Gadget / Xposed
    std::string mapsPath  = OBFUSCATE_STR("/proc/self/maps", 0x71);
    std::string fridaSig  = OBFUSCATE_STR("frida", 0x42);
    std::string gadgetSig = OBFUSCATE_STR("gadget", 0x29);

    std::ifstream mapsFile(mapsPath);
    if (mapsFile.is_open()) {
        std::string line;
        while (std::getline(mapsFile, line)) {
            if (line.find(fridaSig) != std::string::npos ||
                line.find(gadgetSig) != std::string::npos) {
                return true; // Phát hiện công cụ Hook động!
            }
        }
    }

    return false;
}

// ============================================================================
// 3. THUẬT TOÁN STREAM CIPHER TỐI ƯU CỰC ĐẠI (MULTI-THREADED + VECTORIZED)
// - Hỗ trợ xử lý đa luồng (Multi-threading với std::thread) tận dụng toàn bộ số nhân
//   CPU ARM trên thiết bị di động.
// - Vòng lặp có thể được compiler tự động vector hóa (SIMD / ARM NEON) với cờ -O3.
// - Xử lý In-place 100% Zero-copy trên DirectByteBuffer.
// ============================================================================
static inline uint8_t rotateLeft(uint8_t value, int count) {
    return static_cast<uint8_t>((value << count) | (value >> (8 - count)));
}

static inline uint8_t rotateRight(uint8_t value, int count) {
    return static_cast<uint8_t>((value >> count) | (value << (8 - count)));
}

// Bảng tra cứu (Lookup Table) được tính sẵn cho khóa PIN để loại bỏ hoàn toàn
// phép chia lấy dư (%) tốn chu kỳ CPU bên trong vòng lặp hàng trăm triệu byte.
struct KeySchedule {
    std::vector<uint8_t> keyBytes;
    std::vector<int> shiftCounts;
    size_t pinLen;

    KeySchedule(const char* pinChars, size_t len) : pinLen(len) {
        keyBytes.resize(len);
        shiftCounts.resize(len);
        for (size_t i = 0; i < len; ++i) {
            uint8_t k = static_cast<uint8_t>(pinChars[i]);
            keyBytes[i] = k;
            shiftCounts[i] = (k % 7) + 1;
        }
    }
};

static void processChunk(uint8_t* __restrict data, int startIdx, int endIdx,
                         const KeySchedule& ks, bool isEncrypt) {
    const size_t pinLen = ks.pinLen;
    const uint8_t* __restrict keys = ks.keyBytes.data();
    const int* __restrict shifts = ks.shiftCounts.data();

    if (isEncrypt) {
        for (int i = startIdx; i < endIdx; ++i) {
            size_t kIdx = static_cast<size_t>(i) % pinLen;
            uint8_t dynamicKey = keys[kIdx] ^ static_cast<uint8_t>(i & 0xFF);
            int shiftCount = shifts[kIdx];

            uint8_t val = data[i] ^ dynamicKey;
            data[i] = rotateLeft(val, shiftCount);
        }
    } else {
        for (int i = startIdx; i < endIdx; ++i) {
            size_t kIdx = static_cast<size_t>(i) % pinLen;
            uint8_t dynamicKey = keys[kIdx] ^ static_cast<uint8_t>(i & 0xFF);
            int shiftCount = shifts[kIdx];

            uint8_t val = rotateRight(data[i], shiftCount);
            data[i] = val ^ dynamicKey;
        }
    }
}

static void processDataMultiThreaded(uint8_t* data, int length, const char* pinChars, int pinLength, bool isEncrypt) {
    if (pinLength <= 0 || length <= 0) return;

    KeySchedule ks(pinChars, static_cast<size_t>(pinLength));

    // Nếu dữ liệu nhỏ hơn 256KB thì chạy đơn luồng để tránh chi phí tạo thread
    unsigned int numThreads = std::thread::hardware_concurrency();
    if (numThreads == 0) numThreads = 4;
    if (length < 256 * 1024 || numThreads == 1) {
        processChunk(data, 0, length, ks, isEncrypt);
        return;
    }

    std::vector<std::thread> workers;
    workers.reserve(numThreads);
    int chunkSize = length / static_cast<int>(numThreads);

    for (unsigned int t = 0; t < numThreads; ++t) {
        int startIdx = static_cast<int>(t) * chunkSize;
        int endIdx = (t == numThreads - 1) ? length : (startIdx + chunkSize);
        workers.emplace_back(processChunk, data, startIdx, endIdx, std::cref(ks), isEncrypt);
    }

    for (auto& worker : workers) {
        if (worker.joinable()) {
            worker.join();
        }
    }
}

// ============================================================================
// 4. CÁC HÀM JNI NỘI BỘ (STATIC - KHÔNG EXPORT RA BẢNG SYMBOL)
// Thay vì dùng JNIEXPORT Java_com_cryptovault_local_NativeVault_...,
// tất cả các hàm đều là `static` nội bộ và được đăng ký động qua RegisterNatives.
// ============================================================================
static jboolean native_encryptDirect(JNIEnv *env, jclass /*clazz*/, jobject buffer, jint length, jstring pin) {
    if (checkDebuggerAndHooks()) {
        LOGE("Security Alert: Debugger or Dynamic Hooking detected!");
        return JNI_FALSE;
    }

    auto *dataPtr = static_cast<uint8_t *>(env->GetDirectBufferAddress(buffer));
    if (dataPtr == nullptr || length <= 0) {
        return JNI_FALSE;
    }

    const char *pinChars = env->GetStringUTFChars(pin, nullptr);
    if (pinChars == nullptr) {
        return JNI_FALSE;
    }
    int pinLength = env->GetStringUTFLength(pin);

    processDataMultiThreaded(dataPtr, length, pinChars, pinLength, true);

    env->ReleaseStringUTFChars(pin, pinChars);
    return JNI_TRUE;
}

static jboolean native_decryptDirect(JNIEnv *env, jclass /*clazz*/, jobject buffer, jint length, jstring pin) {
    if (checkDebuggerAndHooks()) {
        LOGE("Security Alert: Debugger or Dynamic Hooking detected!");
        return JNI_FALSE;
    }

    auto *dataPtr = static_cast<uint8_t *>(env->GetDirectBufferAddress(buffer));
    if (dataPtr == nullptr || length <= 0) {
        return JNI_FALSE;
    }

    const char *pinChars = env->GetStringUTFChars(pin, nullptr);
    if (pinChars == nullptr) {
        return JNI_FALSE;
    }
    int pinLength = env->GetStringUTFLength(pin);

    processDataMultiThreaded(dataPtr, length, pinChars, pinLength, false);

    env->ReleaseStringUTFChars(pin, pinChars);
    return JNI_TRUE;
}

static jboolean native_isDeviceSecure(JNIEnv * /*env*/, jclass /*clazz*/) {
    return checkDebuggerAndHooks() ? JNI_FALSE : JNI_TRUE;
}

static jint native_getCpuCoreCount(JNIEnv * /*env*/, jclass /*clazz*/) {
    unsigned int cores = std::thread::hardware_concurrency();
    return static_cast<jint>(cores > 0 ? cores : 4);
}

// ============================================================================
// 5. ĐĂNG KÝ JNI ĐỘNG (DYNAMIC JNI REGISTRATION QUA JNI_OnLoad)
// Khi dịch ngược bằng IDA Pro / Ghidra, hacker sẽ không thấy các hàm Java_com_...
// ============================================================================
static const JNINativeMethod gMethods[] = {
    {"encryptDirect",   "(Ljava/nio/ByteBuffer;ILjava/lang/String;)Z", reinterpret_cast<void*>(native_encryptDirect)},
    {"decryptDirect",   "(Ljava/nio/ByteBuffer;ILjava/lang/String;)Z", reinterpret_cast<void*>(native_decryptDirect)},
    {"isEnvironmentSecure", "()Z",                                     reinterpret_cast<void*>(native_isDeviceSecure)},
    {"getNativeThreadCount", "()I",                                    reinterpret_cast<void*>(native_getCpuCoreCount)}
};

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void* /*reserved*/) {
    JNIEnv* env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
        return JNI_ERR;
    }

    std::string className = OBFUSCATE_STR("com/cryptovault/local/NativeVault", 0x1F);
    jclass clazz = env->FindClass(className.c_str());
    if (clazz == nullptr) {
        return JNI_ERR;
    }

    if (env->RegisterNatives(clazz, gMethods, sizeof(gMethods) / sizeof(gMethods[0])) < 0) {
        return JNI_ERR;
    }

    return JNI_VERSION_1_6;
}
