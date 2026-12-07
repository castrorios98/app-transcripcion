cmake_minimum_required(VERSION 3.22)
project("whisper_jni" LANGUAGES C CXX)

# Set C++ standard
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Android NDK toolchain sets these automatically
# But we can add ARM64 optimizations
if(CMAKE_ANDROID_ARCH_ABI STREQUAL "arm64-v8a")
    set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -march=armv8.2-a+fp16 -O3 -DNDEBUG")
    set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -march=armv8.2-a+fp16 -O3 -DNDEBUG")
endif()

# Include directories
include_directories(
    ${CMAKE_SOURCE_DIR}/../../../../../whisper.cpp/include
    ${CMAKE_SOURCE_DIR}
)

# whisper.cpp library (assumes pre-built libwhisper.so in jniLibs/arm64-v8a)
# Or link against static library if building from source
add_library(whisper SHARED IMPORTED)
set_target_properties(whisper PROPERTIES
    IMPORTED_LOCATION ${CMAKE_SOURCE_DIR}/../../../../jniLibs/${CMAKE_ANDROID_ARCH_ABI}/libwhisper.so
)

# JNI wrapper library
add_library(whisper_jni SHARED
    whisper_jni.cpp
)

target_link_libraries(whisper_jni
    whisper
    log
    android
)

target_include_directories(whisper_jni PRIVATE
    ${CMAKE_SOURCE_DIR}/../../../../../whisper.cpp/include
)