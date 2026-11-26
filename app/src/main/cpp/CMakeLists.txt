cmake_minimum_required(VERSION 3.22.1)

project("cryptovault_core")

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# --- TỐI ƯU HÓA TỐC ĐỘ CỰC ĐẠI (COMPILER OPTIMIZATION & VECTORIZATION) ---
set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -O3 -ffast-math -ftree-vectorize -funroll-loops")

# --- THIẾT LẬP ANTI-REVERSE ENGINEERING (CHỐNG DỊCH NGƯỢC) ---
# 1. Ẩn toàn bộ symbol nội bộ, kết hợp với RegisterNatives trong JNI_OnLoad
#    để không lộ bất kỳ hàm Java_com_cryptovault_* nào trong bảng .dynsym của file .so
set(CMAKE_CXX_VISIBILITY_PRESET hidden)
set(CMAKE_C_VISIBILITY_PRESET hidden)
set(CMAKE_VISIBILITY_INLINES_HIDDEN ON)

# 2. Strip toàn bộ symbol table và loại bỏ các section không cần thiết khi link
set(CMAKE_SHARED_LINKER_FLAGS "${CMAKE_SHARED_LINKER_FLAGS} -Wl,--gc-sections -Wl,--exclude-libs,ALL")
if(CMAKE_BUILD_TYPE STREQUAL "Release")
    set(CMAKE_SHARED_LINKER_FLAGS "${CMAKE_SHARED_LINKER_FLAGS} -s")
endif()

add_library(
        cryptovault_core
        SHARED
        crypto_engine.cpp)

find_library(
        log-lib
        log)

target_link_libraries(
        cryptovault_core
        ${log-lib})
