# Fetches llama.cpp at the version pinned in llama-version.txt (needs network once) and declares
# the sources of the bridge. Used by native/desktop and by the Android :llama module.
file(READ ${CMAKE_CURRENT_LIST_DIR}/llama-version.txt PICO_LLAMA_TAG)
string(STRIP "${PICO_LLAMA_TAG}" PICO_LLAMA_TAG)
set(PICO_LLAMA_SOURCES ${CMAKE_CURRENT_LIST_DIR}/pico_llama.cpp ${CMAKE_CURRENT_LIST_DIR}/pico_device.cpp
    ${CMAKE_CURRENT_LIST_DIR}/llama_jni.cpp)

foreach(opt LLAMA_BUILD_COMMON LLAMA_BUILD_TESTS LLAMA_BUILD_EXAMPLES LLAMA_BUILD_TOOLS LLAMA_BUILD_SERVER
        LLAMA_BUILD_APP LLAMA_OPENSSL LLAMA_SUBPROCESS MTMD_VIDEO GGML_OPENMP
        GGML_NATIVE) # the build machine must not decide which CPUs can run the app
    set(${opt} OFF CACHE BOOL "" FORCE)
endforeach()

# One library per kind of processor, the best one is chosen when the app runs: recent instructions make reading a prompt
# several times faster, and an old processor is still supported. The graphics card (Vulkan) is one more library, ignored
# without a driver. Elsewhere everything is in one file: Apple has Metal, ggml has no variants for Windows on ARM, and
# old 32-bit phones have nothing to choose from.
set(PICO_BACKEND_DL OFF)
if(CMAKE_SYSTEM_NAME STREQUAL "Linux" OR (WIN32 AND NOT CMAKE_SYSTEM_PROCESSOR MATCHES "ARM64")
        OR (ANDROID AND ANDROID_ABI STREQUAL "arm64-v8a"))
    set(PICO_BACKEND_DL ON)
endif()
option(PICO_VULKAN "Graphics card support, needs the Vulkan headers and loader (libvulkan-dev, or the SDK on Windows)" OFF)

# x64 with a single library uses AVX2. ARM needs its dot product instructions named by hand: every Apple silicon Mac and
# Windows ARM PC has them. 
if((APPLE AND CMAKE_SYSTEM_PROCESSOR MATCHES "arm64") OR (WIN32 AND CMAKE_SYSTEM_PROCESSOR MATCHES "ARM64"))
    set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+fp16" CACHE STRING "" FORCE)
endif()
set(LLAMA_BUILD_MTMD ON CACHE BOOL "" FORCE) # images
set(BUILD_SHARED_LIBS ${PICO_BACKEND_DL})
set(GGML_BACKEND_DL ${PICO_BACKEND_DL} CACHE BOOL "" FORCE)
set(GGML_CPU_ALL_VARIANTS ${PICO_BACKEND_DL} CACHE BOOL "" FORCE)
set(GGML_VULKAN ${PICO_VULKAN} CACHE BOOL "" FORCE)
if(APPLE AND NOT CMAKE_SYSTEM_PROCESSOR MATCHES "arm64")
    set(GGML_METAL OFF CACHE BOOL "" FORCE) # made for Apple silicon, llama.cpp no longer ships it for Intel Macs
endif()
if(PICO_BACKEND_DL)
    # All the files end up side by side in the app, without version numbers or symbolic links.
    set(CMAKE_PLATFORM_NO_VERSIONED_SONAME ON)
    set(CMAKE_BUILD_WITH_INSTALL_RPATH ON)
    set(CMAKE_INSTALL_RPATH "$ORIGIN")
    if(PICO_OUT)
        set(CMAKE_RUNTIME_OUTPUT_DIRECTORY ${PICO_OUT})
        set(CMAKE_RUNTIME_OUTPUT_DIRECTORY_RELEASE ${PICO_OUT})
        set(CMAKE_LIBRARY_OUTPUT_DIRECTORY ${PICO_OUT})
        set(CMAKE_LIBRARY_OUTPUT_DIRECTORY_RELEASE ${PICO_OUT})
    endif()
    add_compile_definitions(PICO_BACKEND_DL)
endif()

include(FetchContent)
FetchContent_Declare(llama
    GIT_REPOSITORY https://github.com/ggml-org/llama.cpp.git
    GIT_TAG ${PICO_LLAMA_TAG}
    GIT_SHALLOW TRUE)
FetchContent_MakeAvailable(llama)
