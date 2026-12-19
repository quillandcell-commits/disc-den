# =============================================================================
#  libps1bridge.so — the app's own native code (NOT GPL-derived source):
#  libretro frontend, OpenGL ES presenter, AAudio output, JNI.
#  It talks to the core (libpcsx_rearmed_libretro.so, built by :core-pcsx) only
#  through dlopen() + the MIT-licensed libretro.h API.
# =============================================================================
cmake_minimum_required(VERSION 3.22.1)
project(ps1bridge CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(ps1bridge SHARED
    core/libretro_core.cpp
    core/selftest.cpp
    core/vfs.cpp
    core/rewind.cpp
    android/aaudio_output.cpp
    android/gl_renderer.cpp
    android/emu_session.cpp
    android/jni_bridge.cpp
    android/jni_vfs.cpp)

target_include_directories(ps1bridge PRIVATE include core)
target_compile_options(ps1bridge PRIVATE -Wall -Wextra -Wno-unused-parameter -fvisibility=hidden)
target_link_options(ps1bridge PRIVATE "-Wl,-z,max-page-size=16384")  # 16 KB pages (Play requirement)
target_link_libraries(ps1bridge PRIVATE android log EGL GLESv3 aaudio dl)
