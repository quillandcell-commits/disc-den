# =============================================================================
#  PCSX-ReARMed libretro core  ->  libpcsx_rearmed_libretro.so
#
#  GPLv2-or-later code lives ONLY here (and in third_party/pcsx_rearmed).
#  The app never links this library at build time: the bridge (app/src/main/cpp)
#  dlopen()s it at runtime and talks to it only through the public libretro API.
#
#  This file mirrors upstream jni/Android.mk (same sources and flags per ABI),
#  rewritten for CMake so it builds identically on Windows/macOS/Linux hosts
#  (upstream's Android.mk shells out to git/sed/diff, which breaks on Windows).
#
#  Also used by native-tests/ with PCSX_HOST_BUILD=ON to build a desktop copy of
#  the same core for the host-side boot tests.
# =============================================================================
cmake_minimum_required(VERSION 3.22.1)
project(pcsx_rearmed_libretro C ASM)

option(PCSX_HOST_BUILD "Build for the desktop host (unit tests), not Android" OFF)

get_filename_component(PCSX_ROOT
    "${CMAKE_CURRENT_LIST_DIR}/../../../../third_party/pcsx_rearmed" ABSOLUTE)
if(NOT EXISTS "${PCSX_ROOT}/frontend/libretro.c")
    message(FATAL_ERROR "PCSX-ReARMed source not found at ${PCSX_ROOT}")
endif()

set(CORE_DIR     ${PCSX_ROOT}/libpcsxcore)
set(SPU_DIR      ${PCSX_ROOT}/plugins/dfsound)
set(GPU_DIR      ${PCSX_ROOT}/plugins/gpulib)
set(CDR_DIR      ${PCSX_ROOT}/plugins/cdrcimg)
set(FRONTEND_DIR ${PCSX_ROOT}/frontend)
set(NEON_DIR     ${PCSX_ROOT}/plugins/gpu_neon)
set(PEOPS_DIR    ${PCSX_ROOT}/plugins/dfxvideo)
set(DYNAREC_DIR  ${PCSX_ROOT}/libpcsxcore/new_dynarec)
set(DEPS_DIR     ${PCSX_ROOT}/deps)
set(LRC          ${DEPS_DIR}/libretro-common)

# --- ABI selection ------------------------------------------------------------
if(PCSX_HOST_BUILD)
    if(CMAKE_SYSTEM_PROCESSOR MATCHES "aarch64|arm64")
        set(PCSX_ABI "arm64-v8a")
    else()
        set(PCSX_ABI "x86_64")
    endif()
else()
    set(PCSX_ABI "${ANDROID_ABI}")
endif()
message(STATUS "PCSX-ReARMed ABI: ${PCSX_ABI}")

# revision.h is generated here (portable) instead of via git/sed like Android.mk
file(READ "${CMAKE_CURRENT_LIST_DIR}/../../../../third_party/PCSX_REARMED_COMMIT.txt" PCSX_REV)
string(STRIP "${PCSX_REV}" PCSX_REV)
string(SUBSTRING "${PCSX_REV}" 0 7 PCSX_REV_SHORT)
set(GEN_DIR ${CMAKE_CURRENT_BINARY_DIR}/generated)
file(WRITE ${GEN_DIR}/revision.h "#define REV \"${PCSX_REV_SHORT}\"\n")
# core version string ("r26 abc1234"); via a header so no quoted -D survives Windows shells
file(WRITE ${GEN_DIR}/pcsx_git_version.h "#define GIT_VERSION \" ${PCSX_REV_SHORT}\"\n")

