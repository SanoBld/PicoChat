# Fetches llama.cpp at the version pinned in llama-version.txt (needs network once) and declares
# the sources of the bridge. Used by native/desktop and by the Android :llama module.
file(READ ${CMAKE_CURRENT_LIST_DIR}/llama-version.txt PICO_LLAMA_TAG)
string(STRIP "${PICO_LLAMA_TAG}" PICO_LLAMA_TAG)
set(PICO_LLAMA_SOURCES ${CMAKE_CURRENT_LIST_DIR}/pico_llama.cpp ${CMAKE_CURRENT_LIST_DIR}/llama_jni.cpp)

foreach(opt LLAMA_BUILD_COMMON LLAMA_BUILD_TESTS LLAMA_BUILD_EXAMPLES LLAMA_BUILD_TOOLS LLAMA_BUILD_SERVER
        LLAMA_BUILD_APP LLAMA_OPENSSL LLAMA_SUBPROCESS MTMD_VIDEO GGML_OPENMP
        GGML_NATIVE) # the build machine must not decide which CPUs can run the app
    set(${opt} OFF CACHE BOOL "" FORCE)
endforeach()
# x64 then uses AVX2. ARM needs its dot product instructions named by hand: every Apple silicon Mac and
# Windows ARM PC has them. Linux and Android stay generic, for boards like the Pi 4 and older phones.
if((APPLE AND CMAKE_SYSTEM_PROCESSOR MATCHES "arm64") OR (WIN32 AND CMAKE_SYSTEM_PROCESSOR MATCHES "ARM64"))
    set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+fp16" CACHE STRING "" FORCE)
endif()
set(LLAMA_BUILD_MTMD ON CACHE BOOL "" FORCE) # images
set(BUILD_SHARED_LIBS OFF)

include(FetchContent)
FetchContent_Declare(llama
    GIT_REPOSITORY https://github.com/ggml-org/llama.cpp.git
    GIT_TAG ${PICO_LLAMA_TAG}
    GIT_SHALLOW TRUE)
FetchContent_MakeAvailable(llama)
