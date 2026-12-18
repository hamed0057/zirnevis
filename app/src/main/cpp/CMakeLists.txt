cmake_minimum_required(VERSION 3.18)
project(zirnevis_whisper LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# ALWAYS compile ggml and whisper.cpp with full -O3 optimization even in Android Debug APKs!
set(CMAKE_C_FLAGS_DEBUG "-O3 -DNDEBUG" CACHE STRING "" FORCE)
set(CMAKE_CXX_FLAGS_DEBUG "-O3 -DNDEBUG" CACHE STRING "" FORCE)
set(CMAKE_C_FLAGS_RELEASE "-O3 -DNDEBUG" CACHE STRING "" FORCE)
set(CMAKE_CXX_FLAGS_RELEASE "-O3 -DNDEBUG" CACHE STRING "" FORCE)
add_compile_options(-O3 -DNDEBUG)

set(WHISPER_DIR "${CMAKE_SOURCE_DIR}/../../../../third_party/whisper.cpp")

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)

add_subdirectory("${WHISPER_DIR}/ggml" "${CMAKE_CURRENT_BINARY_DIR}/ggml")

find_library(LOG_LIB log)
find_library(ANDROID_LIB android)

add_library(zirnevis_whisper SHARED
    "${WHISPER_DIR}/src/whisper.cpp"
    "${WHISPER_DIR}/src/aneforge/whisper-aneforge.cpp"
    "${CMAKE_SOURCE_DIR}/zirnevis_whisper_jni.cpp"
)

target_include_directories(zirnevis_whisper PRIVATE
    "${WHISPER_DIR}"
    "${WHISPER_DIR}/include"
    "${WHISPER_DIR}/src"
    "${WHISPER_DIR}/ggml/include"
    "${WHISPER_DIR}/ggml/src"
    "${WHISPER_DIR}/ggml/src/ggml-cpu"
)

target_compile_definitions(zirnevis_whisper PRIVATE
    GGML_USE_CPU
    WHISPER_VERSION="1.9.6"
)

target_compile_options(zirnevis_whisper PRIVATE
    -O3
    -DNDEBUG
    -ffunction-sections
    -fdata-sections
)

if (ANDROID_ABI STREQUAL "armeabi-v7a")
    target_compile_options(zirnevis_whisper PRIVATE -mfpu=neon-vfpv4)
endif()

target_link_options(zirnevis_whisper PRIVATE -Wl,--gc-sections)

target_link_libraries(zirnevis_whisper
    PRIVATE
    ggml
    ${LOG_LIB}
    ${ANDROID_LIB}
    m
)
