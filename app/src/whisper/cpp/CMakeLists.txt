cmake_minimum_required(VERSION 3.22)
project(ci_whisper LANGUAGES C CXX)
include(FetchContent)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
FetchContent_Declare(whisper_src
    GIT_REPOSITORY https://github.com/ggml-org/whisper.cpp.git
    GIT_TAG v1.7.6
    GIT_SHALLOW TRUE)
FetchContent_MakeAvailable(whisper_src)
add_library(ci_whisper SHARED bridge.cpp)
target_compile_features(ci_whisper PRIVATE cxx_std_17)
target_link_libraries(ci_whisper PRIVATE whisper log)
target_link_options(ci_whisper PRIVATE "-Wl,-z,max-page-size=16384")
