# Disc Den (working name)

Bring-your-own-files PS1 emulator for Android, built on the PCSX-ReARMed libretro core.
No BIOS, games or box art are included. See docs/ARCHITECTURE.md.

* `app/` — Kotlin/Compose app + `libps1bridge.so` (JNI, GL, AAudio, libretro frontend)
* `core-pcsx/` — builds `libpcsx_rearmed_libretro.so` from `third_party/pcsx_rearmed`
* `native-tests/` — desktop (Linux/macOS/WSL) tests of the same core + bridge:
  boot/audio/save-state, and .cue/.chd/.m3u + disc swap through the VFS
  (needs python3 + genisoimage; chdman for the .chd case).
  `cmake -S native-tests -B build-tests && cmake --build build-tests -j && ctest --test-dir build-tests -V`
* `tools/make_test_exe.py` — generates the bundled CC0 self-test homebrew
* `tools/make_test_discs.py` — builds CC0 test discs (.cue/.bin, .chd, .m3u) from it

License: GPL-3.0 (app) — PCSX-ReARMed is GPL-2.0-or-later; see the in-app licenses screen.
