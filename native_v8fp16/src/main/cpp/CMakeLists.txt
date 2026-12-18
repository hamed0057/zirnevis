cmake_minimum_required(VERSION 3.18)
project(zirnevis_whisper_v8fp16 LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# High-speed ARMv8.2-A + FP16 + DotProd build (3x-6x faster q5_0 Whisper on modern Android phones)
set(CMAKE_C_FLAGS_DEBUG "-O3 -DNDEBUG -march=armv8.2-a+fp16+dotprod" CACHE STRING "" FORCE)
set(CMAKE_CXX_FLAGS_DEBUG "-O3 -DNDEBUG -march=armv8.2-a+fp16+dotprod" CACHE STRING "" FORCE)
set(CMAKE_C_FLAGS_RELEASE "-O3 -DNDEBUG -march=armv8.2-a+fp16+dotprod" CACHE STRING "" FORCE)
set(CMAKE_CXX_FLAGS_RELEASE "-O3 -DNDEBUG -march=armv8.2-a+fp16+dotprod" CACHE STRING "" FORCE)
add_compile_options(-O3 -DNDEBUG -march=armv8.2-a+fp16+dotprod)

set(WHISPER_DIR "${CMAKE_SOURCE_DIR}/../../../../third_party/whisper.cpp")
set(APP_JNI_CPP "${CMAKE_SOURCE_DIR}/../../../../app/src/main/cpp/zirnevis_whisper_jni.cpp")

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(GGML_CPU_ARM_ARCH "armv8.2-a+fp16+dotprod" CACHE STRING "" FORCE)

add_subdirectory("${WHISPER_DIR}/ggml" "${CMAKE_CURRENT_BINARY_DIR}/ggml")

find_library(LOG_LIB log)
find_library(ANDROID_LIB android)

add_library(zirnevis_whisper_v8fp16 SHARED
    "${WHISPER_DIR}/src/whisper.cpp"
    "${WHISPER_DIR}/src/aneforge/whisper-aneforge.cpp"
    "${APP_JNI_CPP}"
)

target_include_directories(zirnevis_whisper_v8fp16 PRIVATE
    "${WHISPER_DIR}"
    "${WHISPER_DIR}/include"
    "${WHISPER_DIR}/src"
    "${WHISPER_DIR}/ggml/include"
    "${WHISPER_DIR}/ggml/src"
    "${WHISPER_DIR}/ggml/src/ggml-cpu"
)

target_compile_definitions(zirnevis_whisper_v8fp16 PRIVATE
    GGML_USE_CPU
    WHISPER_VERSION="1.9.6"
)

target_compile_options(zirnevis_whisper_v8fp16 PRIVATE
    -O3
    -DNDEBUG
    -march=armv8.2-a+fp16+dotprod
    -ffunction-sections
    -fdata-sections
)

target_link_options(zirnevis_whisper_v8fp16 PRIVATE -Wl,--gc-sections)

target_link_libraries(zirnevis_whisper_v8fp16
    PRIVATE
    ggml
    ${LOG_LIB}
    ${ANDROID_LIB}
    m
)
