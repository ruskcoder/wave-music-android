cmake_minimum_required(VERSION 3.22)
project(wave_whisper C CXX)

set(CMAKE_CXX_STANDARD 17)

# whisper.cpp, vendored (see whisper.cpp/VERSION), as static libraries linked into one .so.
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(WHISPER_ALL_WARNINGS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_IS_DEV OFF CACHE BOOL "" FORCE)
# Portable CPU code: this builds for every phone, not the build machine.
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
add_subdirectory(whisper.cpp)

add_library(wave_whisper SHARED wave_whisper.cpp)
target_link_libraries(wave_whisper PRIVATE whisper log)
if (NOT CMAKE_BUILD_TYPE STREQUAL "Debug")
    target_compile_options(wave_whisper PRIVATE -O3)
    target_link_options(wave_whisper PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL)
endif ()
