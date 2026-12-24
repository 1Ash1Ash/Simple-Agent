cmake_minimum_required(VERSION 3.22)
project(nativ C CXX)
set(CMAKE_CXX_STANDARD 17)

set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
# Für jede Handy-Generation eine eigene CPU-Variante; die passende wird zur Laufzeit gewählt.
set(GGML_BACKEND_DL ON CACHE BOOL "" FORCE)
set(GGML_CPU_ALL_VARIANTS ON CACHE BOOL "" FORCE)
if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(GGML_SYSTEM_ARCH "ARM")
else()
    set(GGML_SYSTEM_ARCH "x86")
endif()

include(FetchContent)
FetchContent_Declare(llama
    URL https://codeload.github.com/ggml-org/llama.cpp/tar.gz/b3c478156041f545dc4f36a036e1a283ccac62b2
    DOWNLOAD_NAME llama.tar.gz)
FetchContent_MakeAvailable(llama)

add_library(nativ SHARED nativ.cpp weckwort.cpp)
target_include_directories(nativ PRIVATE onnxruntime)
target_link_libraries(nativ llama ggml log dl)
