cmake_minimum_required(VERSION 3.22)
project(nativemorph LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

include(FetchContent)

set(NATIVE_DIR ${CMAKE_CURRENT_LIST_DIR}/../../../../../native)

FetchContent_Declare(libzip
  GIT_REPOSITORY https://github.com/nih-at/libzip.git
  GIT_TAG        v1.10.1)
set(LIBZIP_DO_INSTALL OFF CACHE BOOL "" FORCE)
set(BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(BUILD_DOC OFF CACHE BOOL "" FORCE)
set(BUILD_REGRESS OFF CACHE BOOL "" FORCE)
set(ENABLE_OPENSSL OFF CACHE BOOL "" FORCE)
set(ENABLE_COMMONCRYPTO OFF CACHE BOOL "" FORCE)
set(ENABLE_GNUTLS OFF CACHE BOOL "" FORCE)
set(ENABLE_MBEDTLS OFF CACHE BOOL "" FORCE)
set(ENABLE_ZSTD OFF CACHE BOOL "" FORCE)
set(ENABLE_LZMA OFF CACHE BOOL "" FORCE)
set(ENABLE_BZIP2 OFF CACHE BOOL "" FORCE)
FetchContent_MakeAvailable(libzip)

add_library(nativemorph SHARED
  jni_import.cpp
  ${NATIVE_DIR}/src/pck.cpp
  ${NATIVE_DIR}/src/ecfg.cpp
  ${NATIVE_DIR}/src/patch.cpp
  ${NATIVE_DIR}/src/verify.cpp
  ${NATIVE_DIR}/src/camera_compat.cpp)

target_include_directories(nativemorph PRIVATE
  ${CMAKE_CURRENT_LIST_DIR}
  ${NATIVE_DIR}/include)

target_link_libraries(nativemorph PRIVATE
  zip
  log)

target_compile_options(nativemorph PRIVATE -Wall -Wextra -O2)

add_library(nm_godot3_jni SHARED nm_godot3_jni.cpp)
target_link_libraries(nm_godot3_jni PRIVATE log dl)
target_compile_options(nm_godot3_jni PRIVATE -Wall -Wextra -O2)
