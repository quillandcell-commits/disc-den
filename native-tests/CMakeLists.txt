# Desktop (Linux / macOS / WSL) boot tests for the libretro bridge + core.
#   cmake -S native-tests -B build-tests && cmake --build build-tests -j && ctest --test-dir build-tests -V
# Builds the SAME core sources and the SAME bridge code the app uses, minus JNI/GL/AAudio.
cmake_minimum_required(VERSION 3.22.1)
project(ps1emu_native_tests C CXX ASM)
set(CMAKE_CXX_STANDARD 17)

set(PCSX_HOST_BUILD ON CACHE BOOL "" FORCE)
add_subdirectory(${CMAKE_CURRENT_LIST_DIR}/../core-pcsx/src/main/cpp core)

set(BRIDGE ${CMAKE_CURRENT_LIST_DIR}/../app/src/main/cpp)
set(BRIDGE_CORE ${BRIDGE}/core/libretro_core.cpp ${BRIDGE}/core/selftest.cpp ${BRIDGE}/core/vfs.cpp
    ${BRIDGE}/core/rewind.cpp)
foreach(t boot_test format_test phase4_test)
    add_executable(${t} ${t}.cpp ${BRIDGE_CORE})
    target_include_directories(${t} PRIVATE ${BRIDGE}/core ${BRIDGE}/include)
    target_link_libraries(${t} PRIVATE dl pthread)
    add_dependencies(${t} pcsx_rearmed_libretro)
endforeach()

find_package(Python3 REQUIRED COMPONENTS Interpreter)
set(TEST_EXE ${CMAKE_CURRENT_BINARY_DIR}/ps1emu_selftest.exe)
add_custom_command(OUTPUT ${TEST_EXE}
    COMMAND ${Python3_EXECUTABLE} ${CMAKE_CURRENT_LIST_DIR}/../tools/make_test_exe.py ${TEST_EXE}
    DEPENDS ${CMAKE_CURRENT_LIST_DIR}/../tools/make_test_exe.py)
add_custom_target(selftest_exe ALL DEPENDS ${TEST_EXE})

enable_testing()
add_test(NAME boot_selftest_exe
    COMMAND boot_test $<TARGET_FILE:pcsx_rearmed_libretro> ${TEST_EXE} ${CMAKE_CURRENT_BINARY_DIR})

# Phase 2: disc formats through the VFS (needs genisoimage; .chd cases need chdman)
set(DISCS ${CMAKE_CURRENT_BINARY_DIR}/test_discs)
add_custom_command(OUTPUT ${DISCS}/Test\ Game.m3u
    COMMAND ${Python3_EXECUTABLE} ${CMAKE_CURRENT_LIST_DIR}/../tools/make_test_discs.py ${DISCS}
    DEPENDS ${CMAKE_CURRENT_LIST_DIR}/../tools/make_test_discs.py ${CMAKE_CURRENT_LIST_DIR}/../tools/make_test_exe.py)
add_custom_target(test_discs ALL DEPENDS ${DISCS}/Test\ Game.m3u)
add_test(NAME disc_formats_via_vfs
    COMMAND format_test $<TARGET_FILE:pcsx_rearmed_libretro> ${DISCS} ${CMAKE_CURRENT_BINARY_DIR})

add_test(NAME rewind_and_2x_resolution
    COMMAND phase4_test $<TARGET_FILE:pcsx_rearmed_libretro> ${TEST_EXE} ${CMAKE_CURRENT_BINARY_DIR})
