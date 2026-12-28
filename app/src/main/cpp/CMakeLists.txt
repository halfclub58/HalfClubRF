cmake_minimum_required(VERSION 3.22.1)
project(halfclubrf_dsp LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

add_library(halfclubrf_dsp SHARED
    fft_engine.cpp
    iq_writer.cpp
    native_bridge.cpp
)

target_include_directories(halfclubrf_dsp PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})

target_compile_options(halfclubrf_dsp PRIVATE
    -O3
    -ffast-math
    -Wall
    -Wextra
    -Wno-unused-parameter
)

# 16 KB page-size alignment required for Android 15+ devices
target_link_options(halfclubrf_dsp PRIVATE
    "-Wl,-z,max-page-size=16384"
)

find_library(log-lib log)
target_link_libraries(halfclubrf_dsp PRIVATE ${log-lib})
