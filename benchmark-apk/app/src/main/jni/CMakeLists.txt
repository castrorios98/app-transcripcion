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

# Option 1: Build whisper.cpp from source (recommended for reproducibility)
# Expects whisper.cpp source at ${CMAKE_SOURCE_DIR}/../../../../../whisper.cpp
# This can be populated by a git submodule or by the build script

set(WHISPER_CPP_SOURCE_DIR ${CMAKE_SOURCE_DIR}/../../../../../whisper.cpp)

if(EXISTS ${WHISPER_CPP_SOURCE_DIR}/CMakeLists.txt)
    message(STATUS "Building whisper.cpp from source at ${WHISPER_CPP_SOURCE_DIR}")
    add_subdirectory(${WHISPER_CPP_SOURCE_DIR} ${CMAKE_BINARY_DIR}/whisper.cpp)
    # whisper.cpp provides 'whisper' target
    set(WHISPER_LIB whisper)
else()
    # Option 2: Use pre-built libwhisper.so in jniLibs
    message(WARNING "whisper.cpp source not found at ${WHISPER_CPP_SOURCE_DIR}, looking for pre-built library")
    
    set(JNI_LIBS_DIR ${CMAKE_SOURCE_DIR}/../../../../jniLibs/${CMAKE_ANDROID_ARCH_ABI})
    
    if(EXISTS ${JNI_LIBS_DIR}/libwhisper.so)
        message(STATUS "Using pre-built libwhisper.so from ${JNI_LIBS_DIR}")
        add_library(whisper SHARED IMPORTED)
        set_target_properties(whisper PROPERTIES
            IMPORTED_LOCATION ${JNI_LIBS_DIR}/libwhisper.so
        )
        set(WHISPER_LIB whisper)
    else()
        message(FATAL_ERROR "Neither whisper.cpp source nor pre-built libwhisper.so found. 
Run build_whisper_cpp.sh to build whisper.cpp for Android ARM64.")
    endif()
endif()

# Include directories
include_directories(
    ${CMAKE_SOURCE_DIR}
)

# JNI wrapper library
add_library(whisper_jni SHARED
    whisper_jni.cpp
)

target_link_libraries(whisper_jni
    ${WHISPER_LIB}
    log
    android
)

target_include_directories(whisper_jni PRIVATE
    ${WHISPER_CPP_SOURCE_DIR}/include
)