cmake_minimum_required(VERSION 3.18)
project(zirnevis_tinyasr LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(TINYASR_INCLUDE_DIR "${CMAKE_SOURCE_DIR}/../../../../third_party/tinyasr/include")
set(TINYASR_STATIC_LIB "${CMAKE_SOURCE_DIR}/prebuilt/${ANDROID_ABI}/libtinyasr.a")

if (NOT EXISTS "${TINYASR_STATIC_LIB}")
    message(FATAL_ERROR "Missing prebuilt TinyASR library for ABI ${ANDROID_ABI}: ${TINYASR_STATIC_LIB}")
endif()

find_library(LOG_LIB log)
find_library(DL_LIB dl)

add_library(zirnevis_tinyasr SHARED
    "${CMAKE_SOURCE_DIR}/zirnevis_tinyasr_jni.cpp"
)

target_include_directories(zirnevis_tinyasr PRIVATE
    "${TINYASR_INCLUDE_DIR}"
)

target_compile_options(zirnevis_tinyasr PRIVATE
    -O3
    -DNDEBUG
    -ffunction-sections
    -fdata-sections
)

target_link_options(zirnevis_tinyasr PRIVATE
    -Wl,--gc-sections
    -Wl,-z,max-page-size=16384
)

target_link_libraries(zirnevis_tinyasr
    PRIVATE
    "${TINYASR_STATIC_LIB}"
    ${LOG_LIB}
    ${DL_LIB}
    m
)
