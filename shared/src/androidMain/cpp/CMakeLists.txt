cmake_minimum_required(VERSION 3.22.1)
project("bergamot_jni")

# Android NDK provides pthreads natively in libc without needing a separate -lpthread
set(CMAKE_THREAD_LIBS_INIT "-lpthread")
set(CMAKE_HAVE_THREADS_LIBRARY 1)
set(CMAKE_USE_WIN32_THREADS_INIT 0)
set(CMAKE_USE_PTHREADS_INIT 1)
set(THREADS_PREFER_PTHREAD_FLAG ON)
set(Threads_FOUND TRUE)

# Set valid architecture flag for Android Clang based on target ABI
if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(BUILD_ARCH "armv8-a" CACHE STRING "" FORCE)
elseif(ANDROID_ABI STREQUAL "armeabi-v7a")
    set(BUILD_ARCH "armv7-a" CACHE STRING "" FORCE)
elseif(ANDROID_ABI STREQUAL "x86_64")
    set(BUILD_ARCH "x86-64" CACHE STRING "" FORCE)
elseif(ANDROID_ABI STREQUAL "x86")
    set(BUILD_ARCH "i686" CACHE STRING "" FORCE)
else()
    set(BUILD_ARCH "armv8-a" CACHE STRING "" FORCE)
endif()

# Include the Mozilla Bergamot Translator
# We disable compiling tests and CLI tools to keep the Android build lightweight.
set(COMPILE_WASM OFF CACHE BOOL "" FORCE)
set(BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(COMPILE_CLI OFF CACHE BOOL "" FORCE)
set(GIT_SUBMODULE OFF CACHE BOOL "" FORCE)
set(SSPLIT_USE_INTERNAL_PCRE2 ON CACHE BOOL "" FORCE)
add_subdirectory(bergamot-translator)

# Add our JNI wrapper
add_library(
        bergamot_jni
        SHARED
        bergamot_jni.cpp)

# Find the standard Android logging library
find_library(
        log-lib
        log)

# Link the libraries: our JNI wrapper against the core bergamot library and Android logging
target_link_libraries(
        bergamot_jni
        bergamot-translator
        ${log-lib})
