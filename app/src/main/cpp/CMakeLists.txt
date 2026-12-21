cmake_minimum_required(VERSION 3.31.6)
project(minereal_game_android LANGUAGES C CXX)

include(FetchContent)

set(CMAKE_C_STANDARD 11)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Reproducible upstream source pin. No model files or runtime downloads are fetched.
set(BUILD_SHARED_LIBS ON CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON ON CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
set(LLAMA_SUBPROCESS OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL ON CACHE BOOL "" FORCE)
set(GGML_CPU_ALL_VARIANTS ON CACHE BOOL "" FORCE)
if(ANDROID AND ANDROID_ABI STREQUAL "arm64-v8a")
    set(GGML_CPU_KLEIDIAI ON CACHE BOOL "" FORCE)
endif()

FetchContent_Declare(
    llama_cpp
    GIT_REPOSITORY https://github.com/ggml-org/llama.cpp.git
    GIT_TAG f685afc53a2a937365b2e3436a59dd7a2749f6d3
    GIT_SHALLOW FALSE
)
FetchContent_MakeAvailable(llama_cpp)

set(LLAMA_ANDROID_CPP_DIR
    "${llama_cpp_SOURCE_DIR}/examples/llama.android/lib/src/main/cpp")

add_library(ai-chat SHARED
    "${LLAMA_ANDROID_CPP_DIR}/ai_chat.cpp"
)

target_include_directories(ai-chat PRIVATE
    "${LLAMA_ANDROID_CPP_DIR}"
    "${llama_cpp_SOURCE_DIR}"
    "${llama_cpp_SOURCE_DIR}/common"
    "${llama_cpp_SOURCE_DIR}/include"
    "${llama_cpp_SOURCE_DIR}/ggml/include"
    "${llama_cpp_SOURCE_DIR}/ggml/src"
)

target_link_libraries(ai-chat PRIVATE llama llama-common android log)