# --- core ---------------------------------------------------------------------
set(SRC
    ${CORE_DIR}/cdriso.c ${CORE_DIR}/cdrom.c ${CORE_DIR}/cdrom-async.c
    ${CORE_DIR}/cheat.c ${CORE_DIR}/database.c ${CORE_DIR}/decode_xa.c
    ${CORE_DIR}/mdec.c ${CORE_DIR}/misc.c ${CORE_DIR}/pad.c ${CORE_DIR}/plugins.c
    ${CORE_DIR}/ppf.c ${CORE_DIR}/psxbios.c ${CORE_DIR}/psxcommon.c
    ${CORE_DIR}/psxcounters.c ${CORE_DIR}/psxdma.c ${CORE_DIR}/psxevents.c
    ${CORE_DIR}/psxhw.c ${CORE_DIR}/psxinterpreter.c ${CORE_DIR}/psxmem.c
    ${CORE_DIR}/r3000a.c ${CORE_DIR}/sio.c ${CORE_DIR}/spu.c ${CORE_DIR}/gpu.c
    ${CORE_DIR}/gte.c ${CORE_DIR}/gte_nf.c ${CORE_DIR}/gte_divider.c
    # spu
    ${SPU_DIR}/dma.c ${SPU_DIR}/freeze.c ${SPU_DIR}/registers.c ${SPU_DIR}/spu.c
    ${SPU_DIR}/out.c ${SPU_DIR}/nullsnd.c
    # gpu
    ${GPU_DIR}/gpu.c ${GPU_DIR}/prim.c ${GPU_DIR}/vout_pl.c
    # cd image plugin
    ${CDR_DIR}/cdrcimg.c
    # libretro frontend
    ${FRONTEND_DIR}/main.c ${FRONTEND_DIR}/plugin.c ${FRONTEND_DIR}/cspace.c
    ${FRONTEND_DIR}/libretro.c
)
set(INCLUDES ${PCSX_ROOT}/include ${DEPS_DIR}/crypto ${GEN_DIR} ${LRC}/include)
set(DEFS HAVE_LIBRETRO NO_FRONTEND REARMED
         P_HAVE_MMAP=1 P_HAVE_PTHREAD=1 P_HAVE_POSIX_MEMALIGN=1)
if(NOT PCSX_HOST_BUILD)
    list(APPEND DEFS ANDROID)
endif()

# --- libchdr (.chd support) ---------------------------------------------------
set(LCHDR ${DEPS_DIR}/libchdr)
file(GLOB LCHDR_LZMA_DIR LIST_DIRECTORIES true ${LCHDR}/deps/lzma-*)
file(GLOB LCHDR_ZSTD_DIR LIST_DIRECTORIES true ${LCHDR}/deps/zstd-*)
foreach(f bitstream cdrom chd codec_cdfl codec_cdlz codec_cdzl codec_cdzs codec_flac
          codec_huff codec_lzma codec_zlib codec_zstd flac huffman)
    list(APPEND SRC ${LCHDR}/src/libchdr_${f}.c)
endforeach()
list(APPEND SRC ${LCHDR_LZMA_DIR}/src/LzmaDec.c ${LCHDR_ZSTD_DIR}/zstddeclib.c)
list(APPEND INCLUDES ${LCHDR}/include ${LCHDR_LZMA_DIR}/include ${LCHDR_ZSTD_DIR})
list(APPEND DEFS HAVE_CHD CHDR_SYSTEM_ZLIB)
if(PCSX_ABI STREQUAL "arm64-v8a")
    list(APPEND SRC ${LCHDR_LZMA_DIR}/Asm/arm64/LzmaDecOpt.S)
    list(APPEND DEFS Z7_LZMA_DEC_OPT)
endif()

# --- libretro VFS (lets the frontend hand the core SAF-backed files later) -----
list(APPEND SRC
    ${LRC}/compat/compat_posix_string.c ${LRC}/compat/fopen_utf8.c
    ${LRC}/compat/compat_strl.c ${LRC}/encodings/encoding_utf.c
    ${LRC}/file/file_path.c ${LRC}/file/file_path_io.c ${LRC}/file/retro_dirent.c
    ${LRC}/streams/file_stream.c ${LRC}/streams/file_stream_transforms.c
    ${LRC}/string/stdstring.c ${LRC}/string/rstrtod.c ${LRC}/time/rtime.c
    ${LRC}/vfs/vfs_implementation.c)
list(APPEND DEFS USE_LIBRETRO_VFS)

# --- CPU recompiler + GPU per ABI (same choices as upstream Android.mk) --------
if(PCSX_ABI STREQUAL "arm64-v8a")
    # ari64 dynarec (fastest on ARM phones) on its own thread + NEON GPU
    list(APPEND SRC ${DYNAREC_DIR}/new_dynarec.c ${DYNAREC_DIR}/pcsxmem.c
                    ${CORE_DIR}/gte_arm64.S ${CORE_DIR}/gte_nf_arm64.S
                    ${DYNAREC_DIR}/linkage_arm64.S)
    list(APPEND DEFS NDRC_THREAD)
    set(GPU_NEON ON)
    set(NEON_ASM ${NEON_DIR}/psx_gpu/psx_gpu_arm64_neon.S)
