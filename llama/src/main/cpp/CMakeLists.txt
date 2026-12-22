cmake_minimum_required(VERSION 3.22.1)
project(picochat_llama LANGUAGES C CXX)
set(CMAKE_CXX_STANDARD 17)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)

set(PICO_NATIVE ${CMAKE_CURRENT_LIST_DIR}/../../../../native)
include(${PICO_NATIVE}/llama.cmake)

add_library(picochat_llama SHARED ${PICO_LLAMA_SOURCES})
target_link_libraries(picochat_llama mtmd llama ggml android log)
