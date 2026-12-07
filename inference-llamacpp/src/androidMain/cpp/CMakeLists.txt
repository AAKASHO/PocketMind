cmake_minimum_required(VERSION 3.22)
project(pocketmind LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# llama.cpp, pinned submodule (tag b13013). Library only, static, CPU backend tuned for the
# T7250 (Cortex-A75/A55: dot product + fp16, no i8mm). Design §5.2.
set(BUILD_SHARED_LIBS      OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON     OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS      OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS      OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES   OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER     OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP        OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL          OFF CACHE BOOL "" FORCE)
set(LLAMA_SUBPROCESS       OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP            OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE            OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL        OFF CACHE BOOL "" FORCE)
set(GGML_CPU_ARM_ARCH      "armv8.2-a+dotprod+fp16" CACHE STRING "" FORCE)

set(LLAMA_DIR ${CMAKE_CURRENT_LIST_DIR}/../../../third_party/llama.cpp)
add_subdirectory(${LLAMA_DIR} build-llama)

add_library(pocketmind SHARED pocketmind_jni.cpp)
target_include_directories(pocketmind PRIVATE ${LLAMA_DIR}/include ${LLAMA_DIR}/ggml/include)
target_compile_options(pocketmind PRIVATE -O3 -fvisibility=hidden)
target_link_libraries(pocketmind PRIVATE llama log android)
# 16 KB page size support (required for new Play uploads targeting Android 15+).
target_link_options(pocketmind PRIVATE "-Wl,-z,max-page-size=16384")