elseif(PCSX_ABI MATCHES "x86")
    # Lightrec dynarec (GNU Lightning backend) + SIMD build of the NEON GPU
    list(APPEND DEFS LIGHTREC LIGHTREC_STATIC LIGHTREC_CODE_INV=0)
    list(APPEND INCLUDES ${DEPS_DIR}/lightning/include ${DEPS_DIR}/lightrec
                         ${DEPS_DIR}/lightrec/tlsf ${PCSX_ROOT}/include/lightning
                         ${PCSX_ROOT}/include/lightrec)
    foreach(f blockcache constprop disassembler emitter interpreter lightrec
              memmanager optimizer regcache recompiler reaper)
        list(APPEND SRC ${DEPS_DIR}/lightrec/${f}.c)
    endforeach()
    list(APPEND SRC ${DEPS_DIR}/lightrec/tlsf/tlsf.c)
    foreach(f jit_disasm jit_memory jit_names jit_note jit_print jit_size lightning)
        list(APPEND SRC ${DEPS_DIR}/lightning/lib/${f}.c)
    endforeach()
    list(APPEND SRC ${CORE_DIR}/lightrec/plugin.c)
    set(GPU_NEON ON)
    set(NEON_ASM "")
else()
    message(FATAL_ERROR "Unsupported ABI ${PCSX_ABI}: build arm64-v8a or x86_64")
endif()
list(APPEND DEFS LIGHTREC_CUSTOM_MAP=0 LIGHTREC_ENABLE_THREADED_COMPILER=0
                 LIGHTREC_ENABLE_DISASSEMBLER=0 LIGHTREC_NO_DEBUG=1)
list(APPEND SRC ${DYNAREC_DIR}/emu_if.c)

if(GPU_NEON)
    list(APPEND DEFS NEON_BUILD TEXTURE_CACHE_4BPP TEXTURE_CACHE_8BPP GPU_NEON)
    if(NEON_ASM)
        list(APPEND SRC ${NEON_ASM})
    else()
        list(APPEND DEFS SIMD_BUILD)
        list(APPEND SRC ${NEON_DIR}/psx_gpu/psx_gpu_simd.c)
    endif()
    list(APPEND SRC ${NEON_DIR}/psx_gpu_if.c)
endif()

# --- async CD / GPU / SPU threads (upstream Android defaults) ------------------
list(APPEND SRC ${GPU_DIR}/gpu_async.c ${FRONTEND_DIR}/pcsxr-threads.c
                ${LRC}/features/features_cpu.c)
list(APPEND DEFS USE_ASYNC_CDROM USE_ASYNC_GPU USE_ASYNC_SPU HAVE_RTHREADS)

# --- target -------------------------------------------------------------------
add_library(pcsx_rearmed_libretro SHARED ${SRC})
target_include_directories(pcsx_rearmed_libretro PRIVATE ${INCLUDES})
target_compile_definitions(pcsx_rearmed_libretro PRIVATE ${DEFS})
target_compile_options(pcsx_rearmed_libretro PRIVATE
    $<$<COMPILE_LANGUAGE:C>:-ffast-math -fno-strict-aliasing -std=gnu11>
    $<$<C_COMPILER_ID:Clang>:-Wno-initializer-overrides -Wno-incompatible-function-pointer-types -Wno-int-conversion -Wno-implicit-function-declaration -Wno-implicit-int>
    -w)
set_source_files_properties(${FRONTEND_DIR}/libretro.c PROPERTIES
    COMPILE_OPTIONS "-include;${GEN_DIR}/pcsx_git_version.h")
if(NOT CMAKE_BUILD_TYPE OR CMAKE_BUILD_TYPE STREQUAL "Debug")
    # The dynarec + GPU are unusably slow at -O0, even in debug builds.
    target_compile_options(pcsx_rearmed_libretro PRIVATE -O2)
endif()
target_link_options(pcsx_rearmed_libretro PRIVATE
    "-Wl,--version-script=${FRONTEND_DIR}/libretro-version-script"
    "-Wl,--gc-sections")
if(NOT PCSX_HOST_BUILD)
    # 16 KB page alignment: required by Google Play for Android 15+ devices.
    target_link_options(pcsx_rearmed_libretro PRIVATE
        "-Wl,--script=${FRONTEND_DIR}/libretro-extern.T"   # keeps retro_* alive under gc-sections (lld)
        "-Wl,-z,max-page-size=16384")
    target_link_libraries(pcsx_rearmed_libretro PRIVATE z log)
else()
    target_link_libraries(pcsx_rearmed_libretro PRIVATE z pthread m dl)
endif()
