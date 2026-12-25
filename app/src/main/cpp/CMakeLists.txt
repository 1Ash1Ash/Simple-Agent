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
# Ton-Merkmale für microWakeWord: "microfrontend" aus TensorFlow und kissfft, hier als fertig zusammengestelltes Quellpaket.
FetchContent_Declare(mikro
    URL https://files.pythonhosted.org/packages/39/46/328092b4df890385594cf3d3e6015da72d77f63c58d3057276ac2353e891/pymicro_features-2.0.2.tar.gz
    URL_HASH SHA256=0d0bed7843ec78b6ced82d1a2dcddeb4fe5df61b3af80a281d0868c8e279c727)
FetchContent_MakeAvailable(llama mikro)

set(F ${mikro_SOURCE_DIR}/tensorflow/lite/experimental/microfrontend/lib)
add_library(mikro STATIC
    ${F}/kiss_fft_int16.cc ${F}/fft.cc ${F}/fft_util.cc ${F}/filterbank.cc ${F}/filterbank_util.cc ${F}/frontend.cc ${F}/frontend_util.cc
    ${F}/log_lut.cc ${F}/log_scale.cc ${F}/log_scale_util.cc ${F}/noise_reduction.cc ${F}/noise_reduction_util.cc
    ${F}/pcan_gain_control.cc ${F}/pcan_gain_control_util.cc ${F}/window.cc ${F}/window_util.cc
    ${mikro_SOURCE_DIR}/kissfft/kiss_fft.cc ${mikro_SOURCE_DIR}/kissfft/tools/kiss_fftr.cc)
target_include_directories(mikro PUBLIC ${mikro_SOURCE_DIR} ${mikro_SOURCE_DIR}/kissfft)
target_compile_definitions(mikro PUBLIC FIXED_POINT=16)
set_target_properties(mikro PROPERTIES POSITION_INDEPENDENT_CODE ON)

add_library(nativ SHARED nativ.cpp weckwort.cpp)
target_include_directories(nativ PRIVATE onnxruntime)
target_link_libraries(nativ mikro llama ggml log dl)
