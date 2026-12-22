# Desktop (Windows / Linux / macOS) build of the llama.cpp JNI bridge.
#   cmake -S native/desktop -B native/build -DCMAKE_BUILD_TYPE=Release -DPICO_OUT=$PWD/desktopApp/native-libs/<os>-<arch>
#   cmake --build native/build --config Release
# <os>-<arch>: windows-x64, windows-arm64, linux-x64, linux-arm64, macos-x64, macos-arm64
cmake_minimum_required(VERSION 3.22)
project(picochat_llama LANGUAGES C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
if(NOT CMAKE_BUILD_TYPE AND NOT CMAKE_CONFIGURATION_TYPES)
    set(CMAKE_BUILD_TYPE Release)
endif()
if(NOT PICO_OUT)
    set(PICO_OUT ${CMAKE_BINARY_DIR}/out)
endif()

include(${CMAKE_CURRENT_LIST_DIR}/../llama.cmake)

find_package(JNI REQUIRED)
add_library(picochat_llama SHARED ${PICO_LLAMA_SOURCES})
target_include_directories(picochat_llama PRIVATE ${JNI_INCLUDE_DIRS})
target_link_libraries(picochat_llama PRIVATE mtmd llama ggml)
set_target_properties(picochat_llama PROPERTIES
    RUNTIME_OUTPUT_DIRECTORY ${PICO_OUT}
    RUNTIME_OUTPUT_DIRECTORY_RELEASE ${PICO_OUT}
    LIBRARY_OUTPUT_DIRECTORY ${PICO_OUT}
    LIBRARY_OUTPUT_DIRECTORY_RELEASE ${PICO_OUT})
